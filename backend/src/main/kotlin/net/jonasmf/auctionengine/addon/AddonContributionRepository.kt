package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.generated.model.AddonContributionSection
import net.jonasmf.auctionengine.generated.model.AddonContributor
import net.jonasmf.auctionengine.generated.model.AddonPlace
import net.jonasmf.auctionengine.generated.model.NpcFacts
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

internal val CONTRIB_TABLES =
    listOf(
        "contrib_npc", "contrib_object", "contrib_place", "contrib_vendor_item", "contrib_trainer",
        "contrib_recipe_item", "contrib_loot_source", "contrib_loot_item", "contrib_salvage",
        "contrib_salvage_item", "contrib_sale", "contrib_auction_price", "contrib_recipe", "contrib_epoch_build",
        "contrib_dungeon_run", "contrib_dungeon_npc", "contrib_instance", "contrib_item_deposit",
    )

private const val HASH_PREFIX = 12

/** A sighting more than a day ahead of the server clock is bogus and would win every newest-wins upsert. */
internal fun notInFuture(seenAt: Long) = seenAt <= Instant.now().plus(Duration.ofDays(1)).epochSecond
private val ROW_COUNT = CONTRIB_TABLES.joinToString(" + ") { "(SELECT COUNT(*) FROM $it WHERE collector_id = c.id)" }
private const val COMPLETE_CONTRIBUTING = "contribute AND status IN ('complete', 'replaced')"

/** The newest sighting wins. */
private fun newest(vararg columns: String) =
    columns.joinToString(", ") { "$it = IF(VALUES(seen_at) >= seen_at, VALUES($it), $it)" } +
        ", seen_at = GREATEST(seen_at, VALUES(seen_at))"

/** Counts only grow within an epoch, so an older backup never lowers them. */
private fun larger(vararg columns: String) =
    columns.joinToString(", ") { "$it = COALESCE(GREATEST($it, VALUES($it)), $it, VALUES($it))" }

private fun known(vararg columns: String) = columns.joinToString(", ") { "$it = COALESCE(VALUES($it), $it)" }

/** NPC facts: levels and seen counts only widen, the other facts take the newest upload's value when it has one. */
private val NPC_FACTS =
    listOf(
        known("name", "faction", "title", "classification", "creature_type_id", "creature_type", "family", "race", "skin"),
        known("reaction_alliance", "reaction_horde"),
        "level_min = COALESCE(LEAST(level_min, VALUES(level_min)), level_min, VALUES(level_min))",
        larger("level_max", "seen_at_once", "seen_in_window"),
    ).joinToString(", ")

private fun NpcFacts?.row() =
    listOf(
        this?.title, this?.classification?.value, this?.creatureTypeId, this?.creatureType, this?.family, this?.race,
        this?.skin?.value, this?.reactionAlliance?.value, this?.reactionHorde?.value, this?.levelMin, this?.levelMax,
        this?.seenAtOnce, this?.seenInWindow,
    )

/**
 * Writes the shared, anonymous part of an upload, keyed by collector and game version. Existing rows keep their
 * import_id while uploading; completing an import takes over the owner's rows (see [moveRows]).
 */
@Repository
class AddonContributionRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    fun collectorId(importId: Long): Long? =
        jdbcTemplate.queryForObject(
            "SELECT collector_id FROM addon_import WHERE id = ?",
            Long::class.javaObjectType,
            importId,
        )

    /** Connected realm of each known Blizzard realm id of the game version. */
    fun connectedRealms(
        realmIds: Collection<Int>,
        gameVersionId: Int,
    ): Map<Int, Int> =
        if (realmIds.isEmpty()) {
            emptyMap()
        } else {
            jdbcTemplate
                .query(
                    """
                    SELECT r.id, crr.connected_realm_id FROM realm r JOIN connected_realm_realms crr ON crr.realms_id = r.id
                    WHERE r.game_version_id = ? AND r.id IN (${realmIds.joinToString(",") { "?" }})
                    """.trimIndent(),
                    { rs, _ -> rs.getInt(1) to rs.getInt(2) },
                    gameVersionId,
                    *realmIds.toTypedArray(),
                ).toMap()
        }

    /**
     * Upserts the section and returns the number of rows received per part. [scanRows] are the section's scans
     * resolved to `house_id, item_id, price, quantity, seen_at`.
     */
    fun store(
        importId: Long,
        collectorId: Long,
        gameVersionId: Int,
        section: AddonContributionSection,
        scanRows: List<List<Any?>>,
    ): Map<String, Int> {
        val owner = listOf(collectorId, gameVersionId, importId)

        fun upsert(
            table: String,
            columns: String,
            rows: List<List<Any?>>,
            onDuplicate: String? = null,
        ) = jdbcTemplate.insertRows(
            "$table (collector_id, game_version_id, import_id, $columns)",
            rows.map { owner + it },
            onDuplicate,
        )

        fun places(
            kind: String,
            refId: Int,
            places: List<AddonPlace>?,
            seen: Boolean = false,
        ) = places.orEmpty().map { listOf(kind, refId, it.mapId, it.x, it.y, seen) }
        with(section) {
            upsert(
                "contrib_npc",
                "npc_id, name, faction, title, classification, creature_type_id, creature_type, family, race, skin, " +
                    "reaction_alliance, reaction_horde, level_min, level_max, seen_at_once, seen_in_window",
                npcs.map { listOf(it.npcId, it.name, it.faction) + it.facts.row() },
                NPC_FACTS,
            )
            upsert("contrib_object", "object_id, name", objects.map { listOf(it.objectId, it.name) }, known("name"))
            upsert(
                "contrib_place",
                "kind, ref_id, map_id, x, y, seen",
                npcs.flatMap { places("npc", it.npcId, it.places) + places("npc", it.npcId, it.seenPlaces, seen = true) } +
                    objects.flatMap { places("object", it.objectId, it.places) },
            )
            upsert(
                "contrib_vendor_item",
                "npc_id, item_id, price, limited, seen_at",
                vendorItems.filter { notInFuture(it.seenAt) }.map { listOf(it.npcId, it.itemId, it.price, it.limited, it.seenAt) },
                newest("price", "limited"),
            )
            upsert(
                "contrib_trainer",
                "npc_id, skill_line_id, service, kind, skill_required, cost, seen_at",
                trainers.filter { notInFuture(it.seenAt) }.map {
                    listOf(it.npcId, it.skillLineId, it.service, it.kind.value, it.skillRequired, it.cost, it.seenAt)
                },
                newest("skill_required", "cost"),
            )
            upsert("contrib_recipe_item", "recipe_name, item_id", recipeItems.map { listOf(it.recipeName, it.itemId) })
            upsert(
                "contrib_loot_source",
                "epoch, source_kind, source_id, opened, coin",
                loot.map { listOf(it.epoch, it.sourceKind.value, it.sourceId, it.opened, it.coin) },
                larger("opened", "coin"),
            )
            upsert(
                "contrib_loot_item",
                "epoch, source_kind, source_id, item_id, held, amount",
                loot.flatMap { source ->
                    source.items.map {
                        listOf(source.epoch, source.sourceKind.value, source.sourceId, it.itemId, it.held, it.amount)
                    }
                },
                larger("held", "amount"),
            )
            upsert(
                "contrib_salvage",
                "epoch, yield_key, casts, inputs, single",
                yields.map { listOf(it.epoch, it.key, it.casts, it.inputs, it.single) },
                larger("casts", "inputs", "single"),
            )
            upsert(
                "contrib_salvage_item",
                "epoch, yield_key, item_id, amount, hits",
                yields.flatMap { yield ->
                    yield.items.map { listOf(yield.epoch, yield.key, it.itemId, it.amount, it.hits) }
                },
                larger("amount", "hits"),
            )
            upsert("contrib_dungeon_run", "epoch, instance_id, runs", dungeons.orEmpty().map { listOf(it.epoch, it.instanceId, it.runs) }, larger("runs"))
            upsert(
                "contrib_dungeon_npc",
                "epoch, instance_id, npc_id, seen, looted",
                dungeons.orEmpty().flatMap { run -> run.npcs.map { listOf(run.epoch, run.instanceId, it.npcId, it.seen, it.looted) } },
                larger("seen", "looted"),
            )
            upsert("contrib_instance", "instance_id, name", instances.orEmpty().map { listOf(it.instanceId, it.name) }, known("name"))
            upsert(
                "contrib_epoch_build",
                "epoch, build, version",
                epochBuilds.orEmpty().filter { it.build <= (LIVE_BUILDS[gameVersionId] ?: it.build) }.map { listOf(it.epoch, it.build, it.version) },
                "build = VALUES(build), version = VALUES(version)",
            )
            upsert(
                "contrib_sale",
                "ts_ms, item_id, kind, quantity, unit_copper, seq",
                sales.withSeq { listOf(it.ts, it.itemId, it.kind, it.quantity, it.unitCopper) }.map { (sale, seq) ->
                    listOf(sale.ts, sale.itemId, sale.kind.value, sale.quantity, sale.unitCopper, seq)
                },
            )
            upsert("contrib_auction_price", "house_id, item_id, price, quantity, seen_at", scanRows, newest("price", "quantity"))
            upsert("contrib_item_deposit", "item_id, deposit", itemDeposits.orEmpty().map { listOf(it.itemId, it.deposit) }, "deposit = VALUES(deposit)")
            val seenAt = Instant.now().epochSecond
            upsert(
                "contrib_recipe",
                "recipe_id, name, payload_hash, payload, seen_at",
                recipes.orEmpty().mapNotNull { it.contributedRow(seenAt) },
                newest("name", "payload_hash", "payload"),
            )
            val counts =
                mapOf(
                    "npcs" to npcs.size,
                    "objects" to objects.size,
                    "vendorItems" to vendorItems.size,
                    "trainers" to trainers.size,
                    "recipeItems" to recipeItems.size,
                    "loot" to loot.size,
                    "yields" to yields.size,
                    "epochBuilds" to epochBuilds.orEmpty().size,
                    "dungeons" to dungeons.orEmpty().size,
                    "sales" to sales.size,
                    "scans" to scanRows.size,
                    "itemDeposits" to itemDeposits.orEmpty().size,
                    "recipes" to recipes.orEmpty().size,
                )
            jdbcTemplate.mergeImportCounts(importId, counts)
            return counts
        }
    }

    /** Moves the rows of the owner's other complete contributing imports of the game version to [toId]. */
    fun moveRows(
        subject: String,
        gameVersionId: Int,
        toId: Long,
    ) = CONTRIB_TABLES.forEach {
        jdbcTemplate.update(
            """
            UPDATE $it SET import_id = ? WHERE import_id <> ? AND import_id IN (
                SELECT id FROM addon_import WHERE owner_subject = ? AND game_version_id = ? AND $COMPLETE_CONTRIBUTING)
            """.trimIndent(),
            toId,
            toId,
            subject,
            gameVersionId,
        )
    }

    /** Deletes every row contributed by the collectors of [subject]. */
    fun deleteRows(subject: String) =
        CONTRIB_TABLES.forEach {
            jdbcTemplate.update(
                "DELETE FROM $it WHERE collector_id IN (SELECT id FROM addon_collector WHERE owner_subject = ?)",
                subject,
            )
        }

    /**
     * Unlinks [subject]'s collectors from the account: [owner] replaces the account (one value for all of them, so
     * player counts stay right) and a random hash the addon's collectorID, so the next upload starts a new collector.
     * Blocked collectors stay as they are, so a block still holds.
     */
    fun unlinkCollectors(
        subject: String,
        owner: String,
    ) = jdbcTemplate.update("UPDATE addon_collector SET owner_subject = ?, hash = SHA2(UUID(), 256) WHERE owner_subject = ? AND NOT blocked", owner, subject)

    fun collectorOwner(collectorId: Long): String? =
        jdbcTemplate
            .query("SELECT owner_subject FROM addon_collector WHERE id = ?", { rs, _ -> rs.getString(1) }, collectorId)
            .firstOrNull()

    fun blockOwner(subject: String) {
        jdbcTemplate.update("UPDATE addon_collector SET blocked = TRUE WHERE owner_subject = ?", subject)
    }

    fun contributors(): List<AddonContributor> =
        jdbcTemplate.query(
            """
            SELECT c.*, ($ROW_COUNT) AS row_count,
                (SELECT MAX(i.created_at) FROM addon_import i WHERE i.collector_id = c.id) AS last_upload
            FROM addon_collector c ORDER BY c.created_at DESC, c.id DESC
            """.trimIndent(),
        ) { rs, _ ->
            AddonContributor(
                id = rs.getLong("id"),
                hash = rs.getString("hash").take(HASH_PREFIX),
                owner = rs.getString("owner_subject"),
                blocked = rs.getBoolean("blocked"),
                rows = rs.getLong("row_count"),
                createdAt = rs.getTimestamp("created_at").toInstant().atOffset(ZoneOffset.UTC),
                lastUpload = rs.getTimestamp("last_upload")?.toInstant()?.atOffset(ZoneOffset.UTC),
            )
        }
}
