package net.jonasmf.auctionengine.media

import net.jonasmf.auctionengine.config.BlizzardApiProperties
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.media.repository.BlizzardMediaFetchEntityKind
import net.jonasmf.auctionengine.media.repository.BlizzardMediaFetchFailureRepository
import net.jonasmf.auctionengine.item.repository.ItemFetchFailureState
import net.jonasmf.auctionengine.item.repository.ItemJdbcRepository
import net.jonasmf.auctionengine.media.repository.MediaFetchFailureState
import net.jonasmf.auctionengine.media.repository.NpcPortraitRepository
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.core.scheduler.Schedulers
import java.time.Clock
import java.time.Duration
import java.time.OffsetDateTime
import java.util.concurrent.ConcurrentHashMap

private const val MEDIA_BACKFILL_CHUNK_SIZE = 500
private const val MEDIA_BACKFILL_DISABLE_FAILURE_COUNT = 10
private val MEDIA_BACKFILL_BASE_BACKOFF: Duration = Duration.ofHours(1)
private val MEDIA_BACKFILL_MAX_BACKOFF: Duration = Duration.ofDays(7)

private const val NEEDS_MEDIA_BACKFILL_SQL =
    "(media_url IS NULL OR media_url = '' OR media_url LIKE '%/data/wow/media/%')"

private data class MediaBackfillRow(
    val id: Int,
    val mediaLookupId: Int,
    val mediaUrl: String?,
    val mediaSourceUrl: String?,
)

data class BlizzardMediaBackfillResult(
    val region: Region,
    val itemUpdates: Int,
    val itemAppearanceUpdates: Int,
    val recipeUpdates: Int,
    val professionUpdates: Int,
    val npcPortraitUpdates: Int = 0,
) {
    val totalUpdates: Int = itemUpdates + itemAppearanceUpdates + recipeUpdates + professionUpdates + npcPortraitUpdates
}

@Service
class BlizzardMediaBackfillService(
    private val properties: BlizzardApiProperties,
    private val jdbcTemplate: JdbcTemplate,
    private val blizzardMediaService: BlizzardMediaService,
    private val itemJdbcRepository: ItemJdbcRepository,
    private val blizzardMediaFetchFailureRepository: BlizzardMediaFetchFailureRepository,
    private val npcPortraitRepository: NpcPortraitRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
    @Value("\${app.media-backfill.concurrency:3}")
    private val mediaBackfillConcurrency: Int,
    @Value("\${app.media-backfill.start-delay-ms:50}")
    private val mediaBackfillStartDelayMs: Long,
) {
    private val log = LoggerFactory.getLogger(BlizzardMediaBackfillService::class.java)
    private val effectiveConcurrency: Int = mediaBackfillConcurrency.coerceIn(1, 32)

    fun backfillConfiguredStaticDataRegion(): BlizzardMediaBackfillResult = backfillRegion(properties.staticDataRegion)

    fun backfillRegion(region: Region): BlizzardMediaBackfillResult =
        BlizzardMediaBackfillResult(
            region = region,
            itemUpdates = backfillTable(region, "item", BlizzardMediaType.ITEM),
            itemAppearanceUpdates = backfillTable(region, "item_appearance", BlizzardMediaType.ITEM_APPEARANCE),
            recipeUpdates = backfillTable(region, "recipe", BlizzardMediaType.RECIPE),
            professionUpdates = backfillTable(region, "profession", BlizzardMediaType.PROFESSION),
            npcPortraitUpdates = GameVersion.entries.sumOf { backfillNpcPortraits(region, it) },
        ).also { result ->
            log.info(
                "Finished Blizzard media backfill region={} itemUpdates={} itemAppearanceUpdates={} recipeUpdates={} professionUpdates={} npcPortraitUpdates={} totalUpdates={}",
                result.region,
                result.itemUpdates,
                result.itemAppearanceUpdates,
                result.recipeUpdates,
                result.professionUpdates,
                result.npcPortraitUpdates,
                result.totalUpdates,
            )
        }

    /** Item appearances are retail-only; every other table is repaired per game version. */
    private fun backfillTable(
        region: Region,
        tableName: String,
        type: BlizzardMediaType,
    ): Int =
        (if (tableName == "item_appearance") listOf(GameVersion.RETAIL) else GameVersion.entries)
            .sumOf { gameVersion -> backfillTable(region, tableName, type, gameVersion) }

    private fun backfillTable(
        region: Region,
        tableName: String,
        type: BlizzardMediaType,
        gameVersion: GameVersion,
    ): Int {
        val mediaFetchKind = BlizzardMediaFetchEntityKind.forTable(tableName)
        var afterId = 0
        var updates = 0
        while (true) {
            val rows = readCandidateRows(tableName, afterId, gameVersion)
            if (rows.isEmpty()) break
            val now = OffsetDateTime.now(clock)
            val (retryableRows, eligibilityLog) =
                if (tableName == "item") {
                    val eligibility =
                        itemJdbcRepository.classifyItemRetryEligibility(
                            rows.map(MediaBackfillRow::id),
                            now,
                            gameVersion,
                        )
                    val retryableIds = eligibility.retryableIds.toSet()
                    rows.filter { retryableIds.contains(it.id) } to
                        ChunkEligibility(
                            retryable = retryableIds.size,
                            cooldown = eligibility.cooldownSkippedIds.size,
                            manualDisabled = eligibility.manualDisabledIds.size,
                        )
                } else {
                    val kind =
                        requireNotNull(mediaFetchKind) {
                            "Unsupported media backfill table $tableName"
                        }
                    val eligibility =
                        blizzardMediaFetchFailureRepository.classifyRetryEligibility(
                            kind,
                            rows.map(MediaBackfillRow::id),
                            now,
                            gameVersion,
                        )
                    val retryableIds = eligibility.retryableIds.toSet()
                    rows.filter { retryableIds.contains(it.id) } to
                        ChunkEligibility(
                            retryable = retryableIds.size,
                            cooldown = eligibility.cooldownSkippedIds.size,
                            manualDisabled = eligibility.manualDisabledIds.size,
                        )
                }

            log.info(
                "Media backfill eligibility table={} gameVersion={} afterId={} chunkSize={} retryable={} cooldownSkipped={} manualDisabledSkipped={}",
                tableName,
                gameVersion,
                afterId,
                rows.size,
                eligibilityLog.retryable,
                eligibilityLog.cooldown,
                eligibilityLog.manualDisabled,
            )

            val existingItemFailureStates =
                if (tableName == "item") {
                    itemJdbcRepository
                        .findItemFetchFailureStates(retryableRows.map(MediaBackfillRow::id), gameVersion)
                        .toMutableMap()
                } else {
                    mutableMapOf()
                }
            val existingMediaFetchFailures =
                if (mediaFetchKind != null) {
                    blizzardMediaFetchFailureRepository
                        .findFailureStates(mediaFetchKind, retryableRows.map(MediaBackfillRow::id), gameVersion)
                        .toMutableMap()
                } else {
                    mutableMapOf()
                }

            updates +=
                runChunk(retryableRows) { row ->
                    resolveAndUpdate(
                        region = region,
                        tableName = tableName,
                        type = type,
                        gameVersion = gameVersion,
                        row = row,
                        mediaFetchKind = mediaFetchKind,
                        existingItemFailureStates = existingItemFailureStates,
                        existingMediaFetchFailures = existingMediaFetchFailures,
                    )
                }

            afterId = rows.maxOf { it.id }
        }
        return updates
    }

    private data class ChunkEligibility(
        val retryable: Int,
        val cooldown: Int,
        val manualDisabled: Int,
    )

    /**
     * Portraits of the NPCs in contributed data that have none yet, a chunk at a time; failures back off like icons.
     * Classic has no contributed NPCs, so it costs one query.
     */
    private fun backfillNpcPortraits(
        region: Region,
        gameVersion: GameVersion,
    ): Int {
        val kind = BlizzardMediaFetchEntityKind.NPC_PORTRAIT
        var afterId = 0
        var updates = 0
        while (true) {
            val ids = npcPortraitRepository.missing(gameVersion.id, afterId, MEDIA_BACKFILL_CHUNK_SIZE)
            if (ids.isEmpty()) break
            val retryable =
                blizzardMediaFetchFailureRepository
                    .classifyRetryEligibility(kind, ids, OffsetDateTime.now(clock), gameVersion)
                    .retryableIds
            val failures = ConcurrentHashMap(blizzardMediaFetchFailureRepository.findFailureStates(kind, retryable, gameVersion))
            updates +=
                runChunk(retryable) { npcId ->
                    val url = blizzardMediaService.resolveNpcPortrait(region, npcId, gameVersion)
                    if (url != null) {
                        npcPortraitRepository.save(npcId, gameVersion.id, url)
                        blizzardMediaFetchFailureRepository.clearFailureStates(kind, listOf(npcId), gameVersion)
                    } else {
                        recordMediaFetchFailure(npcId, kind, gameVersion, failures)
                    }
                    url != null
                }
            afterId = ids.last()
        }
        return updates
    }

    /** Runs [resolve] for each row, paced and [effectiveConcurrency] at a time; the number of rows it updated. */
    private fun <T : Any> runChunk(
        retryableRows: List<T>,
        resolve: (T) -> Boolean,
    ): Int {
        if (retryableRows.isEmpty()) return 0
        val baseFlux = Flux.fromIterable(retryableRows)
        val paced =
            if (mediaBackfillStartDelayMs > 0) {
                baseFlux.delayElements(Duration.ofMillis(mediaBackfillStartDelayMs))
            } else {
                baseFlux
            }
        return paced
            .flatMap(
                { row ->
                    Mono
                        .fromCallable { resolve(row) }
                        .subscribeOn(Schedulers.boundedElastic())
                },
                effectiveConcurrency,
            ).collectList()
            .block()
            .orEmpty()
            .count { it }
    }

    /** `item_appearance` has no game version column; it is retail-only. */
    private fun gameVersionFilter(
        tableName: String,
        gameVersion: GameVersion,
    ): String = if (tableName == "item_appearance") "" else " AND game_version_id = ${gameVersion.id}"

    private fun readCandidateRows(
        tableName: String,
        afterId: Int,
        gameVersion: GameVersion,
    ): List<MediaBackfillRow> {
        val mediaLookupExpression =
            if (tableName == "item_appearance") {
                "item_display_info_id"
            } else {
                "id"
            }
        return jdbcTemplate.query(
            """
            SELECT id, $mediaLookupExpression AS media_lookup_id, media_url, media_source_url
            FROM `$tableName`
            WHERE $NEEDS_MEDIA_BACKFILL_SQL
              AND id > ?${gameVersionFilter(tableName, gameVersion)}
            ORDER BY id
            LIMIT ?
            """.trimIndent(),
            { rs, _ ->
                MediaBackfillRow(
                    id = rs.getInt("id"),
                    mediaLookupId = rs.getInt("media_lookup_id"),
                    mediaUrl = rs.getString("media_url"),
                    mediaSourceUrl = rs.getString("media_source_url"),
                )
            },
            afterId,
            MEDIA_BACKFILL_CHUNK_SIZE,
        )
    }

    private fun resolveAndUpdate(
        region: Region,
        tableName: String,
        type: BlizzardMediaType,
        gameVersion: GameVersion,
        row: MediaBackfillRow,
        mediaFetchKind: BlizzardMediaFetchEntityKind?,
        existingItemFailureStates: MutableMap<Int, ItemFetchFailureState>,
        existingMediaFetchFailures: MutableMap<Int, MediaFetchFailureState>,
    ): Boolean {
        val sourceHref = sourceHref(row)
        val resolved = blizzardMediaService.resolve(region, type, row.mediaLookupId, gameVersion, sourceHref, row.id)
        if (resolved != null) {
            jdbcTemplate.update(
                """
                UPDATE `$tableName`
                SET media_url = ?, media_source_url = ?
                WHERE id = ?${gameVersionFilter(tableName, gameVersion)}
                """.trimIndent(),
                resolved.mediaUrl,
                resolved.mediaSourceUrl,
                row.id,
            )
            if (tableName == "item") {
                itemJdbcRepository.clearItemFetchFailureStates(listOf(row.id), gameVersion)
            } else if (mediaFetchKind != null) {
                blizzardMediaFetchFailureRepository.clearFailureStates(mediaFetchKind, listOf(row.id), gameVersion)
            }
            return true
        }

        if (tableName == "item") {
            recordItemFailure(row.id, gameVersion, existingItemFailureStates)
        } else if (mediaFetchKind != null) {
            recordMediaFetchFailure(row.id, mediaFetchKind, gameVersion, existingMediaFetchFailures)
        }
        return false
    }

    private fun recordItemFailure(
        itemId: Int,
        gameVersion: GameVersion,
        existingFailureStates: MutableMap<Int, ItemFetchFailureState>,
    ) {
        val failedAt = OffsetDateTime.now(clock)
        val previousFailureCount = existingFailureStates[itemId]?.failureCount ?: 0
        val currentFailureCount = previousFailureCount + 1
        val manualDisabled = currentFailureCount >= MEDIA_BACKFILL_DISABLE_FAILURE_COUNT
        val nextRetryAt =
            if (manualDisabled) {
                null
            } else {
                failedAt.plus(backoffForFailureCount(currentFailureCount))
            }
        itemJdbcRepository.upsertItemFetchFailureState(
            itemId = itemId,
            failureCount = currentFailureCount,
            lastErrorStatus = null,
            lastErrorMessage = "media resolution returned null",
            lastFailedAt = failedAt,
            nextRetryAt = nextRetryAt,
            manualDisabled = manualDisabled,
            gameVersion = gameVersion,
        )
        existingFailureStates[itemId] =
            ItemFetchFailureState(
                itemId = itemId,
                failureCount = currentFailureCount,
                lastErrorStatus = null,
                lastErrorMessage = "media resolution returned null",
                lastFailedAt = failedAt,
                nextRetryAt = nextRetryAt,
                manualDisabled = manualDisabled,
            )
    }

    private fun recordMediaFetchFailure(
        entityId: Int,
        kind: BlizzardMediaFetchEntityKind,
        gameVersion: GameVersion,
        existing: MutableMap<Int, MediaFetchFailureState>,
    ) {
        val failedAt = OffsetDateTime.now(clock)
        val previousFailureCount = existing[entityId]?.failureCount ?: 0
        val currentFailureCount = previousFailureCount + 1
        val manualDisabled = currentFailureCount >= MEDIA_BACKFILL_DISABLE_FAILURE_COUNT
        val nextRetryAt =
            if (manualDisabled) {
                null
            } else {
                failedAt.plus(backoffForFailureCount(currentFailureCount))
            }
        blizzardMediaFetchFailureRepository.upsertFailureState(
            entityKind = kind,
            entityId = entityId,
            failureCount = currentFailureCount,
            lastErrorStatus = null,
            lastErrorMessage = "media resolution returned null",
            lastFailedAt = failedAt,
            nextRetryAt = nextRetryAt,
            manualDisabled = manualDisabled,
            gameVersion = gameVersion,
        )
        existing[entityId] =
            MediaFetchFailureState(
                entityKind = kind,
                entityId = entityId,
                failureCount = currentFailureCount,
                lastErrorStatus = null,
                lastErrorMessage = "media resolution returned null",
                lastFailedAt = failedAt,
                nextRetryAt = nextRetryAt,
                manualDisabled = manualDisabled,
            )
    }

    private fun backoffForFailureCount(failureCount: Int): Duration {
        val shift = (failureCount - 1).coerceAtLeast(0)
        val exponential = if (shift >= 62) Long.MAX_VALUE else 1L shl shift
        val backoff = MEDIA_BACKFILL_BASE_BACKOFF.multipliedBy(exponential)
        return if (backoff > MEDIA_BACKFILL_MAX_BACKOFF) MEDIA_BACKFILL_MAX_BACKOFF else backoff
    }

    private fun sourceHref(row: MediaBackfillRow): String? =
        row.mediaSourceUrl
            ?: row.mediaUrl?.takeIf { it.contains("/data/wow/media/") }
}
