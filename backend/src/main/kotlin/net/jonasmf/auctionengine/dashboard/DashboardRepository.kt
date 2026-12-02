package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.config.JsonMappers
import net.jonasmf.auctionengine.generated.model.Dashboard
import net.jonasmf.auctionengine.generated.model.DashboardDefinition
import net.jonasmf.auctionengine.generated.model.DashboardRequest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.SimpleJdbcInsert
import org.springframework.stereotype.Repository
import tools.jackson.core.type.TypeReference
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.ZoneOffset

/** A stored dashboard with its owner (`null` for defaults), which the API model does not expose. */
data class StoredDashboard(
    val ownerSubject: String?,
    val dashboard: Dashboard,
)

@Repository
class DashboardRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    private val json = JsonMappers.storage
    private val insert = SimpleJdbcInsert(jdbcTemplate).withTableName("dashboard").usingGeneratedKeyColumns("id")

    fun insert(
        ownerSubject: String?,
        kind: Dashboard.Kind,
        request: DashboardRequest,
        position: Int,
        parentId: Long? = null,
    ): Long =
        insert
            .executeAndReturnKey(
                request.toColumns() +
                    mapOf(
                        "owner_subject" to ownerSubject,
                        "kind" to kind.value,
                        "position" to position,
                        "parent_id" to parentId,
                        "parent_synced_at" to parentId?.let(::parentUpdatedAt),
                    ),
            ).toLong()

    /** Copies remember the parent's `updated_at`, so a later parent edit shows as `parentChanged`. */
    private fun parentUpdatedAt(parentId: Long): Timestamp? =
        jdbcTemplate.query("SELECT updated_at FROM dashboard WHERE id = ?", { rs, _ -> rs.getTimestamp(1) }, parentId).firstOrNull()

    fun update(
        id: Long,
        request: DashboardRequest,
    ): Boolean {
        val columns = request.toColumns()
        return jdbcTemplate.update(
            "UPDATE dashboard SET ${columns.keys.joinToString { "$it = ?" }} WHERE id = ?",
            *columns.values.toTypedArray(),
            id,
        ) > 0
    }

    fun delete(id: Long): Boolean = jdbcTemplate.update("DELETE FROM dashboard WHERE id = ?", id) > 0

    fun findById(id: Long): StoredDashboard? = jdbcTemplate.query("$SELECT WHERE d.id = ?", { rs, _ -> rs.toStored() }, id).firstOrNull()

    fun listByOwner(ownerSubject: String): List<Dashboard> =
        jdbcTemplate.query("$SELECT WHERE d.owner_subject = ? ORDER BY d.position, d.id", { rs, _ -> rs.toStored().dashboard }, ownerSubject)

    fun listByKind(kind: Dashboard.Kind): List<Dashboard> =
        jdbcTemplate.query("$SELECT WHERE d.kind = ? ORDER BY d.position, d.id", { rs, _ -> rs.toStored().dashboard }, kind.value)

    fun nextPositionForOwner(ownerSubject: String): Int =
        jdbcTemplate.queryForObject("SELECT COALESCE(MAX(position) + 1, 0) FROM dashboard WHERE owner_subject = ?", Int::class.java, ownerSubject)!!

    fun nextPositionForDefaults(): Int =
        jdbcTemplate.queryForObject("SELECT COALESCE(MAX(position) + 1, 0) FROM dashboard WHERE kind = ?", Int::class.java, Dashboard.Kind.DEFAULT.value)!!

    fun countByOwner(ownerSubject: String): Int =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dashboard WHERE owner_subject = ?", Int::class.java, ownerSubject)!!

    fun countChildren(parentId: Long): Int = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dashboard WHERE parent_id = ?", Int::class.java, parentId)!!

    private fun DashboardRequest.toColumns(): Map<String, Any?> =
        linkedMapOf(
            "title" to title,
            "description" to description,
            "tags" to json.writeValueAsString(tags),
            "is_public" to isPublic,
            "is_hidden" to isHidden,
            "definition" to json.writeValueAsString(definition),
        )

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
                    createdAt = getTimestamp("created_at").toInstant().atOffset(ZoneOffset.UTC),
                    updatedAt = getTimestamp("updated_at").toInstant().atOffset(ZoneOffset.UTC),
                ),
        )

    private companion object {
        val STRING_LIST = object : TypeReference<List<String>>() {}
        const val SELECT = """
            SELECT d.*, COALESCE(parent.updated_at > d.parent_synced_at, FALSE) AS parent_changed
            FROM dashboard d LEFT JOIN dashboard parent ON parent.id = d.parent_id
        """
    }
}
