package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.auction.repository.escapeLike
import net.jonasmf.auctionengine.config.JsonMappers
import net.jonasmf.auctionengine.generated.model.Dashboard
import net.jonasmf.auctionengine.generated.model.DashboardDefinition
import net.jonasmf.auctionengine.generated.model.DashboardRequest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.support.GeneratedKeyHolder
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import tools.jackson.core.type.TypeReference
import java.sql.ResultSet
import java.sql.Statement
import java.time.Instant
import java.time.ZoneOffset

/**
 * Whose dashboards a write or owner read addresses. The SQL of each scope is fixed here, so a user scope (non-null
 * subject, `kind = 'user'`) can never reach a default and the default scope never reaches a user dashboard.
 */
sealed class DashboardScope(
    internal val where: String,
    internal val args: List<Any>,
) {
    class Owner(
        val subject: String,
    ) : DashboardScope("d.kind = 'user' AND d.owner_subject = ?", listOf(subject))

    data object Defaults : DashboardScope("d.kind = 'default' AND d.owner_subject IS NULL", emptyList())
}

/** Public search filters; null means any. */
data class PublicDashboardQuery(
    val query: String?,
    val tag: String?,
    val source: DashboardDefinition.Source?,
)

/** Dashboard persistence. `updated_at` moves only on content changes (title, description, tags, definition). */
@Repository
class DashboardRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    private val json = JsonMappers.storage

    /** Inserts at the end of [scope]; a copy's `parent_synced_at` is taken from the parent's `updated_at` in SQL. */
    fun insert(
        scope: DashboardScope,
        request: DashboardRequest,
        parentId: Long? = null,
    ): Long {
        val owner = (scope as? DashboardScope.Owner)?.subject
        val kind = if (owner == null) Dashboard.Kind.DEFAULT else Dashboard.Kind.USER
        val args = listOf(owner, kind.value) + scope.args + listOf(parentId) + request.contentArgs() + listOf(request.isPublic, request.isHidden, parentId)
        val keys = GeneratedKeyHolder()
        jdbcTemplate.update({ connection ->
            connection.prepareStatement(insertSql(scope), Statement.RETURN_GENERATED_KEYS).apply { args.forEachIndexed { index, arg -> setObject(index + 1, arg) } }
        }, keys)
        return keys.key!!.toLong()
    }

    fun update(
        scope: DashboardScope,
        id: Long,
        request: DashboardRequest,
    ): Boolean {
        val content = request.contentArgs()
        return jdbcTemplate.update("$UPDATE WHERE d.id = ? AND ${scope.where}", *(content + content + listOf(request.isPublic, request.isHidden, id) + scope.args).toTypedArray()) > 0
    }

    /** Replaces a copy's definition with its parent's current one; false when [id] is not in [scope]. */
    fun pullParent(
        scope: DashboardScope.Owner,
        id: Long,
    ): Boolean = jdbcTemplate.update("$PULL_PARENT WHERE d.id = ? AND ${scope.where}", id, *scope.args.toTypedArray()) > 0

    fun delete(
        scope: DashboardScope,
        id: Long,
    ): Boolean = jdbcTemplate.update("DELETE d FROM dashboard d WHERE d.id = ? AND ${scope.where}", id, *scope.args.toTypedArray()) > 0

    fun find(
        scope: DashboardScope,
        id: Long,
    ): Dashboard? = query("$SELECT WHERE d.id = ? AND ${scope.where}", id, *scope.args.toTypedArray()).firstOrNull()

    fun list(scope: DashboardScope): List<Dashboard> = query("$SELECT WHERE ${scope.where} ORDER BY d.position, d.id", *scope.args.toTypedArray())

    fun count(scope: DashboardScope): Int = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dashboard d WHERE ${scope.where}", Int::class.java, *scope.args.toTypedArray())!!

    /** Sets positions in the order of [ids]; the caller checks that they are exactly the scope's dashboards. */
    @Transactional
    fun reorder(
        scope: DashboardScope,
        ids: List<Long>,
    ) {
        jdbcTemplate.batchUpdate(
            "UPDATE dashboard d SET d.position = ? WHERE d.id = ? AND ${scope.where}",
            ids.mapIndexed { position, id -> (listOf<Any>(position, id) + scope.args).toTypedArray() },
        )
    }

    /** The viewer's own dashboard, a public user dashboard or a published default. */
    fun findVisible(
        id: Long,
        viewerSubject: String?,
    ): Dashboard? = query("$SELECT WHERE d.id = ? AND (d.is_public OR d.owner_subject = ?)", id, viewerSubject).firstOrNull()

    /** One page of public user dashboards, newest first, and the total count. */
    fun searchPublic(
        filter: PublicDashboardQuery,
        page: Int,
        pageSize: Int,
    ): Pair<List<Dashboard>, Long> {
        val like = filter.query?.let { "%${it.escapeLike()}%" }
        val args = listOf<Any?>(like, like, like, filter.tag, filter.tag, filter.source?.value, filter.source?.value)
        val where =
            """
            WHERE d.kind = 'user' AND d.is_public
                AND (? IS NULL OR d.title LIKE ? ESCAPE '!' OR d.description LIKE ? ESCAPE '!')
                AND (? IS NULL OR JSON_CONTAINS(LOWER(d.tags), JSON_QUOTE(LOWER(?))))
                AND (? IS NULL OR JSON_VALUE(d.definition, '$.source') = ?)
            """
        val total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dashboard d $where", Long::class.java, *args.toTypedArray())!!
        val items = query("$SELECT $where ORDER BY d.updated_at DESC, d.id DESC LIMIT ? OFFSET ?", *(args + pageSize + page * pageSize).toTypedArray())
        return items to total
    }

    private fun query(
        sql: String,
        vararg args: Any?,
    ): List<Dashboard> = jdbcTemplate.query(sql, { rs, _ -> rs.toDashboard() }, *args)

    private fun DashboardRequest.contentArgs(): List<Any?> = listOf(title, description, json.writeValueAsString(tags), json.writeValueAsString(definition))

    private fun ResultSet.toDashboard() =
        Dashboard(
            id = getLong("id"),
            kind = Dashboard.Kind.forValue(getString("kind")),
            title = getString("title"),
            description = getString("description"),
            tags = json.readValue(getString("tags"), STRING_LIST),
            isPublic = getBoolean("is_public"),
            isHidden = getBoolean("is_hidden"),
            parentId = getObject("parent_id", Long::class.javaObjectType),
            parentChanged = getBoolean("parent_changed"),
            copyCount = getInt("copy_count"),
            position = getInt("position"),
            definition = json.readValue(getString("definition"), DashboardDefinition::class.java),
            createdAt = utc("created_ms"),
            updatedAt = utc("updated_ms"),
        )

    private fun ResultSet.utc(column: String) = Instant.ofEpochMilli(getLong(column)).atOffset(ZoneOffset.UTC)

    private companion object {
        val STRING_LIST = object : TypeReference<List<String>>() {}

        // UNIX_TIMESTAMP keeps the instants independent of the JVM and session time zones.
        const val SELECT = """
            SELECT d.*, UNIX_TIMESTAMP(d.created_at) * 1000 AS created_ms, UNIX_TIMESTAMP(d.updated_at) * 1000 AS updated_ms,
                COALESCE(parent.updated_at > d.parent_synced_at, FALSE) AS parent_changed,
                (SELECT COUNT(*) FROM dashboard child WHERE child.parent_id = d.id) AS copy_count
            FROM dashboard d LEFT JOIN dashboard parent ON parent.id = d.parent_id
        """

        fun insertSql(scope: DashboardScope) =
            """
            INSERT INTO dashboard
                (owner_subject, kind, position, parent_id, title, description, tags, definition, is_public, is_hidden, parent_synced_at)
            SELECT ?, ?, (SELECT COALESCE(MAX(d.position) + 1, 0) FROM dashboard d WHERE ${scope.where}), ?, ?, ?, ?, ?, ?, ?, parent.updated_at
            FROM (SELECT 1) one LEFT JOIN dashboard parent ON parent.id = ?
            """

        // MariaDB applies SET left to right, so updated_at compares against the old content first (binary, not collation).
        const val UPDATE = """
            UPDATE dashboard d SET
                d.updated_at = IF(BINARY d.title <=> BINARY ? AND BINARY d.description <=> BINARY ? AND BINARY d.tags <=> BINARY ?
                    AND BINARY d.definition <=> BINARY ?, d.updated_at, CURRENT_TIMESTAMP(3)),
                d.title = ?, d.description = ?, d.tags = ?, d.definition = ?, d.is_public = ?, d.is_hidden = ?
        """

        // The parent's definition and updated_at are read in the same statement, so the copy is never synced past it.
        const val PULL_PARENT = """
            UPDATE dashboard d SET
                d.updated_at = IF(BINARY d.definition <=> BINARY (SELECT p.definition FROM dashboard p WHERE p.id = d.parent_id),
                    d.updated_at, CURRENT_TIMESTAMP(3)),
                d.definition = (SELECT p.definition FROM dashboard p WHERE p.id = d.parent_id),
                d.parent_synced_at = (SELECT p.updated_at FROM dashboard p WHERE p.id = d.parent_id)
        """
    }
}
