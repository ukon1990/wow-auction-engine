package net.jonasmf.auctionengine.gamedata.route

import net.jonasmf.auctionengine.addon.dataBuild
import net.jonasmf.auctionengine.gamedata.LOOT_KINDS
import net.jonasmf.auctionengine.gamedata.LootedItem
import net.jonasmf.auctionengine.gamedata.PriceHouse
import net.jonasmf.auctionengine.gamedata.WorldSourceKind
import net.jonasmf.auctionengine.gamedata.ZoneLootRow
import net.jonasmf.auctionengine.gamedata.countedLootJoins
import net.jonasmf.auctionengine.gamedata.countedLootSql
import net.jonasmf.auctionengine.gamedata.countedSourceSql
import net.jonasmf.auctionengine.gamedata.countedSql
import net.jonasmf.auctionengine.gamedata.gatherProfession
import net.jonasmf.auctionengine.gamedata.inLootScopeSql
import net.jonasmf.auctionengine.gamedata.itemPrice
import net.jonasmf.auctionengine.gamedata.lootScopeCte
import net.jonasmf.auctionengine.gamedata.lootScopeJoins
import net.jonasmf.auctionengine.gamedata.params
import net.jonasmf.auctionengine.gamedata.pricesCte
import net.jonasmf.auctionengine.generated.model.DataBuild
import net.jonasmf.auctionengine.repository.itemColumns
import net.jonasmf.auctionengine.repository.itemJoin
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet

/** One contributed spot of an NPC or object on a map, with the accounts that saw it there. */
data class RoutePlaceRow(
    val kind: WorldSourceKind,
    val refId: Int,
    val name: String?,
    val x: Double,
    val y: Double,
    val players: Int,
)

/** One way of looting a source (the addon's tally): loots opened and coin under the patch rule. */
data class RouteTallyRow(
    val kind: WorldSourceKind,
    val refId: Int,
    val sourceKind: String,
    val opened: Int,
    val coin: Long?,
    val dataBuild: DataBuild?,
)

/** An item's name, quality and icon in the request's locale. */
data class RouteItemRow(
    val name: String?,
    val quality: String?,
    val mediaUrl: String?,
)

/** CTE `r`: the NPCs and objects with places on the map, and the patch rule of their loot (fishing aside). */
private val MAP_SOURCES =
    """
    r AS (SELECT DISTINCT kind, ref_id FROM contrib_place WHERE game_version_id = :gameVersionId AND map_id = :mapId AND NOT seen),
    k AS (SELECT * FROM ($LOOT_KINDS) k0 WHERE source_kind <> 'fishing'),
    ${lootScopeCte("SELECT k.source_kind, r.ref_id AS source_id FROM r JOIN k ON k.kind = r.kind")}
    """.trimIndent()

private fun ResultSet.kind() = WorldSourceKind.entries.first { it.place == getString("kind") }

/**
 * A map's places and loot for farming routes, read whole (no place cap: a route must not lose a target), one map at a
 * time; RouteService caches them.
 */
@Repository
class RouteRepository(
    jdbcTemplate: JdbcTemplate,
) {
    private val jdbc = NamedParameterJdbcTemplate(jdbcTemplate)

    /** Every distinct spot on the map with its source's newest name. */
    fun places(
        gameVersionId: Int,
        mapId: Int,
    ): List<RoutePlaceRow> =
        jdbc.query(
            """
            WITH p AS (
                SELECT cp.kind, cp.ref_id, cp.x, cp.y, COUNT(DISTINCT ac.owner_subject) AS players
                FROM contrib_place cp JOIN addon_collector ac ON ac.id = cp.collector_id
                WHERE cp.game_version_id = :gameVersionId AND cp.map_id = :mapId AND NOT cp.seen
                GROUP BY cp.kind, cp.ref_id, cp.x, cp.y
            ),
            n AS (
                SELECT r.kind, r.ref_id,
                       IF(r.kind = 'npc', ${WorldSourceKind.NPC.nameSql("r.ref_id")}, ${WorldSourceKind.OBJECT.nameSql("r.ref_id")}) AS name
                FROM (SELECT DISTINCT kind, ref_id FROM p) r
            )
            SELECT p.*, n.name FROM p JOIN n ON n.kind = p.kind AND n.ref_id = p.ref_id
            ORDER BY p.kind, p.ref_id, p.x, p.y
            """.trimIndent(),
            mapOf("gameVersionId" to gameVersionId, "mapId" to mapId),
        ) { rs, _ -> RoutePlaceRow(rs.kind(), rs.getInt("ref_id"), rs.getString("name"), rs.getDouble("x"), rs.getDouble("y"), rs.getInt("players")) }

    /** Loots opened and coin per loot kind of the map's sources, counted and under the patch rule like zone places. */
    fun tallies(
        gameVersionId: Int,
        mapId: Int,
    ): List<RouteTallyRow> =
        jdbc.query(
            """
            WITH $MAP_SOURCES
            SELECT r.kind, r.ref_id, ls.source_kind, SUM(ls.opened) AS opened, SUM(ls.coin) AS coin,
                   MAX(ls_sc.build_scope) AS build_scope, MAX(ls_sc.build) AS build
            FROM r JOIN k ON k.kind = r.kind
            JOIN contrib_loot_source ls ON ls.game_version_id = :gameVersionId AND ls.source_kind = k.source_kind AND ls.source_id = r.ref_id
            ${lootScopeJoins("ls")}
            WHERE ${countedSourceSql("ls")} AND ${inLootScopeSql("ls")}
            GROUP BY r.kind, r.ref_id, ls.source_kind
            ORDER BY r.kind, r.ref_id, ls.source_kind
            """.trimIndent(),
            mapOf("gameVersionId" to gameVersionId, "mapId" to mapId),
        ) { rs, _ ->
            RouteTallyRow(
                rs.kind(), rs.getInt("ref_id"), rs.getString("source_kind"), rs.getInt("opened"),
                rs.getLong("coin").takeUnless { rs.wasNull() }, rs.dataBuild(),
            )
        }

    /** The counted loot items of the map's sources per loot kind, priced on [house] (as `WorldRepository.zoneLoot`). */
    fun loot(
        gameVersionId: Int,
        mapId: Int,
        house: PriceHouse,
    ): List<ZoneLootRow> =
        jdbc.query(
            """
            WITH $MAP_SOURCES,
            li AS (
                SELECT r.kind, r.ref_id, li.source_kind, li.item_id, SUM(${countedSql("li", "held")}) AS held, SUM(${countedSql("li", "amount")}) AS amount
                FROM r JOIN k ON k.kind = r.kind
                JOIN contrib_loot_item li ON li.game_version_id = :gameVersionId AND li.source_kind = k.source_kind AND li.source_id = r.ref_id
                ${countedLootJoins("li")} ${lootScopeJoins("li")}
                WHERE ${countedLootSql("li")} AND ${inLootScopeSql("li")}
                GROUP BY r.kind, r.ref_id, li.source_kind, li.item_id
            ),
            ${pricesCte("SELECT DISTINCT item_id FROM li", gameVersionId)}
            SELECT li.kind, li.ref_id, li.source_kind, li.held, li.amount, prices.* FROM li JOIN prices ON prices.item_id = li.item_id
            ORDER BY li.kind, li.ref_id, li.source_kind, li.item_id
            """.trimIndent(),
            mapOf("gameVersionId" to gameVersionId, "mapId" to mapId) + house.params(),
        ) { rs, _ ->
            ZoneLootRow(
                kind = rs.kind(),
                refId = rs.getInt("ref_id"),
                sourceKind = rs.getString("source_kind"),
                itemId = rs.getInt("item_id"),
                item = LootedItem(rs.getInt("amount"), rs.itemPrice(), rs.gatherProfession()),
                held = rs.getInt("held"),
            )
        }

    /** Every map with a place of an NPC or object whose counted loot held [itemId] (fishing has no place). */
    fun itemMaps(
        gameVersionId: Int,
        itemId: Int,
    ): List<Int> =
        jdbc.query(
            """
            SELECT DISTINCT p.map_id
            FROM (SELECT DISTINCT li.source_kind, li.source_id FROM contrib_loot_item li ${countedLootJoins("li")}
                  WHERE li.game_version_id = :gameVersionId AND li.item_id = :itemId AND li.source_kind <> 'fishing' AND ${countedLootSql("li")}) s
            JOIN contrib_place p ON p.game_version_id = :gameVersionId AND p.kind = IF(s.source_kind = 'object', 'object', 'npc')
                AND p.ref_id = s.source_id AND NOT p.seen
            ORDER BY p.map_id
            """.trimIndent(),
            mapOf("gameVersionId" to gameVersionId, "itemId" to itemId),
        ) { rs, _ -> rs.getInt("map_id") }

    /** [itemIds]' names in the [locale] column, qualities and icons. */
    fun items(
        gameVersionId: Int,
        itemIds: Collection<Int>,
        locale: String,
    ): Map<Int, RouteItemRow> =
        if (itemIds.isEmpty()) {
            emptyMap()
        } else {
            jdbc
                .query(
                    "SELECT k.item_id, ${itemColumns(locale)} FROM (SELECT DISTINCT id AS item_id FROM v_item WHERE id IN (:itemIds)) k ${itemJoin("k.item_id", gameVersionId)}",
                    mapOf("itemIds" to itemIds),
                ) { rs, _ -> rs.getInt("item_id") to RouteItemRow(rs.getString("item_name"), rs.getString("item_quality"), rs.getString("item_media_url")) }
                .toMap()
        }
}
