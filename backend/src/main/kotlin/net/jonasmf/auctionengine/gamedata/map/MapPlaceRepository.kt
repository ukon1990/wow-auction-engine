package net.jonasmf.auctionengine.gamedata.map

import net.jonasmf.auctionengine.generated.model.PlaceKindCounts
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository

/** The NPCs and objects an item comes from. */
data class ItemPlaceRefs(
    val npcIds: Set<Int>,
    val objectIds: Set<Int>,
)

operator fun PlaceKindCounts.plus(other: PlaceKindCounts) =
    PlaceKindCounts(node + other.node, mob + other.mob, vendor + other.vendor, trainer + other.trainer)

fun PlaceKindCounts.total() = node + mob + vendor + trainer

/** The maps players contributed places on. */
@Repository
class MapPlaceRepository(
    private val jdbc: JdbcTemplate,
) {
    fun mapIds(gameVersionId: Int): Set<Int> =
        jdbc.queryForList("SELECT DISTINCT map_id FROM contrib_place WHERE game_version_id = ?", Int::class.java, gameVersionId).filterNotNull().toSet()

    fun mapIdsOfImport(importId: Long): Set<Int> =
        jdbc.queryForList("SELECT DISTINCT map_id FROM contrib_place WHERE import_id = ?", Int::class.java, importId).filterNotNull().toSet()

    /**
     * Distinct places per map and kind, the World places' `role`: objects are nodes, NPCs vendors when they sell
     * anything, else trainers when they train, else mobs. Only those of [refs] when given.
     */
    fun placesByKind(
        gameVersionId: Int,
        refs: ItemPlaceRefs?,
    ): Map<Int, PlaceKindCounts> {
        val only = if (refs == null) "" else "AND ((kind = 'npc' AND ref_id IN (:npcIds)) OR (kind = 'object' AND ref_id IN (:objectIds)))"
        return NamedParameterJdbcTemplate(jdbc)
            .query(
                """
                WITH p AS (SELECT DISTINCT kind, ref_id, map_id, x, y FROM contrib_place WHERE game_version_id = :gameVersionId $only),
                r AS (
                    SELECT s.kind, s.ref_id,
                           CASE WHEN s.kind = 'object' THEN 'node'
                                WHEN EXISTS (SELECT 1 FROM contrib_vendor_item v WHERE v.game_version_id = :gameVersionId AND v.npc_id = s.ref_id)
                                    THEN 'vendor'
                                WHEN EXISTS (SELECT 1 FROM contrib_trainer t WHERE t.game_version_id = :gameVersionId AND t.npc_id = s.ref_id)
                                    THEN 'trainer'
                                ELSE 'mob' END AS role
                    FROM (SELECT DISTINCT kind, ref_id FROM p) s
                )
                SELECT p.map_id, SUM(r.role = 'node') AS node, SUM(r.role = 'mob') AS mob, SUM(r.role = 'vendor') AS vendor,
                       SUM(r.role = 'trainer') AS trainer
                FROM p JOIN r ON r.kind = p.kind AND r.ref_id = p.ref_id
                GROUP BY p.map_id
                """.trimIndent(),
                // IN () is invalid SQL; -1 is no id.
                mapOf(
                    "gameVersionId" to gameVersionId,
                    "npcIds" to refs?.npcIds.orEmpty().ifEmpty { setOf(-1) },
                    "objectIds" to refs?.objectIds.orEmpty().ifEmpty { setOf(-1) },
                ),
            ) { rs, _ -> rs.getInt("map_id") to PlaceKindCounts(rs.getInt("node"), rs.getInt("mob"), rs.getInt("vendor"), rs.getInt("trainer")) }
            .toMap()
    }
}
