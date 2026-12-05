package net.jonasmf.auctionengine.item.repository

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.domain.item.Item
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

private const val ITEM_JDBC_CHUNK_SIZE = 200

/** Addon contribution tables whose item ids must have an `item` row (World drops, vendors, salvage, crafting). */
private val CONTRIBUTED_ITEM_TABLES =
    listOf(
        "contrib_loot_item",
        "contrib_vendor_item",
        "contrib_salvage_item",
        "contrib_recipe_item",
        "contrib_item_deposit",
        "contrib_auction_price",
    )

private val CONTRIBUTED_ITEM_IDS_SQL =
    CONTRIBUTED_ITEM_TABLES.joinToString("\n                UNION\n                ") { table ->
        "SELECT item_id FROM $table WHERE game_version_id = ? AND item_id > 0"
    }

data class ItemPersistenceSummary(
    val localesUpserted: Int,
    val itemQualitiesUpserted: Int,
    val inventoryTypesUpserted: Int,
    val itemBindingsUpserted: Int,
    val itemClassesUpserted: Int,
    val itemSubclassesUpserted: Int,
    val itemAppearanceReferencesUpserted: Int,
    val itemsUpserted: Int,
    val itemAppearanceLinksUpserted: Int,
)

data class ItemSourceDiscovery(
    val auctionSourceCount: Int,
    val recipeCraftedSourceCount: Int,
    val recipeReagentSourceCount: Int,
    val contributedSourceCount: Int = 0,
    val candidateItemCount: Int,
    val existingItemCount: Int,
    val missingItemIds: List<Int>,
)

data class ExpansionRangeItemDiscovery(
    val candidateItemCount: Int,
    val existingItemCount: Int,
    val missingItemIds: List<Int>,
)

data class ItemFetchFailureState(
    val itemId: Int,
    val failureCount: Int,
    val lastErrorStatus: String?,
    val lastErrorMessage: String?,
    val lastFailedAt: OffsetDateTime,
    val nextRetryAt: OffsetDateTime?,
    val manualDisabled: Boolean,
)

data class ItemRetryEligibility(
    val retryableIds: List<Int>,
    val cooldownSkippedIds: List<Int>,
    val manualDisabledIds: List<Int>,
)

@Repository
class ItemJdbcRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    private val itemPersistenceWriter = ItemJdbcPersistenceWriter(jdbcTemplate)
    private val failureStateMapper =
        RowMapper { resultSet, _ ->
            ItemFetchFailureState(
                itemId = resultSet.getInt("item_id"),
                failureCount = resultSet.getInt("failure_count"),
                lastErrorStatus = resultSet.getString("last_error_status"),
                lastErrorMessage = resultSet.getString("last_error_message"),
                lastFailedAt = resultSet.getObject("last_failed_at", OffsetDateTime::class.java),
                nextRetryAt = resultSet.getObject("next_retry_at", OffsetDateTime::class.java),
                manualDisabled = resultSet.getBoolean("manual_disabled"),
            )
        }

    fun findItemFetchFailureStates(
        itemIds: Collection<Int>,
        gameVersion: GameVersion,
    ): Map<Int, ItemFetchFailureState> {
        if (itemIds.isEmpty()) return emptyMap()
        val states = linkedMapOf<Int, ItemFetchFailureState>()
        itemIds
            .distinct()
            .chunked(ITEM_JDBC_CHUNK_SIZE)
            .forEach { chunk ->
                jdbcTemplate.query(
                    """
                    SELECT
                        item_id,
                        failure_count,
                        last_error_status,
                        last_error_message,
                        last_failed_at,
                        next_retry_at,
                        manual_disabled
                    FROM item_fetch_failure
                    WHERE game_version_id = ? AND item_id IN (${placeholders(chunk.size)})
                    """.trimIndent(),
                    failureStateMapper,
                    gameVersion.id,
                    *chunk.toTypedArray(),
                ).forEach { state -> states[state.itemId] = state }
            }
        return states
    }

    fun classifyItemRetryEligibility(
        itemIds: Collection<Int>,
        now: OffsetDateTime,
        gameVersion: GameVersion,
    ): ItemRetryEligibility {
        if (itemIds.isEmpty()) {
            return ItemRetryEligibility(
                retryableIds = emptyList(),
                cooldownSkippedIds = emptyList(),
                manualDisabledIds = emptyList(),
            )
        }
        val states = findItemFetchFailureStates(itemIds, gameVersion)
        val retryable = mutableListOf<Int>()
        val cooldownSkipped = mutableListOf<Int>()
        val manualDisabled = mutableListOf<Int>()

        itemIds.distinct().forEach { itemId ->
            val state = states[itemId]
            when {
                state == null -> retryable += itemId
                state.manualDisabled -> manualDisabled += itemId
                state.nextRetryAt != null && state.nextRetryAt.isAfter(now) -> cooldownSkipped += itemId
                else -> retryable += itemId
            }
        }

        return ItemRetryEligibility(
            retryableIds = retryable,
            cooldownSkippedIds = cooldownSkipped,
            manualDisabledIds = manualDisabled,
        )
    }

    fun upsertItemFetchFailureState(
        itemId: Int,
        failureCount: Int,
        lastErrorStatus: String?,
        lastErrorMessage: String?,
        lastFailedAt: OffsetDateTime,
        nextRetryAt: OffsetDateTime?,
        manualDisabled: Boolean,
        gameVersion: GameVersion,
    ) {
        jdbcTemplate.update(
            """
            INSERT INTO item_fetch_failure (
                item_id,
                game_version_id,
                failure_count,
                last_error_status,
                last_error_message,
                last_failed_at,
                next_retry_at,
                manual_disabled
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE
                failure_count = VALUES(failure_count),
                last_error_status = VALUES(last_error_status),
                last_error_message = VALUES(last_error_message),
                last_failed_at = VALUES(last_failed_at),
                next_retry_at = VALUES(next_retry_at),
                manual_disabled = VALUES(manual_disabled)
            """.trimIndent(),
            itemId,
            gameVersion.id,
            failureCount,
            lastErrorStatus,
            lastErrorMessage,
            lastFailedAt.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime(),
            nextRetryAt?.withOffsetSameInstant(ZoneOffset.UTC)?.toLocalDateTime(),
            manualDisabled,
        )
    }

    fun clearItemFetchFailureStates(
        itemIds: Collection<Int>,
        gameVersion: GameVersion,
    ) {
        if (itemIds.isEmpty()) return
        itemIds
            .distinct()
            .chunked(ITEM_JDBC_CHUNK_SIZE)
            .forEach { chunk ->
                jdbcTemplate.update(
                    "DELETE FROM item_fetch_failure WHERE game_version_id = ? AND item_id IN (${placeholders(chunk.size)})",
                    gameVersion.id,
                    *chunk.toTypedArray(),
                )
            }
    }

    /** Latest fetch failures of one game version, newest first. */
    fun findRecentItemFetchFailures(
        gameVersion: GameVersion,
        limit: Int,
    ): List<ItemFetchFailureState> =
        jdbcTemplate.query(
            """
            SELECT item_id, failure_count, last_error_status, last_error_message, last_failed_at, next_retry_at,
                manual_disabled
            FROM item_fetch_failure
            WHERE game_version_id = ?
            ORDER BY last_failed_at DESC, item_id
            LIMIT ?
            """.trimIndent(),
            failureStateMapper,
            gameVersion.id,
            limit,
        )

    /** Failure counts of one game version: (waiting for a retry, given up). */
    fun countItemFetchFailures(gameVersion: GameVersion): Pair<Int, Int> =
        jdbcTemplate.queryForObject(
            """
            SELECT COALESCE(SUM(manual_disabled = 0), 0) AS pending, COALESCE(SUM(manual_disabled = 1), 0) AS disabled
            FROM item_fetch_failure
            WHERE game_version_id = ?
            """.trimIndent(),
            { resultSet, _ -> resultSet.getInt("pending") to resultSet.getInt("disabled") },
            gameVersion.id,
        )!!

    /** Forgets every given-up item of one game version so the next run tries them again. */
    fun clearDisabledItemFetchFailureStates(gameVersion: GameVersion): Int =
        jdbcTemplate.update(
            "DELETE FROM item_fetch_failure WHERE game_version_id = ? AND manual_disabled = TRUE",
            gameVersion.id,
        )

    /**
     * Missing items of one game version. Sources: its auction houses' stats of [since] and the
     * day after (an IN list, so the date partitions are pruned), its own recipes and the
     * addon contributions of that version (loot, vendors, salvage, recipes, deposits, scanned prices).
     */
    fun findMissingItemIds(
        since: LocalDate,
        gameVersion: GameVersion,
    ): ItemSourceDiscovery {
        val missingItemIds = mutableListOf<Int>()
        var auctionSourceCount = 0
        var recipeCraftedSourceCount = 0
        var recipeReagentSourceCount = 0
        var contributedSourceCount = 0
        var candidateItemCount = 0
        var existingItemCount = 0

        jdbcTemplate.query(
            """
            WITH auction_source AS (
                SELECT stats.item_id
                FROM auction_stats_hourly stats
                    JOIN connected_realm cr ON cr.id = stats.connected_realm_id
                WHERE stats.date IN (?, ?)
                  AND cr.game_version_id = ?
                  AND stats.item_id > 0
                  AND (stats.pet_species_id IS NULL OR stats.pet_species_id IN (-1, 0))
                GROUP BY stats.item_id
            ),
            crafted_source AS (
                SELECT crafted_item_id AS item_id
                FROM v_recipe_crafted_output
                WHERE crafted_item_id IS NOT NULL AND game_version_id = ?
                GROUP BY crafted_item_id
            ),
            reagent_source AS (
                SELECT item_id
                FROM v_recipe_reagent
                WHERE item_id IS NOT NULL AND game_version_id = ?
                GROUP BY item_id
            ),
            contributed_source AS (
                $CONTRIBUTED_ITEM_IDS_SQL
            ),
            source_ids AS (
                SELECT item_id, 1 AS from_auction, 0 AS from_crafted, 0 AS from_reagent, 0 AS from_contrib FROM auction_source
                UNION ALL
                SELECT item_id, 0 AS from_auction, 1 AS from_crafted, 0 AS from_reagent, 0 AS from_contrib FROM crafted_source
                UNION ALL
                SELECT item_id, 0 AS from_auction, 0 AS from_crafted, 1 AS from_reagent, 0 AS from_contrib FROM reagent_source
                UNION ALL
                SELECT item_id, 0 AS from_auction, 0 AS from_crafted, 0 AS from_reagent, 1 AS from_contrib FROM contributed_source
            ),
            aggregated AS (
                SELECT
                    item_id,
                    MAX(from_auction) AS from_auction,
                    MAX(from_crafted) AS from_crafted,
                    MAX(from_reagent) AS from_reagent,
                    MAX(from_contrib) AS from_contrib
                FROM source_ids
                GROUP BY item_id
            ),
            classified AS (
                SELECT
                    aggregated.item_id,
                    aggregated.from_auction,
                    aggregated.from_crafted,
                    aggregated.from_reagent,
                    aggregated.from_contrib,
                    CASE WHEN existing_item.id IS NULL THEN 1 ELSE 0 END AS is_missing
                FROM aggregated
                LEFT JOIN (
                    SELECT DISTINCT id
                    FROM `item`
                    WHERE game_version_id = ?
                ) existing_item ON existing_item.id = aggregated.item_id
            ),
            summary AS (
                SELECT
                    COALESCE(SUM(from_auction), 0) AS auction_source_count,
                    COALESCE(SUM(from_crafted), 0) AS recipe_crafted_source_count,
                    COALESCE(SUM(from_reagent), 0) AS recipe_reagent_source_count,
                    COALESCE(SUM(from_contrib), 0) AS contributed_source_count,
                    COUNT(*) AS candidate_item_count,
                    COALESCE(SUM(CASE WHEN is_missing = 0 THEN 1 ELSE 0 END), 0) AS existing_item_count,
                    COALESCE(SUM(is_missing), 0) AS missing_item_count
                FROM classified
            )
            SELECT
                sort_order,
                item_id,
                auction_source_count,
                recipe_crafted_source_count,
                recipe_reagent_source_count,
                contributed_source_count,
                candidate_item_count,
                existing_item_count,
                missing_item_count
            FROM (
                SELECT
                    0 AS sort_order,
                    NULL AS item_id,
                    auction_source_count,
                    recipe_crafted_source_count,
                    recipe_reagent_source_count,
                    contributed_source_count,
                    candidate_item_count,
                    existing_item_count,
                    missing_item_count
                FROM summary
                UNION ALL
                SELECT
                    -- Ids only players contributed come last, so a per-run cap fetches Blizzard-seen ids first.
                    CASE WHEN from_auction + from_crafted + from_reagent > 0 THEN 1 ELSE 2 END AS sort_order,
                    classified.item_id,
                    NULL AS auction_source_count,
                    NULL AS recipe_crafted_source_count,
                    NULL AS recipe_reagent_source_count,
                    NULL AS contributed_source_count,
                    NULL AS candidate_item_count,
                    NULL AS existing_item_count,
                    NULL AS missing_item_count
                FROM classified
                WHERE is_missing = 1
            ) result
            ORDER BY sort_order, item_id
            """.trimIndent(),
            { resultSet ->
                if (resultSet.getInt("sort_order") == 0) {
                    auctionSourceCount = resultSet.getInt("auction_source_count")
                    recipeCraftedSourceCount = resultSet.getInt("recipe_crafted_source_count")
                    recipeReagentSourceCount = resultSet.getInt("recipe_reagent_source_count")
                    contributedSourceCount = resultSet.getInt("contributed_source_count")
                    candidateItemCount = resultSet.getInt("candidate_item_count")
                    existingItemCount = resultSet.getInt("existing_item_count")
                } else {
                    missingItemIds += resultSet.getInt("item_id")
                }
            },
            since,
            since.plusDays(1),
            gameVersion.id,
            gameVersion.id,
            gameVersion.id,
            *Array(CONTRIBUTED_ITEM_TABLES.size) { gameVersion.id },
            gameVersion.id,
        )

        return ItemSourceDiscovery(
            auctionSourceCount = auctionSourceCount,
            recipeCraftedSourceCount = recipeCraftedSourceCount,
            recipeReagentSourceCount = recipeReagentSourceCount,
            contributedSourceCount = contributedSourceCount,
            candidateItemCount = candidateItemCount,
            existingItemCount = existingItemCount,
            missingItemIds = missingItemIds,
        )
    }

    fun findExistingItemIds(
        itemIds: Collection<Int>,
        gameVersion: GameVersion,
    ): Set<Int> {
        if (itemIds.isEmpty()) return emptySet()
        return itemIds
            .distinct()
            .chunked(ITEM_JDBC_CHUNK_SIZE)
            .flatMap { chunk ->
                jdbcTemplate.query(
                    "SELECT DISTINCT id FROM `item` WHERE game_version_id = ? AND id IN (${placeholders(chunk.size)})",
                    { resultSet, _ -> resultSet.getInt("id") },
                    gameVersion.id,
                    *chunk.toTypedArray(),
                )
            }.toSet()
    }

    fun findMissingItemIdsForEnabledExpansionRanges(): ExpansionRangeItemDiscovery {
        val candidateIds = linkedSetOf<Int>()
        jdbcTemplate.query(
            """
            SELECT start_item_id, end_item_id
            FROM expansion_item_range
            WHERE enabled = TRUE
            ORDER BY start_item_id, end_item_id
            """.trimIndent(),
            { resultSet ->
                val start = resultSet.getInt("start_item_id")
                val end = resultSet.getInt("end_item_id")
                for (itemId in start..end) {
                    candidateIds += itemId
                }
            },
        )
        val existingIds = findExistingItemIds(candidateIds, GameVersion.RETAIL)
        return ExpansionRangeItemDiscovery(
            candidateItemCount = candidateIds.size,
            existingItemCount = existingIds.size,
            missingItemIds = candidateIds.filterNot(existingIds::contains),
        )
    }

    @Transactional
    fun syncItems(
        items: List<Item>,
        gameVersion: GameVersion,
    ): ItemPersistenceSummary = itemPersistenceWriter.syncItems(items, gameVersion)

    private fun placeholders(count: Int): String = List(count) { "?" }.joinToString(",")
}
