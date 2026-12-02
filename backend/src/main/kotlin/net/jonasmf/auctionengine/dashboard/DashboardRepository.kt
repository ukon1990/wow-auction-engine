package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.config.JsonMappers
import net.jonasmf.auctionengine.generated.model.Dashboard
import net.jonasmf.auctionengine.generated.model.DashboardDefinition
import net.jonasmf.auctionengine.generated.model.DashboardRequest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.support.GeneratedKeyHolder
import org.springframework.stereotype.Repository
import tools.jackson.core.type.TypeReference
import java.sql.ResultSet
import java.sql.Statement
import java.time.Instant
import java.time.ZoneOffset

/** A stored dashboard with its owner (`null` for defaults), which the API model does not expose. */
data class StoredDashboard(
    val ownerSubject: String?,
    val dashboard: Dashboard,
)

/**
 * Owner-scoped persistence for dashboards. `ownerSubject = null` addresses defaults (`owner_subject <=> ?`).
 * `updated_at` moves only on content changes (title, description, tags, definition).
 */
@Repository
class DashboardRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    private val json = JsonMappers.storage

    /** Inserts a dashboard; a copy's `parent_synced_at` is taken from the parent's `updated_at` in SQL. */
    fun insert(
        ownerSubject: String?,
        request: DashboardRequest,
        position: Int,
        parentId: Long? = null,
    ): Long {
        val kind = if (ownerSubject == null) Dashboard.Kind.DEFAULT else Dashboard.Kind.USER
        val args = listOf(ownerSubject, kind.value, position, parentId) + request.contentArgs() + listOf(request.isPublic, request.isHidden, parentId)
        val keys = GeneratedKeyHolder()
        jdbcTemplate.update({ connection ->
            connection.prepareStatement(INSERT, Statement.RETURN_GENERATED_KEYS).apply { args.forEachIndexed { index, arg -> setObject(index + 1, arg) } }
        }, keys)
        return keys.key!!.toLong()
    }

    fun update(
        id: Long,
        ownerSubject: String?,
        request: DashboardRequest,
    ): Boolean {
        val content = request.contentArgs()
        return jdbcTemplate.update(UPDATE, *(content + content + listOf(request.isPublic, request.isHidden, id, ownerSubject)).toTypedArray()) > 0
    }

    fun delete(
        id: Long,
        ownerSubject: String?,
    ): Boolean = jdbcTemplate.update("DELETE FROM dashboard WHERE id = ? AND owner_subject <=> ?", id, ownerSubject) > 0

    /** Unscoped lookup for admin use. */
    fun findById(id: Long): StoredDashboard? = jdbcTemplate.query("$SELECT WHERE d.id = ?", { rs, _ -> rs.toStored() }, id).firstOrNull()

    /** The viewer's own dashboard, a public user dashboard or a published default. */
    fun findVisible(
        id: Long,
        viewerSubject: String?,
    ): StoredDashboard? =
        jdbcTemplate.query("$SELECT WHERE d.id = ? AND (d.is_public OR d.owner_subject = ?)", { rs, _ -> rs.toStored() }, id, viewerSubject).firstOrNull()

    fun listByOwner(ownerSubject: String): List<Dashboard> =
        jdbcTemplate.query("$SELECT WHERE d.owner_subject = ? ORDER BY d.position, d.id", { rs, _ -> rs.toStored().dashboard }, ownerSubject)

    fun listDefaults(publishedOnly: Boolean): List<Dashboard> =
        jdbcTemplate.query(
            "$SELECT WHERE d.kind = 'default' AND (d.is_public OR NOT ?) ORDER BY d.position, d.id",
            { rs, _ -> rs.toStored().dashboard },
            publishedOnly,
        )

    fun nextPosition(ownerSubject: String?): Int =
        jdbcTemplate.queryForObject("SELECT COALESCE(MAX(position) + 1, 0) FROM dashboard WHERE owner_subject <=> ?", Int::class.java, ownerSubject)!!

    fun countByOwner(ownerSubject: String): Int =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dashboard WHERE owner_subject = ?", Int::class.java, ownerSubject)!!

    fun countChildren(parentId: Long): Int = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dashboard WHERE parent_id = ?", Int::class.java, parentId)!!

    private fun DashboardRequest.contentArgs(): List<Any?> = listOf(title, description, json.writeValueAsString(tags), json.writeValueAsString(definition))

    private fun ResultSet.toStored() =
        StoredDashboard(
            ownerSubject = getString("owner_subject"),
            dashboard =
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
                    position = getInt("position"),
                    definition = json.readValue(getString("definition"), DashboardDefinition::class.java),
                    createdAt = utc("created_ms"),
                    updatedAt = utc("updated_ms"),
                ),
        )

    private fun ResultSet.utc(column: String) = Instant.ofEpochMilli(getLong(column)).atOffset(ZoneOffset.UTC)

    private companion object {
        val STRING_LIST = object : TypeReference<List<String>>() {}
        // UNIX_TIMESTAMP keeps the instants independent of the JVM and session time zones.
        const val SELECT = """
            SELECT d.*, UNIX_TIMESTAMP(d.created_at) * 1000 AS created_ms, UNIX_TIMESTAMP(d.updated_at) * 1000 AS updated_ms,
                COALESCE(parent.updated_at > d.parent_synced_at, FALSE) AS parent_changed
            FROM dashboard d LEFT JOIN dashboard parent ON parent.id = d.parent_id
        """
        const val INSERT = """
            INSERT INTO dashboard
                (owner_subject, kind, position, parent_id, title, description, tags, definition, is_public, is_hidden, parent_synced_at)
            SELECT ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, parent.updated_at
            FROM (SELECT 1) one LEFT JOIN dashboard parent ON parent.id = ?
        """

        // MariaDB applies SET left to right, so updated_at compares against the old content first (binary, not collation).
        const val UPDATE = """
            UPDATE dashboard SET
                updated_at = IF(BINARY title <=> BINARY ? AND BINARY description <=> BINARY ? AND BINARY tags <=> BINARY ?
                    AND BINARY definition <=> BINARY ?, updated_at, CURRENT_TIMESTAMP(3)),
                title = ?, description = ?, tags = ?, definition = ?, is_public = ?, is_hidden = ?
            WHERE id = ? AND owner_subject <=> ?
        """
    }
}
