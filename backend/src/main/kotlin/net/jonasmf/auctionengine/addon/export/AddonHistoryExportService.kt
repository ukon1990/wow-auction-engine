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

/** Rows per `TradewrightData.Load("history", …)` string stay below this many characters; more rows start a new call. */
const val HISTORY_CHUNK_CHARS = 8_000_000

/**
 * Writes one public, gzip Lua price history file per auction house for the `Tradewright_Data` addon after each update
 * of the house, like its market file (`docs/addon-data-export.md`). Retail and WoW Forever only.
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

    /** Queues the export of [houseId]'s history file at STATS priority; does nothing for MoP Classic. */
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
     * Builds [target]'s history file from the [HISTORY_DAYS] days before [today] and [today] so far, and uploads it
     * unless its rows are unchanged or empty; returns whether it was written.
     */
    fun export(
        target: Target,
        today: LocalDate = LocalDate.now(ZoneOffset.UTC),
    ): Boolean {
        // Up to tomorrow: stat dates are realm-local, and houses east of UTC are a day ahead.
        val chunks = historyChunks(target.houseId, today.minusDays(HISTORY_DAYS), today.plusDays(1))
        if (chunks.isEmpty()) return false
        val aliases = marketExport.aliases(target)
        val hash = sha256(chunks.joinToString(";") + aliases)
        if (s3.objectMetadata(target.region, target.historyObjectKey)?.get(HASH_METADATA) == hash) return false
        val updatedAt = Instant.now().epochSecond
        val lua =
            chunks.joinToString("") { "TradewrightData.Load(\"history\", \"${target.key}\", $updatedAt, \"$it\")\n" } + aliases
        s3.uploadBytes(
            region = target.region,
            key = target.historyObjectKey,
            bytes = gzip(lua.toByteArray()),
            contentType = "text/plain; charset=utf-8",
            contentEncoding = "gzip",
            cacheControl = "public, max-age=${AddonMarketExportService.MAX_AGE_SECONDS}",
            metadata = mapOf(HASH_METADATA to hash),
        )
        index.record(target, history = updatedAt)
        log.info("Wrote addon history file {} ({} chars, {} strings)", target.historyObjectKey, lua.length, chunks.size)
        return true
    }

    /**
     * Rows `<itemKey>,<day>:<avgPrice>|…` (day = days since 1970-01-01) joined by `;`, sorted by item, in strings of at
     * most [HISTORY_CHUNK_CHARS] characters (a single longer row gets a string of its own).
     */
    private fun historyChunks(
        houseId: Int,
        from: LocalDate,
        to: LocalDate,
    ): List<String> {
        val chunks = HistoryChunks()
        var key: String? = null
        val row = StringBuilder()
        repository.streamDailyAverages(houseId, from, to) { day ->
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
