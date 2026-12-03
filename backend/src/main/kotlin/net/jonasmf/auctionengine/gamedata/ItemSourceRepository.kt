package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.generated.model.ItemSourcesDroppedByInner
import net.jonasmf.auctionengine.generated.model.ItemSourcesPlacesInner
import net.jonasmf.auctionengine.generated.model.ItemSourcesSalvageInner
import net.jonasmf.auctionengine.generated.model.ItemSourcesSoldByInner
import net.jonasmf.auctionengine.generated.model.ItemSourcesTaughtByInner
import net.jonasmf.auctionengine.repository.itemColumns
import net.jonasmf.auctionengine.repository.itemJoin
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.math.RoundingMode
import java.sql.ResultSet
import java.time.Instant
import java.time.ZoneOffset

private const val MAX_PLACES = 500

/** The contributed name of NPC or object `$id`: the newest import's non-null one. */
internal fun nameOf(
    table: String,
    idColumn: String,
    id: String,
) = "(SELECT n.name FROM $table n WHERE n.game_version_id = :gameVersionId AND n.$idColumn = $id AND n.name IS NOT NULL ORDER BY n.import_id DESC LIMIT 1)"

private val NPC_NAME = nameOf("contrib_npc", "npc_id", "g.npc_id")

/** Trainer rows teaching a service named like the item, in English or the request's locale. */
private const val TRAINER_MATCH = "FROM contrib_trainer t WHERE t.game_version_id = :gameVersionId AND t.service IN (:names)"

/** The item's counted loot rows (gathering only gathering materials, see [countedLootSql]). */
private val ITEM_LOOT =
    "FROM contrib_loot_item li ${countedLootJoins("li")} WHERE li.game_version_id = :gameVersionId AND li.item_id = :itemId AND ${countedLootSql("li")}"

/** Loot sources that dropped the item, and salvage keys that yielded it. */
private val ITEM_SOURCES = "SELECT DISTINCT li.source_kind, li.source_id $ITEM_LOOT"
private const val ITEM_YIELDS = "SELECT DISTINCT yield_key FROM contrib_salvage_item WHERE game_version_id = :gameVersionId AND item_id = :itemId"

/**
 * Contributed item sources, aggregated on read over all collectors of one game version. Counts sum the collectors'
 * epochs; `players` counts the collectors behind a row (for loot and salvage: those who opened the source or cast).
 */
@Repository
class ItemSourceRepository(
    jdbcTemplate: JdbcTemplate,
) {
    private val jdbc = NamedParameterJdbcTemplate(jdbcTemplate)

    fun itemNames(
        itemId: Int,
        gameVersionId: Int,
        locale: String,
    ): List<String> =
        jdbc
            .query(
                "SELECT vn.en_us, vn.$locale FROM v_item vi JOIN locale vn ON vn.id = vi.name_id WHERE vi.id = :itemId AND vi.game_version_id = :gameVersionId",
                mapOf("itemId" to itemId, "gameVersionId" to gameVersionId),
            ) { rs, _ -> listOfNotNull(rs.getString(1), rs.getString(2)) }
            .flatten()
            .distinct()

    /** The item's name in the query's locale, quality and icon; nulls for an item the catalogue does not know. */
    fun item(query: ItemSourceQuery): List<String?> =
        jdbc
            .query(
                "SELECT ${itemColumns(query.locale)} FROM (SELECT :itemId AS item_id) i ${itemJoin("i.item_id", query.gameVersionId)}",
                mapOf("itemId" to query.itemId),
            ) { rs, _ -> List(3) { rs.getString(it + 1) } }
            .single()

    fun soldBy(query: ItemSourceQuery): List<ItemSourcesSoldByInner> =
        jdbc.query(
            """
            SELECT g.*, $NPC_NAME AS npc_name FROM (
                SELECT npc_id, price, limited, seen_at,
                       ROW_NUMBER() OVER (PARTITION BY npc_id ORDER BY seen_at DESC) AS newest,
                       COUNT(*) OVER (PARTITION BY npc_id) AS players
                FROM contrib_vendor_item WHERE game_version_id = :gameVersionId AND item_id = :itemId
            ) g
            WHERE g.newest = 1 ORDER BY g.players DESC, g.npc_id
            """.trimIndent(),
            query.params,
        ) { rs, _ ->
            ItemSourcesSoldByInner(
                npcId = rs.getInt("npc_id"),
                price = rs.getBigDecimal("price").setScale(0, RoundingMode.HALF_UP).toLong(),
                players = rs.getInt("players"),
                npcName = rs.getString("npc_name"),
                limited = rs.getInt("limited").takeUnless { rs.wasNull() },
                seenAt = Instant.ofEpochSecond(rs.getLong("seen_at")).atOffset(ZoneOffset.UTC),
            )
        }

    fun droppedBy(query: ItemSourceQuery): List<ItemSourcesDroppedByInner> =
        jdbc.query(
            """
            SELECT g.*, s.opened, s.players,
                   CASE WHEN g.source_kind IN ('kill', 'pickpocket', 'gather') THEN ${nameOf("contrib_npc", "npc_id", "g.source_id")}
                        WHEN g.source_kind = 'object' THEN ${nameOf("contrib_object", "object_id", "g.source_id")}
                   END AS source_name
            FROM (
                SELECT li.source_kind, li.source_id, SUM(${countedSql("li", "held")}) AS held, SUM(${countedSql("li", "amount")}) AS amount
                $ITEM_LOOT
                GROUP BY li.source_kind, li.source_id
            ) g
            JOIN (
                SELECT ls.source_kind, ls.source_id, SUM(ls.opened) AS opened, COUNT(DISTINCT ls.collector_id) AS players
                FROM contrib_loot_source ls JOIN ($ITEM_SOURCES) i ON i.source_kind = ls.source_kind AND i.source_id = ls.source_id
                WHERE ls.game_version_id = :gameVersionId AND ${countedSourceSql("ls")}
                GROUP BY ls.source_kind, ls.source_id
            ) s ON s.source_kind = g.source_kind AND s.source_id = g.source_id
            ORDER BY g.held DESC, g.source_id
            """.trimIndent(),
            query.params,
        ) { rs, _ ->
            ItemSourcesDroppedByInner(
                sourceKind = ItemSourcesDroppedByInner.SourceKind.forValue(rs.getString("source_kind")),
                sourceId = rs.getInt("source_id"),
                opened = rs.getInt("opened"),
                held = rs.getInt("held"),
                amount = rs.getInt("amount"),
                players = rs.getInt("players"),
                sourceName = rs.getString("source_name"),
            )
        }

    /** Salvage that yielded the item; the input item of `p:` and `m:` keys is named in the request's locale. */
    fun salvage(query: ItemSourceQuery): List<ItemSourcesSalvageInner> =
        jdbc.query(
            """
            SELECT g.*, ${itemColumns(query.locale)} FROM (
                SELECT y.yield_key, y.amount, s.casts, s.players,
                       IF(y.yield_key LIKE 'd:%', NULL, CAST(SUBSTRING(y.yield_key, 3) AS UNSIGNED)) AS input_item_id
                FROM (
                    SELECT yield_key, SUM(amount) AS amount FROM contrib_salvage_item
                    WHERE game_version_id = :gameVersionId AND item_id = :itemId GROUP BY yield_key
                ) y
                JOIN (
                    SELECT cs.yield_key, SUM(cs.casts) AS casts, COUNT(DISTINCT cs.collector_id) AS players
                    FROM contrib_salvage cs JOIN ($ITEM_YIELDS) k ON k.yield_key = cs.yield_key
                    WHERE cs.game_version_id = :gameVersionId GROUP BY cs.yield_key
                ) s ON s.yield_key = y.yield_key
            ) g
            ${itemJoin("g.input_item_id", query.gameVersionId)}
            ORDER BY g.casts DESC, g.yield_key
            """.trimIndent(),
            query.params,
        ) { rs, _ ->
            val key = rs.getString("yield_key")
            ItemSourcesSalvageInner(
                action = SALVAGE_ACTIONS.getValue(key.first()),
                key = key,
                casts = rs.getInt("casts"),
                amount = rs.getInt("amount"),
                players = rs.getInt("players"),
                inputItemId = rs.getInt("input_item_id").takeUnless { rs.wasNull() },
                inputName = rs.getString("item_name"),
                inputQuality = rs.getString("item_quality"),
                inputMediaUrl = rs.getString("item_media_url"),
                inputItemClass = rs.getString("item_class_name"),
                inputItemSubclass = rs.getString("item_subclass_name"),
            )
        }

    /**
     * Trainers teaching a service named like the item (highest skill and cost seen), then the item as a recipe
     * item (`npcId` 0) when players saw it teach a recipe.
     */
    fun taughtBy(
        query: ItemSourceQuery,
        names: List<String>,
    ): List<ItemSourcesTaughtByInner> {
        val trainers =
            if (names.isEmpty()) {
                emptyList()
            } else {
                jdbc.query(
                    """
                    SELECT g.*, $NPC_NAME AS npc_name FROM (
                        SELECT t.npc_id, t.kind, MAX(t.skill_required) AS skill_required, MAX(t.cost) AS cost,
                               COUNT(DISTINCT t.collector_id) AS players
                        $TRAINER_MATCH
                        GROUP BY t.npc_id, t.kind
                    ) g
                    ORDER BY g.players DESC, g.npc_id
                    """.trimIndent(),
                    query.params + ("names" to names),
                ) { rs, _ ->
                    ItemSourcesTaughtByInner(
                        npcId = rs.getInt("npc_id"),
                        kind = ItemSourcesTaughtByInner.Kind.forValue(rs.getString("kind")),
                        players = rs.getInt("players"),
                        npcName = rs.getString("npc_name"),
                        skillRequired = rs.getInt("skill_required").takeUnless { rs.wasNull() },
                        cost = rs.getLong("cost").takeUnless { rs.wasNull() },
                    )
                }
            }
        val recipeItemPlayers =
            jdbc.queryForObject(
                "SELECT COUNT(DISTINCT collector_id) FROM contrib_recipe_item WHERE game_version_id = :gameVersionId AND item_id = :itemId",
                query.params,
                Int::class.java,
            ) ?: 0
        val recipeItem =
            ItemSourcesTaughtByInner(npcId = 0, kind = ItemSourcesTaughtByInner.Kind.RECIPE_ITEM, players = recipeItemPlayers)
        return if (recipeItemPlayers > 0) trainers + recipeItem else trainers
    }

    fun places(
        gameVersionId: Int,
        npcIds: Set<Int>,
        objectIds: Set<Int>,
    ): List<ItemSourcesPlacesInner> {
        if (npcIds.isEmpty() && objectIds.isEmpty()) return emptyList()
        return jdbc.query(
            """
            SELECT DISTINCT kind, ref_id, map_id, x, y FROM contrib_place
            WHERE game_version_id = :gameVersionId
              AND ((kind = 'npc' AND ref_id IN (:npcIds)) OR (kind = 'object' AND ref_id IN (:objectIds)))
            ORDER BY kind, ref_id, map_id, x, y LIMIT $MAX_PLACES
            """.trimIndent(),
            // IN () is invalid SQL; -1 is no id.
            mapOf("gameVersionId" to gameVersionId, "npcIds" to npcIds.ifEmpty { setOf(-1) }, "objectIds" to objectIds.ifEmpty { setOf(-1) }),
        ) { rs, _ -> rs.toPlace() }
    }

    /** Distinct collectors behind any section: vendors, loot sources and salvage keys of the item, trainers, recipe items. */
    fun contributors(
        query: ItemSourceQuery,
        names: List<String>,
    ): Int =
        jdbc.queryForObject(
            """
            SELECT COUNT(DISTINCT collector_id) FROM (
                SELECT collector_id FROM contrib_vendor_item WHERE game_version_id = :gameVersionId AND item_id = :itemId
                UNION ALL
                SELECT ls.collector_id FROM contrib_loot_source ls JOIN ($ITEM_SOURCES) i ON i.source_kind = ls.source_kind AND i.source_id = ls.source_id
                WHERE ls.game_version_id = :gameVersionId
                UNION ALL
                SELECT cs.collector_id FROM contrib_salvage cs JOIN ($ITEM_YIELDS) k ON k.yield_key = cs.yield_key
                WHERE cs.game_version_id = :gameVersionId
                UNION ALL
                SELECT t.collector_id $TRAINER_MATCH
                UNION ALL
                SELECT collector_id FROM contrib_recipe_item WHERE game_version_id = :gameVersionId AND item_id = :itemId
            ) c
            """.trimIndent(),
            // An empty name list matches no trainer.
            query.params + ("names" to names.ifEmpty { listOf("") }),
            Int::class.java,
        ) ?: 0
}

data class ItemSourceQuery(
    val itemId: Int,
    val gameVersionId: Int,
    /** A `locale` table column such as `en_gb`. */
    val locale: String,
) {
    val params: Map<String, Any> get() = mapOf("itemId" to itemId, "gameVersionId" to gameVersionId)
}

private val SALVAGE_ACTIONS =
    mapOf(
        'p' to ItemSourcesSalvageInner.Action.PROSPECT,
        'm' to ItemSourcesSalvageInner.Action.MILL,
        'd' to ItemSourcesSalvageInner.Action.DISENCHANT,
    )

private fun ResultSet.toPlace() =
    ItemSourcesPlacesInner(
        kind = ItemSourcesPlacesInner.Kind.forValue(getString("kind")),
        refId = getInt("ref_id"),
        mapId = getInt("map_id"),
        x = getDouble("x"),
        y = getDouble("y"),
    )
