package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.auction.repository.RuleFilter
import net.jonasmf.auctionengine.auction.repository.escapeLike
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.generated.model.DashboardDefinition
import net.jonasmf.auctionengine.generated.model.DashboardField.Type
import net.jonasmf.auctionengine.generated.model.DashboardProblem
import net.jonasmf.auctionengine.generated.model.DashboardProblem.Code
import net.jonasmf.auctionengine.generated.model.DashboardRule
import net.jonasmf.auctionengine.generated.model.DashboardRule.Condition
import net.jonasmf.auctionengine.generated.model.DashboardRuleGroup
import java.math.BigDecimal

/** [filter] is null when every rule group was left out: the dashboard then has no rows, only [problems]. */
data class DashboardEvaluation(
    val filter: RuleFilter?,
    val sortDirection: String,
    val problems: List<DashboardProblem>,
)

private val OPERATORS =
    mapOf(
        Condition.GT to ">",
        Condition.GE to ">=",
        Condition.EQ to "=",
        Condition.LE to "<=",
        Condition.LT to "<",
        Condition.NE to "<>",
        Condition.CONTAINS to "LIKE",
        Condition.NOT_CONTAINS to "NOT LIKE",
    )
private val NUMERIC_TYPES = setOf(Type.GOLD, Type.NUMBER, Type.PERCENT)
internal val KNOWN_VALUES = mapOf("true" to 1, "false" to 0)

/** `ne` and `notContains` also match rows where the field has no value. */
private val MATCHES_MISSING = setOf(Condition.NE, Condition.NOT_CONTAINS)
private val MAX_NUMBER = BigDecimal("1e15")
private const val MAX_DECIMALS = 6

/** Text rules are the costly ones in the market search, so a definition may have only a few. */
private const val MAX_TEXT_RULES = 2

private class SqlPart(
    val sql: String,
    val params: List<Any?>,
)

private typealias Report = (code: Code, field: String?) -> Unit

/**
 * Turns a definition into a WHERE fragment for the market or crafting search. Every SQL token comes from
 * [DASHBOARD_FIELDS] or [OPERATORS]; rule values only ever become bound parameters.
 */
fun evaluateDashboard(
    definition: DashboardDefinition,
    gameVersion: GameVersion,
    viewerSubject: String?,
    localeColumnSuffix: String,
): DashboardEvaluation = DashboardEvaluator(definition, gameVersion, viewerSubject, localeColumnSuffix).evaluate()

private class DashboardEvaluator(
    private val definition: DashboardDefinition,
    private val gameVersion: GameVersion,
    private val viewerSubject: String?,
    private val localeColumnSuffix: String,
) {
    private val fields = DASHBOARD_FIELDS.getValue(definition.source)
    private val problems = mutableListOf<DashboardProblem>()
    private var textRules = 0
    private val reportUnplaced: Report = { code, field -> problems += DashboardProblem(code, field) }

    fun evaluate(): DashboardEvaluation {
        val groups = definition.ruleGroups.mapIndexedNotNull(::group)
        definition.columns.forEach { resolve(it, reportUnplaced) }
        val sort = definition.sort?.let { sort -> resolve(sort.field, reportUnplaced)?.let { sortSql(it) } }
        val filter =
            when {
                definition.ruleGroups.isEmpty() -> RuleFilter(null, emptyList(), sort)
                groups.isEmpty() -> null
                else -> RuleFilter(groups.joinToString(" OR ", "(", ")") { "(${it.sql})" }, groups.flatMap { it.params }, sort)
            }
        return DashboardEvaluation(filter, definition.sort?.direction?.value ?: "asc", problems)
    }

    private fun sortSql(field: DashboardFieldDefinition): String? =
        field.sort?.replace("{loc}", localeColumnSuffix) ?: null.also { reportUnplaced(Code.INVALID_VALUE, field.id) }

    /** A group with any problem is left out; its problems are still all reported. */
    private fun group(
        groupIndex: Int,
        group: DashboardRuleGroup,
    ): SqlPart? {
        if (group.rules.isEmpty()) {
            problems += DashboardProblem(Code.INVALID_VALUE, null, group = groupIndex)
            return null
        }
        val rules =
            group.rules.mapIndexed { ruleIndex, rule ->
                rule(rule) { code, field -> problems += DashboardProblem(code, field, groupIndex, ruleIndex) }
            }
        val parts = rules.filterNotNull()
        if (parts.size < rules.size) return null
        return SqlPart(parts.joinToString(" AND ") { it.sql }, parts.flatMap { it.params })
    }

    private fun rule(
        rule: DashboardRule,
        report: Report,
    ): SqlPart? {
        val field = resolve(rule.field, report) ?: return null
        val target = rule.target
        val targetField = target.field
        val tooManyTextRules = field.type == Type.TEXT && ++textRules > MAX_TEXT_RULES
        if (tooManyTextRules || rule.condition.value !in field.type.conditions.map { it.value } || (target.value == null) == (targetField == null)) {
            return null.also { report(Code.INVALID_VALUE, rule.field) }
        }
        val left = expression(field)
        if (targetField != null) return fieldTarget(field, rule, report)?.let { compare(left, rule.condition, it) }
        val value = parse(field, rule.condition, target.value.orEmpty()) ?: return null.also { report(Code.INVALID_VALUE, rule.field) }
        val placeholder = if (OPERATORS.getValue(rule.condition).endsWith("LIKE")) "? ESCAPE '!'" else "?"
        return compare(left, rule.condition, SqlPart(placeholder, listOf(value)))
    }

    /** The other field scaled by the bound percent; both fields must share a numeric type. */
    private fun fieldTarget(
        field: DashboardFieldDefinition,
        rule: DashboardRule,
        report: Report,
    ): SqlPart? {
        val targetField = rule.target.field.orEmpty()
        val other = resolve(targetField, report) ?: return null
        if (other.type != field.type || field.type !in NUMERIC_TYPES) return null.also { report(Code.INVALID_VALUE, targetField) }
        val right = expression(other)
        return SqlPart("${right.sql} * ?", right.params + BigDecimal(rule.target.percent ?: 100).movePointLeft(2))
    }

    private fun compare(
        left: SqlPart,
        condition: Condition,
        right: SqlPart,
    ): SqlPart {
        val sql = "${left.sql} ${OPERATORS.getValue(condition)} ${right.sql}"
        if (condition !in MATCHES_MISSING) return SqlPart(sql, left.params + right.params)
        return SqlPart("(${left.sql} IS NULL OR $sql)", left.params + left.params + right.params)
    }

    private fun resolve(
        id: String,
        report: Report,
    ): DashboardFieldDefinition? {
        val field = fields[id] ?: return null.also { report(Code.UNKNOWN_FIELD, id) }
        if (gameVersion !in field.gameVersions || (field.requiresSignIn && viewerSubject == null)) {
            return null.also { report(Code.FIELD_UNAVAILABLE, id) }
        }
        return field
    }

    private fun expression(field: DashboardFieldDefinition) =
        SqlPart(field.sql.replace("{loc}", localeColumnSuffix), if (field.requiresSignIn) listOf(viewerSubject) else emptyList())
}

/** The bound value of a rule, or null when [value] does not parse for the field's type. Gold is in copper. */
private fun parse(
    field: DashboardFieldDefinition,
    condition: Condition,
    value: String,
): Any? =
    when (field.type) {
        Type.GOLD -> value.trim().toLongOrNull()
        Type.NUMBER, Type.PERCENT -> value.trim().toBigDecimalOrNull()?.takeIf { it.abs() <= MAX_NUMBER && it.scale() <= MAX_DECIMALS }
        Type.TEXT -> if (condition == Condition.CONTAINS || condition == Condition.NOT_CONTAINS) "%${value.escapeLike()}%" else value
        Type.ENUM -> if (field.options == FieldOptions.KNOWN) KNOWN_VALUES[value] else value.trim().toIntOrNull()
    }
