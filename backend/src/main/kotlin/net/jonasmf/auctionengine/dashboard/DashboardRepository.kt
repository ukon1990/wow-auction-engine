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
    internal val owner: String?,
    internal val kind: Dashboard.Kind,
    internal val where: String,
    internal val args: List<Any>,
) {
    class Owner(
        val subject: String,
    ) : DashboardScope(subject, Dashboard.Kind.USER, "d.kind = 'user' AND d.owner_subject = ?", listOf(subject))

    data object Defaults : DashboardScope(null, Dashboard.Kind.DEFAULT, "d.kind = 'default' AND d.owner_subject IS NULL", emptyList())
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

    /** Inserts at the end of [scope] while it has fewer than [MAX_DASHBOARDS]; null when it is full. */
    fun insert(
        scope: DashboardScope,
        request: DashboardRequest,
    ): Long? =
        insertRow(
            scope,
            "SELECT ?, ?, ${position(scope)}, NULL, ?, ?, ?, ?, ?, ?, NULL FROM DUAL WHERE ${room(scope)}",
            listOf(scope.owner, scope.kind.value) + scope.args + request.contentArgs() + listOf(request.isPublic, request.isHidden) + scope.args,
        )

    /**
     * Copies [sourceId] to the end of [owner]'s list when they can see it and have room: private, not hidden, with the
     * source as parent and its `updated_at` as `parent_synced_at`. Null when either check fails.
     */
    fun copy(
        owner: DashboardScope.Owner,
        sourceId: Long,
    ): Long? =
        insertRow(
            owner,
            """
            SELECT ?, ?, ${position(owner)}, src.id, src.title, src.description, src.tags, src.definition, FALSE, FALSE, src.updated_at
            FROM dashboard src WHERE src.id = ? AND ${visibleTo("src", "?")} AND ${room(owner)}
            """,
            listOf(owner.subject, owner.kind.value) + owner.args + listOf(sourceId, owner.subject) + owner.args,
        )

    private fun insertRow(
        scope: DashboardScope,
        select: String,
        args: List<Any?>,
    ): Long? {
        val sql = "INSERT INTO dashboard ($INSERT_COLUMNS) $select"
        val keys = GeneratedKeyHolder()
        jdbcTemplate.update({ connection ->
            connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS).apply { args.forEachIndexed { index, arg -> setObject(index + 1, arg) } }
        }, keys)
        return keys.key?.toLong()
    }

    fun update(
        scope: DashboardScope,
        id: Long,
        request: DashboardRequest,
    ): Boolean {
        val content = request.contentArgs()
        return jdbcTemplate.update("$UPDATE WHERE d.id = ? AND ${scope.where}", *(content + content + listOf(request.isPublic, request.isHidden, id) + scope.args).toTypedArray()) > 0
    }

    /** Replaces a copy's definition with its parent's current one; false when [id] is not in [scope] or has no visible parent. */
    fun pullParent(
        scope: DashboardScope.Owner,
        id: Long,
    ): Boolean = jdbcTemplate.update("$PULL_PARENT WHERE d.id = ? AND ${scope.where} AND $VISIBLE_PARENT", id, *scope.args.toTypedArray()) > 0

    fun delete(
        scope: DashboardScope,
        id: Long,
    ): Boolean = jdbcTemplate.update("DELETE d FROM dashboard d WHERE d.id = ? AND ${scope.where}", id, *scope.args.toTypedArray()) > 0

    fun find(
        scope: DashboardScope,
        id: Long,
    ): Dashboard? = query("${select()} WHERE d.id = ? AND ${scope.where}", id, *scope.args.toTypedArray()).firstOrNull()

    fun list(scope: DashboardScope): List<Dashboard> = query("${select()} WHERE ${scope.where} ORDER BY d.position, d.id", *scope.args.toTypedArray())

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
    ): Dashboard? = query("${select("?")} WHERE d.id = ? AND ${visibleTo("d", "?")}", *viewerArgs(viewerSubject), id, viewerSubject).firstOrNull()

    /** Published defaults in admin order, with whether [viewerSubject] hid them. */
    fun publishedDefaults(viewerSubject: String?): List<Dashboard> =
        query("${select("?")} WHERE ${DashboardScope.Defaults.where} AND d.is_public ORDER BY d.position, d.id", *viewerArgs(viewerSubject))

    /** Hides or shows a default for [owner]; the caller checks that [id] is a published default. */
    fun setDefaultHidden(
        owner: DashboardScope.Owner,
        id: Long,
        hidden: Boolean,
    ) {
        if (hidden) {
            jdbcTemplate.update("INSERT IGNORE INTO dashboard_hidden_default (owner_subject, dashboard_id) VALUES (?, ?)", owner.subject, id)
        } else {
            jdbcTemplate.update("DELETE FROM dashboard_hidden_default WHERE owner_subject = ? AND dashboard_id = ?", owner.subject, id)
        }
    }

    /** One page of public user dashboards and published defaults, newest first, and the total count. */
    fun searchPublic(
        filter: PublicDashboardQuery,
        viewerSubject: String?,
        page: Int,
        pageSize: Int,
    ): Pair<List<Dashboard>, Long> {
        val like = filter.query?.let { "%${it.escapeLike()}%" }
        val args = listOf<Any?>(like, like, like, filter.tag, filter.tag, filter.source?.value, filter.source?.value)
        val where =
            """
            WHERE d.is_public
                AND (? IS NULL OR d.title LIKE ? ESCAPE '!' OR d.description LIKE ? ESCAPE '!')
                AND (? IS NULL OR JSON_CONTAINS(LOWER(d.tags), JSON_QUOTE(LOWER(?))))
                AND (? IS NULL OR JSON_VALUE(d.definition, '$.source') = ?)
            """
        val total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dashboard d $where", Long::class.java, *args.toTypedArray())!!
        val items = query("${select("?")} $where ORDER BY d.updated_at DESC, d.id DESC LIMIT ? OFFSET ?", *viewerArgs(viewerSubject), *(args + pageSize + page * pageSize).toTypedArray())
        return items to total
    }

    private fun query(
        sql: String,
        vararg args: Any?,
    ): List<Dashboard> = jdbcTemplate.query(sql, { rs, _ -> rs.toDashboard() }, *args)

    private fun DashboardRequest.contentArgs(): List<Any?> = listOf(title, description, json.writeValueAsString(tags), json.writeValueAsString(definition))

    private fun ResultSet.toDashboard(): Dashboard {
        val definition = json.readValue(getString("definition"), DashboardDefinition::class.java)
        return Dashboard(
            id = getLong("id"),
            kind = Dashboard.Kind.forValue(getString("kind")),
            title = getString("title"),
            description = getString("description"),
            tags = json.readValue(getString("tags"), STRING_LIST),
            isPublic = getBoolean("is_public"),
            isHidden = getBoolean("hidden"),
            parentId = getObject("visible_parent_id", Long::class.javaObjectType),
            parentChanged = getBoolean("parent_changed"),
            copyCount = getInt("copy_count"),
            gameVersions = definition.gameVersions().map { Dashboard.GameVersions.forValue(it.code) },
            position = getInt("position"),
            definition = definition,
            createdAt = utc("created_ms"),
            updatedAt = utc("updated_ms"),
        )
    }

    private fun ResultSet.utc(column: String) = Instant.ofEpochMilli(getLong(column)).atOffset(ZoneOffset.UTC)

    private companion object {
        /** The viewer arguments of `select("?")`. */
        fun viewerArgs(subject: String?): Array<String?> = arrayOf(subject, subject, subject)

        val STRING_LIST = object : TypeReference<List<String>>() {}

        const val INSERT_COLUMNS = "owner_subject, kind, position, parent_id, title, description, tags, definition, is_public, is_hidden, parent_synced_at"

        fun position(scope: DashboardScope) = "(SELECT COALESCE(MAX(d.position) + 1, 0) FROM dashboard d WHERE ${scope.where})"

        fun room(scope: DashboardScope) = "(SELECT COUNT(*) FROM dashboard d WHERE ${scope.where}) < $MAX_DASHBOARDS"

        /** A dashboard (table [alias]) that [viewer], an SQL expression for a subject, may open: public or their own. */
        fun visibleTo(
            alias: String,
            viewer: String,
        ) = "($alias.is_public OR $alias.owner_subject = $viewer)"

        /**
         * The parent is joined only when [viewer] (an SQL expression; the owner by default) can see it, so `parentId` and
         * `parentChanged` never point at a dashboard the caller cannot open; `hidden` is the owner's switch (shown to the
         * owner only) or, for a default, whether [viewer] hid it. When [viewer] is `?`, it is the first three parameters
         * of the statement ([viewerArgs]).
         * UNIX_TIMESTAMP keeps the instants independent of the JVM and session time zones.
         */
        fun select(viewer: String = "d.owner_subject") =
            """
            SELECT d.*, parent.id AS visible_parent_id, ((d.is_hidden AND d.owner_subject <=> $viewer) OR hidden.dashboard_id IS NOT NULL) AS hidden,
                UNIX_TIMESTAMP(d.created_at) * 1000 AS created_ms, UNIX_TIMESTAMP(d.updated_at) * 1000 AS updated_ms,
                COALESCE(parent.updated_at > d.parent_synced_at, FALSE) AS parent_changed,
                (SELECT COUNT(*) FROM dashboard child WHERE child.parent_id = d.id) AS copy_count
            FROM dashboard d LEFT JOIN dashboard parent ON parent.id = d.parent_id AND ${visibleTo("parent", viewer)}
                LEFT JOIN dashboard_hidden_default hidden ON hidden.dashboard_id = d.id AND hidden.owner_subject = $viewer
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

        val VISIBLE_PARENT = "EXISTS (SELECT 1 FROM dashboard p WHERE p.id = d.parent_id AND ${visibleTo("p", "d.owner_subject")})"
    }
}
