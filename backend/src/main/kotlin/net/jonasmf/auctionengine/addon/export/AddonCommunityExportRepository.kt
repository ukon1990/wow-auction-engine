package net.jonasmf.auctionengine.addon.export

import net.jonasmf.auctionengine.constant.GameVersion
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowCallbackHandler
import org.springframework.stereotype.Repository
import java.sql.ResultSet

/**
 * The contributed sightings of a game version in the shape of the addon's sightings store (`Tradewright.SOURCE_DATA`,
 * `Tradewright_SourceLogic.lua`): every table is `key -> value` with Lua-ready keys (numbers or strings) and values
 * (numbers, strings, booleans, maps and lists), in a stable order.
 */
@Repository
class AddonCommunityExportRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    /** `npcs`, `objects`, `sold`, `taught`, `ranks`, `recipeItems`, `tallies` and `yields` (the last two under epoch 0). */
    fun store(gameVersion: GameVersion): Map<String, Map<*, *>> {
        val id = gameVersion.id
        val places = places(id)
        return linkedMapOf(
            "npcs" to sightings("SELECT npc_id, MAX(name), $FACTION FROM contrib_npc WHERE game_version_id = ? GROUP BY npc_id", id, places["npc"]),
            "objects" to sightings("SELECT object_id, MAX(name), NULL FROM contrib_object WHERE game_version_id = ? GROUP BY object_id", id, places["object"]),
            "sold" to sold(id),
            "taught" to trainers(id, "taught"),
            "ranks" to trainers(id, "rank"),
            "recipeItems" to recipeItems(id),
            "tallies" to mapOf(0L to tallies(id)),
            "yields" to mapOf(0L to yields(id)),
        )
    }

    /** `{ [recipeName] = itemID }`. */
    private fun recipeItems(gameVersionId: Int): Map<*, *> =
        sortedMapOf<String, Any>().also { items ->
            each("SELECT recipe_name, MAX(item_id) FROM contrib_recipe_item WHERE game_version_id = ? GROUP BY recipe_name", gameVersionId) { rs ->
                items[rs.getString(1)] = rs.getLong(2)
            }
        }

    /** NPCs or objects (`id, name, faction`) with their places; places without a named row still count. */
    private fun sightings(
        sql: String,
        gameVersionId: Int,
        places: Map<Long, List<List<Any>>>?,
    ): Map<*, *> {
        val rows = sortedMapOf<Long, MutableMap<String, Any>>()
        each("$sql ORDER BY 1", gameVersionId) { rs ->
            rows[rs.getLong(1)] =
                linkedMapOf<String, Any>().apply {
                    rs.getString(2)?.let { put("name", it) }
                    rs.getString(3)?.let { put("faction", it) }
                }
        }
        places.orEmpty().forEach { (refId, list) -> rows.getOrPut(refId) { linkedMapOf() }["places"] = list }
        rows.values.forEach { it.putIfAbsent("places", emptyList<Any>()) }
        return rows
    }

    /**
     * Places per kind and id: everyone's places merged per [PLACE_GRID] cell (the addon's `PLACE_GRID`), the most
     * reported first, at most [PLACES_PER_MAP] per map, as `{ mapID, x, y }`.
     */
    private fun places(gameVersionId: Int): Map<String, Map<Long, List<List<Any>>>> {
        val result = mutableMapOf<String, MutableMap<Long, MutableList<List<Any>>>>()
        val perMap = mutableMapOf<Triple<String, Long, Long>, Int>()
        each(
            """
            SELECT kind, ref_id, map_id, ROUND(AVG(x), 3), ROUND(AVG(y), 3)
            FROM contrib_place WHERE game_version_id = ?
            GROUP BY kind, ref_id, map_id, FLOOR(x / $PLACE_GRID), FLOOR(y / $PLACE_GRID)
            ORDER BY kind, ref_id, map_id, COUNT(*) DESC, 4, 5
            """.trimIndent(),
            gameVersionId,
        ) { rs ->
            val kind = rs.getString(1)
            val refId = rs.getLong(2)
            val mapId = rs.getLong(3)
            val count = perMap.merge(Triple(kind, refId, mapId), 1, Int::plus)!!
            if (count <= PLACES_PER_MAP) {
                result.getOrPut(kind) { mutableMapOf() }.getOrPut(refId) { mutableListOf() } +=
                    listOf(mapId, rs.getBigDecimal(4), rs.getBigDecimal(5))
            }
        }
        return result
    }

    /** `{ [itemID] = { [npcID] = { price, limited, seenAt } } }`, the newest sighting of each vendor and item. */
    private fun sold(gameVersionId: Int): Map<*, *> {
        val sold = sortedMapOf<Long, MutableMap<Any, Any>>()
        each(
            """
            SELECT item_id, npc_id, price, limited, seen_at FROM (
                SELECT v.*, ROW_NUMBER() OVER (PARTITION BY item_id, npc_id ORDER BY seen_at DESC) AS rn
                FROM contrib_vendor_item v WHERE game_version_id = ?
            ) newest WHERE rn = 1 ORDER BY item_id, npc_id
            """.trimIndent(),
            gameVersionId,
        ) { rs ->
            sold.getOrPut(rs.getLong(1)) { linkedMapOf() }[rs.getLong(2)] =
                linkedMapOf<String, Any>().apply {
                    put("price", rs.getBigDecimal(3).stripTrailingZeros())
                    rs.getObject(4)?.let { put("limited", (it as Number).toLong()) }
                    put("seenAt", rs.getLong(5))
                }
        }
        return sold
    }

    /** `{ [skillLineID] = { [service] = { skillRequired, cost, seenAt, npcs = { [npcID] = true } } } }`; newest terms win. */
    private fun trainers(
        gameVersionId: Int,
        kind: String,
    ): Map<*, *> {
        val lines = sortedMapOf<Long, MutableMap<Any, Any>>()
        each(
            """
            SELECT skill_line_id, service, npc_id, skill_required, cost, seen_at FROM contrib_trainer
            WHERE game_version_id = ? AND kind = '$kind' ORDER BY skill_line_id, service, seen_at DESC, npc_id
            """.trimIndent(),
            gameVersionId,
        ) { rs ->
            @Suppress("UNCHECKED_CAST")
            val service =
                lines.getOrPut(rs.getLong(1)) { java.util.TreeMap() }.getOrPut(rs.getString(2)) {
                    linkedMapOf<String, Any>().apply {
                        rs.getObject(4)?.let { put("skillRequired", (it as Number).toLong()) }
                        rs.getObject(5)?.let { put("cost", (it as Number).toLong()) }
                        put("seenAt", rs.getLong(6))
                        put("npcs", sortedMapOf<Long, Boolean>())
                    }
                } as MutableMap<String, Any>
            @Suppress("UNCHECKED_CAST")
            (service.getValue("npcs") as MutableMap<Long, Boolean>)[rs.getLong(3)] = true
        }
        return lines
    }

    /** `{ [sourceKey] = { opened, coin, items = { [itemID] = count } } }` summed over collectors and epochs. */
    private fun tallies(gameVersionId: Int): Map<*, *> {
        val tallies = sortedMapOf<String, MutableMap<String, Any>>()
        each(
            "SELECT source_kind, source_id, SUM(opened), SUM(coin) FROM contrib_loot_source WHERE game_version_id = ? GROUP BY source_kind, source_id",
            gameVersionId,
        ) { rs ->
            tallies[sourceKey(rs)] =
                linkedMapOf<String, Any>("opened" to rs.getLong(3)).apply {
                    rs.getObject(4)?.let { put("coin", (it as Number).toLong()) }
                    put("items", sortedMapOf<Long, Any>())
                }
        }
        each(
            """
            SELECT source_kind, source_id, item_id, SUM(held), SUM(amount) FROM contrib_loot_item WHERE game_version_id = ?
            GROUP BY source_kind, source_id, item_id
            """.trimIndent(),
            gameVersionId,
        ) { rs ->
            val held = rs.getLong(4)
            val amount = rs.getLong(5)
            @Suppress("UNCHECKED_CAST")
            val items = tallies.getOrPut(sourceKey(rs)) { linkedMapOf("opened" to 0L, "items" to sortedMapOf<Long, Any>()) }["items"]
                as MutableMap<Long, Any>
            // The addon's SavedItemCount: one number while each loot held exactly one.
            items[rs.getLong(3)] = if (held == amount) held else linkedMapOf("held" to held, "amount" to amount)
        }
        return tallies
    }

    /** `{ [yieldKey] = { casts, inputs, single, items = { [itemID] = amount }, hits = { [itemID] = casts } } }`. */
    private fun yields(gameVersionId: Int): Map<*, *> {
        val yields = sortedMapOf<String, MutableMap<String, Any>>()
        each(
            "SELECT yield_key, SUM(casts), SUM(inputs), SUM(single) FROM contrib_salvage WHERE game_version_id = ? GROUP BY yield_key",
            gameVersionId,
        ) { rs ->
            yields[rs.getString(1)] =
                linkedMapOf<String, Any>("casts" to rs.getLong(2)).apply {
                    rs.getObject(3)?.let { put("inputs", (it as Number).toLong()) }
                    rs.getObject(4)?.let { put("single", (it as Number).toLong()) }
                    put("items", sortedMapOf<Long, Long>())
                    put("hits", sortedMapOf<Long, Long>())
                }
        }
        each(
            "SELECT yield_key, item_id, SUM(amount), SUM(hits) FROM contrib_salvage_item WHERE game_version_id = ? GROUP BY yield_key, item_id",
            gameVersionId,
        ) { rs ->
            val record = yields[rs.getString(1)] ?: return@each
            @Suppress("UNCHECKED_CAST")
            (record.getValue("items") as MutableMap<Long, Long>)[rs.getLong(2)] = rs.getLong(3)
            rs.getObject(4)?.let {
                @Suppress("UNCHECKED_CAST")
                (record.getValue("hits") as MutableMap<Long, Long>)[rs.getLong(2)] = (it as Number).toLong()
            }
        }
        return yields
    }

    private fun sourceKey(rs: ResultSet) = SOURCE_PREFIX.getValue(rs.getString(1)) + rs.getLong(2)

    /** Calls [row] for each row of [sql], whose one `?` is [gameVersionId]. */
    private fun each(
        sql: String,
        gameVersionId: Int,
        row: (ResultSet) -> Unit,
    ) = jdbcTemplate.query(sql, RowCallbackHandler { row(it) }, gameVersionId)

    private companion object {
        const val PLACE_GRID = 0.02
        const val PLACES_PER_MAP = 12
        const val FACTION = "IF(COUNT(DISTINCT faction) > 1, 'both', MAX(faction))"
        val SOURCE_PREFIX = mapOf("kill" to "n", "gather" to "g", "pickpocket" to "p", "object" to "o", "fishing" to "f")
    }
}
