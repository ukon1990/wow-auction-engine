package net.jonasmf.auctionengine.addon.export

import net.jonasmf.auctionengine.addon.export.AddonMarketExportService.Companion.HASH_METADATA
import net.jonasmf.auctionengine.addon.export.AddonMarketExportService.Companion.gzip
import net.jonasmf.auctionengine.addon.export.AddonMarketExportService.Companion.itemKey
import net.jonasmf.auctionengine.addon.export.AddonMarketExportService.Companion.sha256
import net.jonasmf.auctionengine.addon.export.AddonMarketExportService.Target
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.integration.aws.AmazonS3Service
import net.jonasmf.auctionengine.schedules.BackgroundWorkLauncher
import net.jonasmf.auctionengine.schedules.WorkPriority
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Days of daily average prices in a house's price history file before today (today comes on top). */
const val HISTORY_DAYS = 30L

/** Object metadata of the rollup part: the newest rollup day it holds, so an unchanged day skips the query. */
private const val THROUGH_METADATA = "through-day"

/** The past part's `through-day` without any rollup day in the window: it then holds no rows. */
private const val NO_ROLLUP = "none"

/** Rows per `TradewrightData.Load("history", …)` string stay below this many characters; more rows start a new call. */
const val HISTORY_CHUNK_CHARS = 8_000_000

/**
 * Writes the public, gzip Lua price history files of each auction house for the `Tradewright_Data` addon after each
 * update of the house, like its market file: the rollup days and the days since (`docs/addon-data-export.md`). Retail and WoW Forever only.
 */
@Service
class AddonHistoryExportService(
    private val repository: AddonMarketExportRepository,
    private val marketExport: AddonMarketExportService,
    private val s3: AmazonS3Service,
    private val launcher: BackgroundWorkLauncher,
    private val index: AddonDataIndexService,
) {
    private val log = LoggerFactory.getLogger(AddonHistoryExportService::class.java)
    private val running = ConcurrentHashMap<String, AtomicBoolean>()

    /** Queues the export of [houseId]'s history at STATS priority; does nothing for MoP Classic. */
    fun requestExport(
        houseId: Int,
        region: Region,
        gameVersion: GameVersion,
    ) {
        val target = AddonMarketExportService.targetFor(houseId, region, gameVersion) ?: return
        val flag = running.computeIfAbsent(target.historyObjectKey) { AtomicBoolean() }
        launcher.launchSingleFlight(flag, "addon-history-export ${target.historyObjectKey}", WorkPriority.STATS) { export(target) }
    }

    /**
     * Exports both parts of [target]'s history for the [HISTORY_DAYS] days before [today] up to tomorrow (stat dates are
     * realm-local, and houses east of UTC are a day ahead): the rollup days ([exportPast]) first, then the days after
     * the rollup day that file holds ([exportRecent]), so a rollup in between cannot leave a day out of both.
     */
    fun export(
        target: Target,
        today: LocalDate = LocalDate.now(ZoneOffset.UTC),
    ) {
        val from = today.minusDays(HISTORY_DAYS)
        val to = today.plusDays(1)
        val through =
            runCatching { exportPast(target, from, to) }
                .onFailure { log.warn("Addon history file {} failed: {}", target.historyObjectKey, it.message) }
                .getOrElse { s3.objectMetadata(target.region, target.historyObjectKey)?.get(THROUGH_METADATA) }
        val after = through?.takeIf { it != NO_ROLLUP }?.let(LocalDate::parse) ?: from.minusDays(1)
        exportRecent(target, after, to)
    }

    /**
     * Writes the rollup days (`auction_stats_daily`) from [from] to [to] to `<id>.history.lua.gz` unless the newest
     * rollup day is the one the file already holds (object metadata [THROUGH_METADATA], checked before the rows are
     * read); returns that day, or [NO_ROLLUP].
     */
    private fun exportPast(
        target: Target,
        from: LocalDate,
        to: LocalDate,
    ): String {
        val through = repository.latestStoredDay(target.houseId, from, to)?.toString() ?: NO_ROLLUP
        if (s3.objectMetadata(target.region, target.historyObjectKey)?.get(THROUGH_METADATA) == through) return through
        val chunks =
            if (through == NO_ROLLUP) emptyList() else historyChunks { repository.streamStoredDays(target.houseId, from, to, it) }
        val updatedAt = upload(target, target.historyObjectKey, chunks, mapOf(THROUGH_METADATA to through))
        index.record(target, history = updatedAt)
        return through
    }

    /**
     * Writes the days after [after] up to [to] from the hourly prices so far to `<id>.recent.lua.gz`, with the realms'
     * aliases, unless its content is unchanged; returns whether it was written.
     */
    private fun exportRecent(
        target: Target,
        after: LocalDate,
        to: LocalDate,
    ): Boolean {
        val chunks = historyChunks { repository.streamRecentDays(target.houseId, after, to, it) }
        val aliases = marketExport.aliases(target)
        val hash = sha256(chunks.joinToString(";") + aliases)
        if (s3.objectMetadata(target.region, target.recentObjectKey)?.get(HASH_METADATA) == hash) return false
        val updatedAt = upload(target, target.recentObjectKey, chunks, mapOf(HASH_METADATA to hash), aliases)
        index.record(target, recent = updatedAt)
        return true
    }

    /** Uploads [chunks] as `Load("history", …)` calls (plus [aliases]) to [key]; returns the file's `updatedAt`. */
    private fun upload(
        target: Target,
        key: String,
        chunks: List<String>,
        metadata: Map<String, String>,
        aliases: String = "",
    ): Long {
        val updatedAt = Instant.now().epochSecond
        val lua =
            chunks.joinToString("") { "TradewrightData.Load(\"history\", \"${target.key}\", $updatedAt, \"$it\")\n" } + aliases
        s3.uploadBytes(
            region = target.region,
            key = key,
            bytes = gzip(lua.toByteArray()),
            contentType = "text/plain; charset=utf-8",
            contentEncoding = "gzip",
            cacheControl = "public, max-age=${AddonMarketExportService.MAX_AGE_SECONDS}",
            metadata = metadata,
        )
        log.info("Wrote addon history file {} ({} chars, {} strings)", key, lua.length, chunks.size)
        return updatedAt
    }

    /**
     * Rows `<itemKey>,<day>:<avgPrice>|…` (day = days since 1970-01-01) joined by `;`, sorted by item, in strings of at
     * most [HISTORY_CHUNK_CHARS] characters (a single longer row gets a string of its own).
     */
    private fun historyChunks(stream: ((AddonHistoryDay) -> Unit) -> Unit): List<String> {
        val chunks = HistoryChunks()
        var key: String? = null
        val row = StringBuilder()
        stream { day ->
            val dayKey = itemKey(day.itemId, day.petSpeciesId)
            if (dayKey != key) {
                if (key != null) chunks.add(row.toString())
                key = dayKey
                row.setLength(0)
                row.append(dayKey).append(',')
            } else {
                row.append('|')
            }
            row.append(day.date.toEpochDay()).append(':').append(day.avgPrice)
        }
        if (key != null) chunks.add(row.toString())
        return chunks.done()
    }

    private class HistoryChunks {
        private val chunks = mutableListOf<String>()
        private val current = StringBuilder()

        fun add(row: String) {
            if (current.isNotEmpty() && current.length + 1 + row.length > HISTORY_CHUNK_CHARS) flush()
            if (current.isNotEmpty()) current.append(';')
            current.append(row)
        }

        fun done(): List<String> {
            if (current.isNotEmpty()) flush()
            return chunks
        }

        private fun flush() {
            chunks += current.toString()
            current.setLength(0)
        }
    }
}
