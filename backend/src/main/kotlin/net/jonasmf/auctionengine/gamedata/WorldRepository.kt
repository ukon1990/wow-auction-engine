package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.addon.dataBuild
import net.jonasmf.auctionengine.auction.repository.DestroyValueSql
import net.jonasmf.auctionengine.auction.repository.SaleMetricSql
import net.jonasmf.auctionengine.auction.repository.currentUnitPriceSql
import net.jonasmf.auctionengine.auction.repository.escapeLike
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.generated.model.AddonPlace
import net.jonasmf.auctionengine.generated.model.DataBuild
import net.jonasmf.auctionengine.generated.model.WorldProfession
import net.jonasmf.auctionengine.generated.model.WorldSearchItemsInner
import net.jonasmf.auctionengine.generated.model.WorldSourceSellsInner
import net.jonasmf.auctionengine.generated.model.WorldSourceTrainsInner
import net.jonasmf.auctionengine.repository.itemColumns
import net.jonasmf.auctionengine.repository.itemJoin
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.math.RoundingMode
import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

private const val MAX_ZONE_PLACES = 2000
private const val MAX_SOURCE_PLACES = 500
internal const val SEARCH_LIMIT = 10

/** An NPC or object: its contributed table and the loot kinds that come from it. */
enum class WorldSourceKind(
    val place: String,
    val table: String,
    val idColumn: String,
    val lootKinds: List<String>,
) {
    /** Gathering is looting a creature's corpse (skinning), so it is an NPC's loot. */
    NPC("npc", "contrib_npc", "npc_id", listOf("kill", "pickpocket", "gather")),
    OBJECT("object", "contrib_object", "object_id", listOf("object", "fishing")),
    ;

    fun nameSql(id: String): String = if (this == NPC) npcNameOf(id) else nameOf(table, idColumn, id)
}

/** The houses an item is priced on: a realm or Forever house, its commodity house and TSM's region (retail only). */
data class PriceHouse(
    val houseId: Int,
    val commodityId: Int,
    val tsmRegion: String?,
)

/** Parameters of [pricesCte]; without a house every price is null. */
internal fun PriceHouse?.params(): Map<String, Any?> =
    mapOf("houseId" to this?.houseId, "commodityId" to this?.commodityId, "tsmRegion" to this?.tsmRegion)

/**
 * CTE `prices` for the item ids [items] selects (column `item_id`) on the requested house: Blizzard's vendor sell
 * price, the current unit price and sold per day as the market search has it (TSM's, else the house's estimate), the
 * gathering profession of gathering materials and, with [disenchantOn], gear's community disenchant value there.
 */
internal fun pricesCte(
    items: String,
    gameVersionId: Int,
    disenchantOn: PriceHouse? = null,
): String {
    val soldPerDay = SaleMetricSql.soldPerDayOfItem("k.item_id", listOf(":houseId", ":commodityId"))
    val destroy = DestroyValueSql(GameVersion.fromId(gameVersionId), ownSubject = null)
    return """
        ${disenchantOn?.let { "${destroy.ctes(it.houseId, it.commodityId)}," }.orEmpty()}
        prices AS (
            SELECT k.item_id, pv.sell_price AS vendor_price, ${currentUnitPriceSql("k.item_id", ":houseId", ":commodityId")} AS unit_price,
                   $soldPerDay AS sold_per_day, ${gatherProfessionSql("ps")} AS gather_profession,
                   ${if (disenchantOn == null) "NULL" else "IF(dv.action = 'disenchant', dv.value, NULL)"} AS disenchant_value
            FROM ($items) k
            LEFT JOIN v_item pv ON pv.id = k.item_id AND pv.game_version_id = $gameVersionId
            LEFT JOIN item_subclass ps ON ps.internal_id = pv.item_subclass_id
            ${if (disenchantOn == null) "" else destroy.join("k.item_id", "pv")}
            LEFT JOIN tsm_region_metric tsm ON tsm.region = :tsmRegion AND tsm.subject_type = 'ITEM' AND tsm.subject_id = k.item_id
        )
        """.trimIndent()
}

internal fun ResultSet.itemPrice() =
    ItemPrice(
        vendor = getLong("vendor_price").takeUnless { wasNull() },
        usual = getLong("unit_price").takeUnless { wasNull() },
        soldPerDay = getDouble("sold_per_day").takeUnless { wasNull() },
        disenchant = getLong("disenchant_value").takeUnless { wasNull() },
    )

internal fun ResultSet.gatherProfession() = getString("gather_profession")?.let(WorldProfession::forValue)

/** Items a place's NPC or object dropped per loot kind (fishing aside). */
data class ZoneLootRow(
    val kind: WorldSourceKind,
    val refId: Int,
    val sourceKind: String,
    val itemId: Int,
    val item: LootedItem,
    /** Loots that held the item. */
    val held: Int = 0,
)

data class LootTotal(
    val sourceKind: String,
    val opened: Int,
    val coin: Long?,
    /** Kills by the collectors and epochs that gathered a counted result from the corpse. */
    val gatherKills: Int,
    val dataBuild: DataBuild?,
)

data class SourceHeader(
    val name: String?,
    val faction: String?,
    val players: Int,
    val lastSeen: OffsetDateTime?,
)

data class ZonePlaceRow(
    val kind: WorldSourceKind,
    val refId: Int,
    val name: String?,
    val x: Double,
    val y: Double,
    val itemsSold: Int,
    val trains: Boolean,
    val kills: Int,
    /** See [LootTotal.gatherKills]. */
    val gatherKills: Int,
    val coin: Long?,
    val itemsDropped: Int,
    val players: Int,
    val pickpockets: Int,
    val pickpocketCoin: Long?,
    /** The patch rule of the main loot (kills or opening). */
    val dataBuild: DataBuild?,
    /** Only sightings at this spot (where players stood when the NPC came into view), no loot place. */
    val seen: Boolean,
)

data class ZoneTotals(
    val players: Int,
    val kills: Int,
    val nodeLoots: Int,
)

data class SearchRow(
    val id: Int,
    val name: String,
    val mapId: Int?,
    val itemsSold: Int,
    val trains: Boolean,
)

/** Distinct items an NPC sells and whether it trains; zero and false for objects ([isNpc] false). */
private fun npcActivity(
    ref: String,
    isNpc: String = "TRUE",
) = """
    (SELECT COUNT(DISTINCT v.item_id) FROM contrib_vendor_item v WHERE v.game_version_id = :gameVersionId AND v.npc_id = $ref AND $isNpc) AS items_sold,
    EXISTS (SELECT 1 FROM contrib_trainer t WHERE t.game_version_id = :gameVersionId AND t.npc_id = $ref AND $isNpc) AS trains
    """.trimIndent()

/** The map the source was seen at most places on. */
private fun mainMap(
    kind: WorldSourceKind,
    ref: String,
) = """
    (SELECT p.map_id FROM contrib_place p WHERE p.game_version_id = :gameVersionId AND p.kind = '${kind.place}' AND p.ref_id = $ref
     GROUP BY p.map_id ORDER BY COUNT(DISTINCT p.x, p.y) DESC, p.map_id LIMIT 1) AS map_id
    """.trimIndent()

/** Contributed NPCs, objects and their places, aggregated on read over all collectors of one game version. */
@Repository
class WorldRepository(
    jdbcTemplate: JdbcTemplate,
) {
    private val jdbc = NamedParameterJdbcTemplate(jdbcTemplate)

    /** Distinct places per map. */
    fun placesPerMap(gameVersionId: Int): Map<Int, Int> =
        jdbc
            .query(
                """
                SELECT map_id, COUNT(*) AS places
                FROM (SELECT DISTINCT kind, ref_id, map_id, x, y FROM contrib_place WHERE game_version_id = :gameVersionId) p
                GROUP BY map_id
                """.trimIndent(),
                mapOf("gameVersionId" to gameVersionId),
            ) { rs, _ -> rs.getInt("map_id") to rs.getInt("places") }
            .toMap()

    fun zonePlaces(
        gameVersionId: Int,
        mapId: Int,
    ): List<ZonePlaceRow> =
        jdbc.query(
            """
            WITH $CAPPED_PLACES,
            ${lootScopeCte(PLACE_SOURCES)},
            s AS (
                SELECT r.kind, r.ref_id,
                       IF(r.kind = 'npc', ${WorldSourceKind.NPC.nameSql("r.ref_id")}, ${WorldSourceKind.OBJECT.nameSql("r.ref_id")}) AS name,
                       ${npcActivity("r.ref_id", "r.kind = 'npc'")},
                       (SELECT COALESCE(SUM(ls.opened), 0) FROM $SCOPED_LOOT WHERE $IN_SCOPE AND $MAIN_LOOT) AS kills,
                       (SELECT SUM(ls.coin) FROM $SCOPED_LOOT WHERE $IN_SCOPE AND $MAIN_LOOT) AS coin,
                       (SELECT COALESCE(SUM(ls.opened), 0) FROM $SCOPED_LOOT WHERE $IN_SCOPE AND $MAIN_LOOT AND ${gatheredSql("ls")}) AS gather_kills,
                       (SELECT COALESCE(SUM(ls.opened), 0) FROM $SCOPED_LOOT WHERE $IN_SCOPE AND $PICKPOCKET) AS pickpockets,
                       (SELECT SUM(ls.coin) FROM $SCOPED_LOOT WHERE $IN_SCOPE AND $PICKPOCKET) AS pickpocket_coin,
                       COALESCE(d.items_dropped, 0) AS items_dropped, msc.build_scope, msc.build
                FROM (SELECT DISTINCT kind, ref_id FROM p) r
                LEFT JOIN $ITEMS_DROPPED d ON d.kind = r.kind AND d.ref_id = r.ref_id
                LEFT JOIN loot_scope msc ON msc.source_kind = IF(r.kind = 'npc', 'kill', 'object') AND msc.source_id = r.ref_id
            )
            SELECT p.*, s.name, s.items_sold, s.trains, s.kills, s.gather_kills, s.coin, s.items_dropped, s.pickpockets, s.pickpocket_coin,
                   s.build_scope, s.build
            FROM p JOIN s ON s.kind = p.kind AND s.ref_id = p.ref_id
            ORDER BY p.kind, p.ref_id, p.seen, p.x, p.y
            """.trimIndent(),
            mapOf("gameVersionId" to gameVersionId, "mapId" to mapId),
        ) { rs, _ ->
            ZonePlaceRow(
                kind = WorldSourceKind.entries.first { it.place == rs.getString("kind") },
                refId = rs.getInt("ref_id"),
                name = rs.getString("name"),
                x = rs.getDouble("x"),
                y = rs.getDouble("y"),
                itemsSold = rs.getInt("items_sold"),
                trains = rs.getBoolean("trains"),
                kills = rs.getInt("kills"),
                gatherKills = rs.getInt("gather_kills"),
                coin = rs.getLong("coin").takeUnless { rs.wasNull() },
                itemsDropped = rs.getInt("items_dropped"),
                players = rs.getInt("players"),
                pickpockets = rs.getInt("pickpockets"),
                pickpocketCoin = rs.getLong("pickpocket_coin").takeUnless { rs.wasNull() },
                dataBuild = rs.dataBuild(),
                seen = rs.getBoolean("seen"),
            )
        }

    /** Accounts that saw places on the map; kills of its NPCs and loots of its objects, under their patch rule like places. */
    fun zoneTotals(
        gameVersionId: Int,
        mapId: Int,
    ): ZoneTotals =
        jdbc
            .query(
            """
            WITH p AS (SELECT kind, ref_id FROM contrib_place WHERE game_version_id = :gameVersionId AND map_id = :mapId),
            ${lootScopeCte(PLACE_SOURCES)}
            SELECT (SELECT COUNT(DISTINCT ac.owner_subject) FROM contrib_place cp JOIN addon_collector ac ON ac.id = cp.collector_id
                    WHERE cp.game_version_id = :gameVersionId AND cp.map_id = :mapId) AS players,
                   COALESCE(SUM(IF(ls.source_kind = 'kill', ls.opened, 0)), 0) AS kills,
                   COALESCE(SUM(IF(ls.source_kind = 'object', ls.opened, 0)), 0) AS node_loots
            FROM (SELECT DISTINCT kind, ref_id FROM p) r JOIN contrib_loot_source ls ON $MAIN_LOOT ${lootScopeJoins("ls")} WHERE $IN_SCOPE
            """.trimIndent(),
            mapOf("gameVersionId" to gameVersionId, "mapId" to mapId),
        ) { rs, _ -> ZoneTotals(rs.getInt("players"), rs.getInt("kills"), rs.getInt("node_loots")) }
            .single()

    /** The counted loot items of the NPCs and objects of the capped places per loot kind, priced on [house]. */
    fun zoneLoot(
        gameVersionId: Int,
        mapId: Int,
        house: PriceHouse,
    ): List<ZoneLootRow> =
        jdbc.query(
            """
            WITH $CAPPED_PLACES,
            ${lootScopeCte(PLACE_SOURCES)},
            li AS (
                SELECT r.kind, r.ref_id, li.source_kind, li.item_id, SUM(${countedSql("li", "held")}) AS held, SUM(${countedSql("li", "amount")}) AS amount
                FROM (SELECT DISTINCT kind, ref_id FROM p) r
                JOIN ($LOOT_KINDS) k ON k.kind = r.kind AND k.source_kind <> 'fishing'
                JOIN contrib_loot_item li ON li.game_version_id = :gameVersionId AND li.source_kind = k.source_kind AND li.source_id = r.ref_id
                ${countedLootJoins("li")} ${lootScopeJoins("li")}
                WHERE ${countedLootSql("li")} AND ${inLootScopeSql("li")}
                GROUP BY r.kind, r.ref_id, li.source_kind, li.item_id
            ),
            ${pricesCte("SELECT DISTINCT item_id FROM li", gameVersionId, house)}
            SELECT li.kind, li.ref_id, li.source_kind, li.held, li.amount, prices.* FROM li JOIN prices ON prices.item_id = li.item_id
            """.trimIndent(),
            mapOf("gameVersionId" to gameVersionId, "mapId" to mapId) + house.params(),
        ) { rs, _ ->
            ZoneLootRow(
                kind = WorldSourceKind.entries.first { it.place == rs.getString("kind") },
                refId = rs.getInt("ref_id"),
                sourceKind = rs.getString("source_kind"),
                itemId = rs.getInt("item_id"),
                item = LootedItem(rs.getInt("amount"), rs.itemPrice(), rs.gatherProfession()),
                held = rs.getInt("held"),
            )
        }

    /** Up to [SEARCH_LIMIT] sources of [kind] that any collector named like [term], by their newest name. */
    fun search(
        gameVersionId: Int,
        kind: WorldSourceKind,
        term: String,
    ): List<SearchRow> =
        jdbc.query(
            """
            SELECT g.*, ${npcActivity("g.ref_id", if (kind == WorldSourceKind.NPC) "TRUE" else "FALSE")}, ${mainMap(kind, "g.ref_id")}
            FROM (
                SELECT m.ref_id, ${kind.nameSql("m.ref_id")} AS name
                FROM (SELECT DISTINCT ${kind.idColumn} AS ref_id FROM ${kind.table} WHERE game_version_id = :gameVersionId AND name LIKE :like ESCAPE '!'
                      ${if (kind == WorldSourceKind.NPC) "UNION $WOWHEAD_NPC_SEARCH" else ""}) m
                ORDER BY name, m.ref_id LIMIT $SEARCH_LIMIT
            ) g
            ORDER BY g.name, g.ref_id
            """.trimIndent(),
            mapOf("gameVersionId" to gameVersionId, "like" to "%${term.escapeLike()}%"),
        ) { rs, _ ->
            SearchRow(
                id = rs.getInt("ref_id"),
                name = rs.getString("name"),
                mapId = rs.getInt("map_id").takeUnless { rs.wasNull() },
                itemsSold = rs.getInt("items_sold"),
                trains = rs.getBoolean("trains"),
            )
        }

    /**
     * Up to [SEARCH_LIMIT] items players saw sold, looted or salvaged, named like [term] in [locale], with the places
     * of the NPCs and objects that sell or drop them (fishing has no place).
     */
    fun searchItems(
        gameVersionId: Int,
        term: String,
        locale: String,
    ): List<WorldSearchItemsInner> =
        jdbc.query(
            """
            WITH m AS (
                SELECT c.item_id, ${itemColumns(locale)}
                FROM (SELECT item_id FROM contrib_vendor_item WHERE game_version_id = :gameVersionId
                      UNION SELECT item_id FROM contrib_loot_item WHERE game_version_id = :gameVersionId
                      UNION SELECT item_id FROM contrib_salvage_item WHERE game_version_id = :gameVersionId) c
                ${itemJoin("c.item_id", gameVersionId)}
                WHERE COALESCE(vn.$locale, vn.en_gb, vn.en_us) LIKE :like ESCAPE '!'
                ORDER BY item_name, c.item_id LIMIT $SEARCH_LIMIT
            ),
            s AS (
                SELECT v.item_id, 'npc' AS kind, v.npc_id AS ref_id FROM contrib_vendor_item v
                WHERE v.game_version_id = :gameVersionId AND v.item_id IN (SELECT item_id FROM m)
                UNION
                SELECT l.item_id, IF(l.source_kind = 'object', 'object', 'npc'), l.source_id FROM contrib_loot_item l
                WHERE l.game_version_id = :gameVersionId AND l.item_id IN (SELECT item_id FROM m) AND l.source_kind <> 'fishing'
            )
            SELECT m.item_id, m.item_name, m.item_quality, m.item_media_url, COUNT(DISTINCT p.kind, p.ref_id, p.map_id, p.x, p.y) AS places
            FROM m LEFT JOIN s ON s.item_id = m.item_id
            LEFT JOIN contrib_place p ON p.game_version_id = :gameVersionId AND p.kind = s.kind AND p.ref_id = s.ref_id
            GROUP BY m.item_id, m.item_name, m.item_quality, m.item_media_url
            ORDER BY m.item_name, m.item_id
            """.trimIndent(),
            mapOf("gameVersionId" to gameVersionId, "like" to "%${term.escapeLike()}%"),
        ) { rs, _ ->
            WorldSearchItemsInner(
                itemId = rs.getInt("item_id"),
                places = rs.getInt("places"),
                name = rs.getString("item_name"),
                quality = rs.getString("item_quality"),
                mediaUrl = rs.getString("item_media_url"),
            )
        }

    fun header(query: WorldSourceQuery): SourceHeader {
        val npc = query.kind == WorldSourceKind.NPC
        val npcOnly = { sql: String -> if (npc) "UNION ALL $sql" else "" }
        return jdbc
            .query(
            """
            SELECT ${query.kind.nameSql(":id")} AS name,
                   ${if (npc) NEWEST_FACTION else "NULL"} AS faction,
                   (SELECT COUNT(DISTINCT ac.owner_subject) FROM (
                        SELECT collector_id FROM ${query.kind.table} WHERE game_version_id = :gameVersionId AND ${query.kind.idColumn} = :id
                        UNION ALL
                        SELECT collector_id FROM contrib_place WHERE game_version_id = :gameVersionId AND kind = :kind AND ref_id = :id
                        UNION ALL
                        SELECT ls.collector_id FROM contrib_loot_source ls
                        WHERE ls.game_version_id = :gameVersionId AND ls.source_kind IN (:lootKinds) AND ls.source_id = :id AND ${countedSourceSql("ls")}
                        ${npcOnly("SELECT collector_id FROM contrib_vendor_item WHERE game_version_id = :gameVersionId AND npc_id = :id")}
                        ${npcOnly("SELECT collector_id FROM contrib_trainer WHERE game_version_id = :gameVersionId AND npc_id = :id")}
                   ) c JOIN addon_collector ac ON ac.id = c.collector_id) AS players,
                   ${if (npc) LAST_SEEN else "NULL"} AS last_seen
            """.trimIndent(),
            query.params,
        ) { rs, _ ->
            SourceHeader(
                name = rs.getString("name"),
                faction = rs.getString("faction"),
                players = rs.getInt("players"),
                lastSeen = rs.getLong("last_seen").takeUnless { rs.wasNull() }?.let { Instant.ofEpochSecond(it).atOffset(ZoneOffset.UTC) },
            )
        }.single()
    }

    fun lootTotals(query: WorldSourceQuery): List<LootTotal> =
        jdbc.query(
            """
            WITH ${lootScopeCte(SOURCE_LOOT)}
            SELECT ls.source_kind, SUM(ls.opened) AS opened, SUM(ls.coin) AS coin,
                   COALESCE(SUM(IF(ls.source_kind = 'kill' AND ${gatheredSql("ls")}, ls.opened, 0)), 0) AS gather_kills,
                   MAX(ls_sc.build_scope) AS build_scope, MAX(ls_sc.build) AS build
            FROM $SCOPED_LOOT
            WHERE ls.game_version_id = :gameVersionId AND ls.source_kind IN (:lootKinds) AND ls.source_id = :id AND ${countedSourceSql("ls")}
              AND $IN_SCOPE
            GROUP BY ls.source_kind
            """.trimIndent(),
            query.params,
        ) { rs, _ ->
            LootTotal(
                rs.getString("source_kind"), rs.getInt("opened"), rs.getLong("coin").takeUnless { rs.wasNull() }, rs.getInt("gather_kills"),
                rs.dataBuild(),
            )
        }

    /** Counted items per loot kind, summed over collectors and epochs under the patch rule. */
    fun lootItems(query: WorldSourceQuery): List<LootItemRow> =
        jdbc.query(
            """
            WITH ${lootScopeCte(SOURCE_LOOT)},
            g AS (
                SELECT li.source_kind, li.item_id, SUM(${countedSql("li", "held")}) AS held, SUM(${countedSql("li", "amount")}) AS amount
                FROM contrib_loot_item li ${countedLootJoins("li")} ${lootScopeJoins("li")}
                WHERE li.game_version_id = :gameVersionId AND li.source_kind IN (:lootKinds) AND li.source_id = :id AND ${countedLootSql("li")}
                  AND ${inLootScopeSql("li")}
                GROUP BY li.source_kind, li.item_id
            ),
            ${pricesCte("SELECT DISTINCT item_id FROM g", query.gameVersionId, query.house)}
            SELECT g.*, ${itemColumns(query.locale)}, prices.vendor_price, prices.unit_price, prices.sold_per_day, prices.gather_profession,
                   prices.disenchant_value
            FROM g JOIN prices ON prices.item_id = g.item_id
            ${itemJoin("g.item_id", query.gameVersionId)}
            ORDER BY g.held DESC, g.item_id
            """.trimIndent(),
            query.params,
        ) { rs, _ ->
            LootItemRow(
                sourceKind = rs.getString("source_kind"),
                itemId = rs.getInt("item_id"),
                held = rs.getInt("held"),
                amount = rs.getInt("amount"),
                name = rs.getString("item_name"),
                quality = rs.getString("item_quality"),
                mediaUrl = rs.getString("item_media_url"),
                itemClass = rs.getString("item_class_name"),
                itemSubclass = rs.getString("item_subclass_name"),
                price = rs.itemPrice(),
                profession = rs.gatherProfession(),
            )
        }

    /** Each item's newest price over all collectors, as for item sources. */
    fun sells(query: WorldSourceQuery): List<WorldSourceSellsInner> =
        jdbc.query(
            """
            WITH g AS (
                SELECT item_id, price, limited, ROW_NUMBER() OVER (PARTITION BY item_id ORDER BY seen_at DESC) AS newest
                FROM contrib_vendor_item WHERE game_version_id = :gameVersionId AND npc_id = :id
            ),
            ${pricesCte("SELECT DISTINCT item_id FROM g", query.gameVersionId)}
            SELECT g.*, ${itemColumns(query.locale)}, prices.unit_price
            FROM g JOIN prices ON prices.item_id = g.item_id
            ${itemJoin("g.item_id", query.gameVersionId)}
            WHERE g.newest = 1
            ORDER BY g.item_id
            """.trimIndent(),
            query.params,
        ) { rs, _ ->
            WorldSourceSellsInner(
                itemId = rs.getInt("item_id"),
                price = rs.getBigDecimal("price").setScale(0, RoundingMode.HALF_UP).toLong(),
                name = rs.getString("item_name"),
                quality = rs.getString("item_quality"),
                mediaUrl = rs.getString("item_media_url"),
                itemClass = rs.getString("item_class_name"),
                itemSubclass = rs.getString("item_subclass_name"),
                limited = rs.getInt("limited").takeUnless { rs.wasNull() },
                unitPrice = rs.getLong("unit_price").takeUnless { rs.wasNull() },
            )
        }

    /** Services with the highest skill and cost seen. */
    fun trains(query: WorldSourceQuery): List<WorldSourceTrainsInner> =
        jdbc.query(
            """
            SELECT skill_line_id, service, kind, MAX(skill_required) AS skill_required, MAX(cost) AS cost
            FROM contrib_trainer WHERE game_version_id = :gameVersionId AND npc_id = :id
            GROUP BY skill_line_id, service, kind
            ORDER BY skill_line_id, skill_required, service
            """.trimIndent(),
            query.params,
        ) { rs, _ ->
            WorldSourceTrainsInner(
                service = rs.getString("service"),
                kind = WorldSourceTrainsInner.Kind.forValue(rs.getString("kind")),
                skillLineId = rs.getInt("skill_line_id"),
                skillRequired = rs.getInt("skill_required").takeUnless { rs.wasNull() },
                cost = rs.getLong("cost").takeUnless { rs.wasNull() },
            )
        }

    fun places(query: WorldSourceQuery): List<AddonPlace> =
        jdbc.query(
            """
            SELECT map_id, x, y, MIN(seen) AS seen FROM contrib_place WHERE game_version_id = :gameVersionId AND kind = :kind AND ref_id = :id
            GROUP BY map_id, x, y ORDER BY MIN(seen), map_id, x, y LIMIT $MAX_SOURCE_PLACES
            """.trimIndent(),
            query.params,
        ) { rs, _ -> AddonPlace(rs.getInt("map_id"), rs.getDouble("x"), rs.getDouble("y"), rs.getBoolean("seen")) }
}

/** CTE `p`: the map's first [MAX_ZONE_PLACES] places (loot places first, `seen` when only sighted), with the accounts that saw each. */
private const val CAPPED_PLACES = """p AS (
    SELECT cp.kind, cp.ref_id, cp.x, cp.y, MIN(cp.seen) AS seen, COUNT(DISTINCT ac.owner_subject) AS players
    FROM contrib_place cp JOIN addon_collector ac ON ac.id = cp.collector_id
    WHERE cp.game_version_id = :gameVersionId AND cp.map_id = :mapId
    GROUP BY cp.kind, cp.ref_id, cp.x, cp.y ORDER BY MIN(cp.seen), cp.kind, cp.ref_id, cp.x, cp.y LIMIT $MAX_ZONE_PLACES
)"""

/** Loot kinds of each place kind, as rows `(kind, source_kind)`. */
internal val LOOT_KINDS =
    WorldSourceKind.entries
        .flatMap { kind -> kind.lootKinds.map { "SELECT '${kind.place}' AS kind, '$it' AS source_kind" } }
        .joinToString(" UNION ALL ")

/** Distinct items each NPC and object of `p` dropped, one full-key lookup per loot kind. */
private val ITEMS_DROPPED =
    """
    (SELECT r.kind, r.ref_id, COUNT(DISTINCT li.item_id) AS items_dropped
     FROM (SELECT DISTINCT kind, ref_id FROM p) r
     JOIN ($LOOT_KINDS) k ON k.kind = r.kind
     JOIN contrib_loot_item li ON li.game_version_id = :gameVersionId AND li.source_kind = k.source_kind AND li.source_id = r.ref_id
     ${countedLootJoins("li")} ${lootScopeJoins("li")}
     WHERE ${countedLootSql("li")} AND ${inLootScopeSql("li")}
     GROUP BY r.kind, r.ref_id)
    """.trimIndent()

/** The loot sources of the places `p`, for [lootScopeCte]. */
private val PLACE_SOURCES =
    "SELECT k.source_kind, r.ref_id AS source_id FROM (SELECT DISTINCT kind, ref_id FROM p) r JOIN ($LOOT_KINDS) k ON k.kind = r.kind"

/** The loot sources of a source page, for [lootScopeCte]. */
private const val SOURCE_LOOT =
    "SELECT source_kind, source_id FROM contrib_loot_source WHERE game_version_id = :gameVersionId AND source_kind IN (:lootKinds) AND source_id = :id"

/** Loot source rows `ls` and whether they count under their source's patch rule (with [lootScopeCte]). */
internal val SCOPED_LOOT = "contrib_loot_source ls ${lootScopeJoins("ls")}"
internal val IN_SCOPE = inLootScopeSql("ls")

/** Loot source rows `ls` of the main loot of the NPC or object `r`: kills, or opening the object. */
internal const val MAIN_LOOT =
    "ls.game_version_id = :gameVersionId AND ls.source_kind = IF(r.kind = 'npc', 'kill', 'object') AND ls.source_id = r.ref_id"

/** Pickpocket source rows `ls` of the NPC `r`. */
internal const val PICKPOCKET =
    "ls.game_version_id = :gameVersionId AND ls.source_kind = 'pickpocket' AND ls.source_id = r.ref_id AND r.kind = 'npc'"

private const val NEWEST_FACTION =
    "(SELECT n.faction FROM contrib_npc n WHERE n.game_version_id = :gameVersionId AND n.npc_id = :id AND n.faction IS NOT NULL ORDER BY n.import_id DESC LIMIT 1)"

private const val LAST_SEEN =
    """(SELECT MAX(s.seen_at) FROM (
        SELECT seen_at FROM contrib_vendor_item WHERE game_version_id = :gameVersionId AND npc_id = :id
        UNION ALL
        SELECT seen_at FROM contrib_trainer WHERE game_version_id = :gameVersionId AND npc_id = :id
    ) s)"""

data class WorldSourceQuery(
    val kind: WorldSourceKind,
    val id: Int,
    val gameVersionId: Int,
    /** A `locale` table column such as `en_gb`. */
    val locale: String,
    val house: PriceHouse?,
) {
    val params: Map<String, Any?>
        get() = mapOf("id" to id, "gameVersionId" to gameVersionId, "kind" to kind.place, "lootKinds" to kind.lootKinds) + house.params()
}

data class LootItemRow(
    val sourceKind: String,
    val itemId: Int,
    val held: Int,
    val amount: Int,
    val name: String?,
    val quality: String?,
    val mediaUrl: String?,
    val itemClass: String?,
    val itemSubclass: String?,
    val price: ItemPrice,
    val profession: WorldProfession?,
)
