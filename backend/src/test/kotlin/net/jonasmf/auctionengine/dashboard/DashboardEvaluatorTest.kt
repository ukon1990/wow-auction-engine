package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.generated.model.DashboardDefinition
import net.jonasmf.auctionengine.generated.model.DashboardProblem
import net.jonasmf.auctionengine.generated.model.DashboardProblem.Code
import net.jonasmf.auctionengine.generated.model.DashboardRule
import net.jonasmf.auctionengine.generated.model.DashboardRule.Condition
import net.jonasmf.auctionengine.generated.model.DashboardRuleGroup
import net.jonasmf.auctionengine.generated.model.DashboardSort
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.math.BigDecimal

class DashboardEvaluatorTest {
    @Test
    fun `rule values reach the SQL only as bound parameters`() {
        val injection = "'; DROP TABLE dashboard; --"
        val evaluation =
            evaluate(
                listOf(dashboardRule("item", Condition.EQ, value = injection), dashboardRule("item", Condition.CONTAINS, value = "50%_off!")),
            )

        val filter = evaluation.filter!!
        assertThat(filter.where).isEqualTo(
            "((${itemSql()} = ? AND ${itemSql()} LIKE ? ESCAPE '!'))",
        )
        assertThat(filter.where).doesNotContain("DROP", "50", "off")
        assertThat(filter.params).containsExactly(injection, "%50!%!_off!!%")
    }

    @Test
    fun `groups are joined by OR and a field target is scaled by a bound percent`() {
        val evaluation =
            evaluate(
                listOf(dashboardRule("price", Condition.LT, target = "tsmMarketValue", percent = 70)),
                listOf(dashboardRule("tsmSaleRate", Condition.GE, value = "25"), dashboardRule("quantity", Condition.NE, value = "1")),
                sort = DashboardSort("tsmSoldPerDay", DashboardSort.Direction.DESC),
            )

        assertThat(evaluation.filter!!.where).isEqualTo(
            "((a.buyout < tsm.market_value * ?) OR (tsm.sale_rate * 100 >= ? AND (a.quantity IS NULL OR a.quantity <> ?)))",
        )
        assertThat(evaluation.filter.params).containsExactly(BigDecimal("0.70"), BigDecimal("25"), BigDecimal("1"))
        assertThat(evaluation.filter.sort).isEqualTo("tsm.sold_per_day")
        assertThat(evaluation.sortDirection).isEqualTo("desc")
        assertThat(evaluation.problems).isEmpty()
    }

    @Test
    fun `no groups match every row and a group with a problem is left out`() {
        assertThat(evaluate().filter!!.where).isNull()

        val evaluation = evaluate(listOf(dashboardRule("price", Condition.GT, value = "1g")), listOf(dashboardRule("price", Condition.GT, value = "100")))

        assertThat(evaluation.filter!!.where).isEqualTo("((a.buyout > ?))")
        assertThat(evaluation.filter.params).containsExactly(100L)
        assertThat(evaluation.problems).containsExactly(DashboardProblem(Code.INVALID_VALUE, "price", group = 0, rule = 0))
    }

    @Test
    fun `fields outside the game version or needing sign-in are unavailable`() {
        val forever = evaluate(listOf(dashboardRule("tsmMarketValue", Condition.GT, value = "1")), gameVersion = GameVersion.FOREVER)
        val anonymous =
            evaluateDashboard(
                DashboardDefinition(DashboardDefinition.Source.CRAFTING, listOf(DashboardRuleGroup(listOf(dashboardRule("knownRecipe", Condition.EQ, value = "true")))), emptyList()),
                GameVersion.RETAIL,
                viewerSubject = null,
                localeColumnSuffix = "en_gb",
            )

        assertThat(forever.filter).isNull()
        assertThat(forever.problems).containsExactly(DashboardProblem(Code.FIELD_UNAVAILABLE, "tsmMarketValue", 0, 0))
        assertThat(anonymous.filter).isNull()
        assertThat(anonymous.problems).containsExactly(DashboardProblem(Code.FIELD_UNAVAILABLE, "knownRecipe", 0, 0))
    }

    @Test
    fun `columns and sort with problems are reported and ignored`() {
        val evaluation = evaluate(columns = listOf("item", "profit"), sort = DashboardSort("nope", DashboardSort.Direction.ASC))

        assertThat(evaluation.filter!!.sort).isNull()
        assertThat(evaluation.problems).containsExactly(
            DashboardProblem(Code.UNKNOWN_FIELD, "profit"),
            DashboardProblem(Code.UNKNOWN_FIELD, "nope"),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["1e999999999", "1e-999999999", "-1e20", "0.0000001"])
    fun `numbers outside the supported range are invalid values`(value: String) {
        val evaluation = evaluate(listOf(dashboardRule("quantity", Condition.GT, value = value)))

        assertThat(evaluation.filter).isNull()
        assertThat(evaluation.problems).containsExactly(DashboardProblem(Code.INVALID_VALUE, "quantity", 0, 0))
    }

    @Test
    fun `ne and notContains also match a missing value`() {
        val evaluation =
            evaluate(listOf(dashboardRule("tsmMarketValue", Condition.NE, value = "5"), dashboardRule("item", Condition.NOT_CONTAINS, value = "x")))

        assertThat(evaluation.filter!!.where).isEqualTo(
            "(((tsm.market_value IS NULL OR tsm.market_value <> ?) AND (${itemSql()} IS NULL OR ${itemSql()} NOT LIKE ? ESCAPE '!')))",
        )
        assertThat(evaluation.filter.params).containsExactly(5L, "%x%")
    }

    @Test
    fun `ne against another field also matches when either side is missing`() {
        val evaluation = evaluate(listOf(dashboardRule("price", Condition.NE, target = "tsmMarketValue", percent = null)))

        assertThat(evaluation.filter!!.where).isEqualTo(
            "(((a.buyout IS NULL OR tsm.market_value IS NULL OR a.buyout <> tsm.market_value * ?)))",
        )
        assertThat(evaluation.filter.params).containsExactly(BigDecimal("1.00"))
    }

    @Test
    fun `a definition may have only two text rules`() {
        val evaluation =
            evaluate(
                listOf(dashboardRule("item", Condition.CONTAINS, value = "a"), dashboardRule("item", Condition.CONTAINS, value = "b")),
                listOf(dashboardRule("item", Condition.CONTAINS, value = "c")),
            )

        assertThat(evaluation.filter!!.params).containsExactly("%a%", "%b%")
        assertThat(evaluation.problems).containsExactly(DashboardProblem(Code.INVALID_VALUE, "item", 1, 0))
    }

    private fun itemSql() = "COALESCE(NULLIF(i_l.en_gb, ''), NULLIF(i_l.en_gb, ''), NULLIF(i_l.en_us, ''), CONCAT('Item #', a.item_id))"

    private fun evaluate(
        vararg groups: List<DashboardRule>,
        columns: List<String> = listOf("item"),
        sort: DashboardSort? = null,
        gameVersion: GameVersion = GameVersion.RETAIL,
    ) = evaluateDashboard(
        DashboardDefinition(DashboardDefinition.Source.MARKET, groups.map(::DashboardRuleGroup), columns, sort),
        gameVersion,
        viewerSubject = null,
        localeColumnSuffix = "en_gb",
    )
}
