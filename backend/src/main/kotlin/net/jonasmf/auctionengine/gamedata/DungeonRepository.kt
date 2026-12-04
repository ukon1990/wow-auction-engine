package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.addon.MIN_CURRENT_RUNS
import net.jonasmf.auctionengine.addon.buildScopeColumns
import net.jonasmf.auctionengine.addon.currentSum
import net.jonasmf.auctionengine.addon.currentVersionJoin
import net.jonasmf.auctionengine.addon.dataBuild
import net.jonasmf.auctionengine.addon.epochBuildJoin
import net.jonasmf.auctionengine.addon.inScopeSql
import net.jonasmf.auctionengine.addon.newestVersionSql
import net.jonasmf.auctionengine.auction.repository.escapeLike
import net.jonasmf.auctionengine.generated.model.DataBuild
import net.jonasmf.auctionengine.generated.model.WorldDungeonRef
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository

data class DungeonRunRow(
    val instanceId: Int,
    val name: String?,
    val runs: Int,
    val players: Int,
    val dataBuild: DataBuild?,
)

data class DungeonNpcRow(
    val instanceId: Int,
    val npcId: Int,
    val name: String?,
    val seen: Int,
    val looted: Int,
)

private val INSTANCE_NAME = nameOf("contrib_instance", "instance_id", "ds.instance_id")

/** [sum] as an INT column, clamped. */
private fun capped(sum: String) = "LEAST($sum, ${Int.MAX_VALUE})"

/** Dungeon `[row]` has runs counted by its collector in the epoch. */
private fun hasRuns(row: String) =
    "EXISTS (SELECT 1 FROM contrib_dungeon_run hr WHERE hr.collector_id = $row.collector_id AND hr.game_version_id = $row.game_version_id " +
        "AND hr.epoch = $row.epoch AND hr.instance_id = $row.instance_id AND hr.runs > 0)"

/** Dungeon `[row]` has runs counted by any collector. */
private fun anyRuns(row: String) =
    "EXISTS (SELECT 1 FROM contrib_dungeon_run hr WHERE hr.game_version_id = :gameVersionId AND hr.instance_id = $row.instance_id AND hr.runs > 0)"

/**
 * CTE `ds`: the patch rule ([buildScopeColumns]) per dungeon, its runs being the sample; seen and looted counts follow
 * the rule of the runs they were counted in.
 */
private val DUNGEON_SCOPE =
    """
    ds AS (
        SELECT dr.instance_id, ${buildScopeColumns(currentSum("dr.runs", "dr"), "SUM(dr.runs)", MIN_CURRENT_RUNS, newestVersionSql("dr"))}
        FROM contrib_dungeon_run dr ${epochBuildJoin("dr")} ${currentVersionJoin(":gameVersionId")}
        WHERE dr.game_version_id = :gameVersionId
        GROUP BY dr.instance_id
    )
    """.trimIndent()

/** CTE `r` of the dungeons' NPCs and `loot_scope`, the patch rule of their loot (as zone places). */
private val DUNGEON_SOURCES =
    """
    r AS (SELECT DISTINCT 'npc' AS kind, dn.npc_id AS ref_id FROM contrib_dungeon_npc dn WHERE dn.game_version_id = :gameVersionId),
    ${lootScopeCte("SELECT k.source_kind, r.ref_id AS source_id FROM r JOIN ($LOOT_KINDS) k ON k.kind = r.kind")}
    """.trimIndent()

/** Contributed dungeon runs, aggregated on read over all collectors of one game version. */
@Repository
class DungeonRepository(
    jdbcTemplate: JdbcTemplate,
) {
    private val jdbc = NamedParameterJdbcTemplate(jdbcTemplate)

    private fun params(gameVersionId: Int) = mapOf("gameVersionId" to gameVersionId)

    /** Dungeons with counted runs, under their patch rule. */
    fun runs(gameVersionId: Int): List<DungeonRunRow> =
        jdbc.query(
            """
            WITH $DUNGEON_SCOPE
            SELECT ds.instance_id, ds.build_scope, ds.build, $INSTANCE_NAME AS name, ${capped("SUM(dr.runs)")} AS runs,
                   COUNT(DISTINCT ac.owner_subject) AS players
            FROM ds JOIN contrib_dungeon_run dr ON dr.game_version_id = :gameVersionId AND dr.instance_id = ds.instance_id
            ${epochBuildJoin("dr")}
            JOIN addon_collector ac ON ac.id = dr.collector_id AND dr.runs > 0
            WHERE ${inScopeSql("ds", "dr")}
            GROUP BY ds.instance_id, ds.build_scope, ds.build
            HAVING SUM(dr.runs) > 0
            """.trimIndent(),
            params(gameVersionId),
        ) { rs, _ -> DungeonRunRow(rs.getInt("instance_id"), rs.getString("name"), rs.getInt("runs"), rs.getInt("players"), rs.dataBuild()) }

    /** Mobs met and looted per dungeon and NPC in the counted runs. */
    fun npcs(gameVersionId: Int): List<DungeonNpcRow> =
        jdbc.query(
            """
            WITH $DUNGEON_SCOPE
            SELECT dn.instance_id, dn.npc_id, ${WorldSourceKind.NPC.nameSql("dn.npc_id")} AS name, ${capped("SUM(dn.seen)")} AS seen, ${capped("SUM(dn.looted)")} AS looted
            FROM ds JOIN contrib_dungeon_npc dn ON dn.game_version_id = :gameVersionId AND dn.instance_id = ds.instance_id
            ${epochBuildJoin("dn")}
            WHERE ${inScopeSql("ds", "dn")} AND ${hasRuns("dn")}
            GROUP BY dn.instance_id, dn.npc_id
            """.trimIndent(),
            params(gameVersionId),
        ) { rs, _ -> DungeonNpcRow(rs.getInt("instance_id"), rs.getInt("npc_id"), rs.getString("name"), rs.getInt("seen"), rs.getInt("looted")) }

    /** Kills, gathering kills and pickpockets of the dungeons' NPCs, counted and under the patch rule like zone places. */
    fun tallies(gameVersionId: Int): Map<Int, MobTally> =
        jdbc
            .query(
                """
                WITH $DUNGEON_SOURCES
                SELECT r.ref_id,
                       (SELECT COALESCE(SUM(ls.opened), 0) FROM $SCOPED_LOOT WHERE $IN_SCOPE AND $MAIN_LOOT) AS kills,
                       (SELECT SUM(ls.coin) FROM $SCOPED_LOOT WHERE $IN_SCOPE AND $MAIN_LOOT) AS coin,
                       (SELECT COALESCE(SUM(ls.opened), 0) FROM $SCOPED_LOOT WHERE $IN_SCOPE AND $MAIN_LOOT AND ${gatheredSql("ls")}) AS gather_kills,
                       (SELECT COALESCE(SUM(ls.opened), 0) FROM $SCOPED_LOOT WHERE $IN_SCOPE AND $PICKPOCKET) AS pickpockets,
                       (SELECT SUM(ls.coin) FROM $SCOPED_LOOT WHERE $IN_SCOPE AND $PICKPOCKET) AS pickpocket_coin
                FROM r
                """.trimIndent(),
                params(gameVersionId),
            ) { rs, _ ->
                rs.getInt("ref_id") to
                    MobTally(
                        kills = rs.getInt("kills"),
                        coin = rs.getLong("coin").takeUnless { rs.wasNull() },
                        gatherKills = rs.getInt("gather_kills"),
                        pickpockets = rs.getInt("pickpockets"),
                        pickpocketCoin = rs.getLong("pickpocket_coin").takeUnless { rs.wasNull() },
                    )
            }.toMap()

    /** The counted loot items of the dungeons' NPCs per loot kind, priced on [house] (as `WorldRepository.zoneLoot`). */
    fun loot(
        gameVersionId: Int,
        house: PriceHouse?,
    ): List<ZoneLootRow> =
        jdbc.query(
            """
            WITH $DUNGEON_SOURCES,
            li AS (
                SELECT r.ref_id, li.source_kind, li.item_id, SUM(${countedSql("li", "held")}) AS held, SUM(${countedSql("li", "amount")}) AS amount
                FROM r JOIN contrib_loot_item li ON li.game_version_id = :gameVersionId AND li.source_kind IN ('kill', 'pickpocket', 'gather')
                    AND li.source_id = r.ref_id
                ${countedLootJoins("li")} ${lootScopeJoins("li")}
                WHERE ${countedLootSql("li")} AND ${inLootScopeSql("li")}
                GROUP BY r.ref_id, li.source_kind, li.item_id
            ),
            ${pricesCte("SELECT DISTINCT item_id FROM li", gameVersionId, house)}
            SELECT li.ref_id, li.source_kind, li.held, li.amount, prices.* FROM li JOIN prices ON prices.item_id = li.item_id
            """.trimIndent(),
            params(gameVersionId) + house.params(),
        ) { rs, _ ->
            ZoneLootRow(
                kind = WorldSourceKind.NPC,
                refId = rs.getInt("ref_id"),
                sourceKind = rs.getString("source_kind"),
                itemId = rs.getInt("item_id"),
                item = LootedItem(rs.getInt("amount"), rs.itemPrice(), rs.gatherProfession()),
                held = rs.getInt("held"),
            )
        }

    /** The dungeons the NPC was met or looted in. */
    fun npcDungeons(
        gameVersionId: Int,
        npcId: Int,
    ): List<WorldDungeonRef> =
        jdbc.query(
            """
            SELECT ds.instance_id, $INSTANCE_NAME AS name
            FROM (SELECT DISTINCT instance_id FROM contrib_dungeon_npc WHERE game_version_id = :gameVersionId AND npc_id = :npcId) ds
            WHERE ${anyRuns("ds")}
            ORDER BY ds.instance_id
            """.trimIndent(),
            mapOf("gameVersionId" to gameVersionId, "npcId" to npcId),
        ) { rs, _ -> WorldDungeonRef(rs.getInt("instance_id"), rs.getString("name")) }

    /** Up to [SEARCH_LIMIT] dungeons any collector named like [term], by their newest name. */
    fun search(
        gameVersionId: Int,
        term: String,
    ): List<WorldDungeonRef> =
        jdbc.query(
            """
            SELECT ds.instance_id, $INSTANCE_NAME AS name
            FROM (SELECT DISTINCT instance_id FROM contrib_instance WHERE game_version_id = :gameVersionId AND name LIKE :like ESCAPE '!') ds
            WHERE ${anyRuns("ds")}
            ORDER BY name, ds.instance_id LIMIT $SEARCH_LIMIT
            """.trimIndent(),
            mapOf("gameVersionId" to gameVersionId, "like" to "%${term.escapeLike()}%"),
        ) { rs, _ -> WorldDungeonRef(rs.getInt("instance_id"), rs.getString("name")) }
}
