package net.jonasmf.auctionengine.addon.export

import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.integration.aws.AmazonS3Service
import net.jonasmf.auctionengine.schedules.BackgroundWorkLauncher
import net.jonasmf.auctionengine.schedules.WorkPriority
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPOutputStream

/**
 * Writes one public, gzip Lua file per auction house for the `Tradewright_Data` addon after the house updates
 * (`docs/addon-data-export.md`). Retail and WoW Forever only.
 */
@Service
class AddonMarketExportService(
    private val repository: AddonMarketExportRepository,
    private val s3: AmazonS3Service,
    private val launcher: BackgroundWorkLauncher,
    private val index: AddonDataIndexService,
) {
    private val log = LoggerFactory.getLogger(AddonMarketExportService::class.java)
    private val running = ConcurrentHashMap<String, AtomicBoolean>()

    /** A house's file: the addon's market key and the S3 key `<prefix>/<gameVersion>/<region>/<houseId>.lua.gz`. */
    data class Target(
        val region: Region,
        val gameVersion: GameVersion,
        val houseId: Int,
        val key: String,
    ) {
        val objectKey: String get() = "$PREFIX/${gameVersion.code}/${region.code}/$houseId.lua.gz"

        /** The house's price history file (`AddonHistoryExportService`). */
        val historyObjectKey: String get() = "$PREFIX/${gameVersion.code}/${region.code}/$houseId.history.lua.gz"

        /** The house's price history of the days after the nightly rollup, today so far (`AddonHistoryExportService`). */
        val recentObjectKey: String get() = "$PREFIX/${gameVersion.code}/${region.code}/$houseId.recent.lua.gz"

        /** The index of the region's houses (`AddonDataIndexService`). */
        val indexObjectKey: String get() = "$PREFIX/${gameVersion.code}/${region.code}/index.json"
    }

    /** Queues the export of [houseId]'s file at STATS priority; does nothing for MoP Classic. */
    fun requestExport(
        houseId: Int,
        region: Region,
        gameVersion: GameVersion,
    ) {
        val target = targetFor(houseId, region, gameVersion) ?: return
        val flag = running.computeIfAbsent(target.objectKey) { AtomicBoolean() }
        launcher.launchSingleFlight(flag, "addon-market-export ${target.objectKey}", WorkPriority.STATS) { export(target) }
    }

    /**
     * Builds [target]'s file and uploads it unless its rows and expected next update are unchanged; records it in the
     * index either way; returns whether it was written. The `Load` call's fifth argument is that next update (epoch
     * seconds, `nil` when unknown), so the addon can tell when new data is due.
     */
    fun export(target: Target): Boolean {
        val tsmRegion = target.region.name.takeIf { target.gameVersion == GameVersion.RETAIL }
        val snapshot = repository.latestSnapshot(target.houseId, target.gameVersion, tsmRegion) ?: return false
        val packed = pack(snapshot.rows)
        val aliases = aliases(target)
        val nextUpdate = index.nextUpdate(target)
        val hash = sha256("$packed$aliases|$nextUpdate")
        if (s3.objectMetadata(target.region, target.objectKey)?.get(HASH_METADATA) == hash) {
            index.record(target)
            return false
        }
        val updatedAt = snapshot.lastModified.epochSecond
        val lua = "TradewrightData.Load(\"market\", \"${target.key}\", $updatedAt, \"$packed\", ${nextUpdate ?: "nil"})\n$aliases"
        s3.uploadBytes(
            region = target.region,
            key = target.objectKey,
            bytes = gzip(lua.toByteArray()),
            contentType = "text/plain; charset=utf-8",
            contentEncoding = "gzip",
            cacheControl = "public, max-age=$MAX_AGE_SECONDS",
            metadata = mapOf(HASH_METADATA to hash),
        )
        index.record(target, market = updatedAt)
        log.info("Wrote addon market file {} ({} rows)", target.objectKey, snapshot.rows.size)
        return true
    }

    /**
     * For a Retail realm house, one `TradewrightData.Alias("<n>:<realmId>", "<n>:<connectedRealmId>")` line per realm of
     * the connected realm and for the connected realm id itself, since the addon keys prices by `GetRealmID()`.
     */
    fun aliases(target: Target): String {
        if (target.gameVersion != GameVersion.RETAIL || target.houseId < 0) return ""
        val number = addonRegionNumber(target.region)
        return (repository.realmIds(target.houseId) + target.houseId)
            .distinct()
            .sorted()
            .joinToString("") { "TradewrightData.Alias(\"$number:$it\", \"${target.key}\")\n" }
    }

    companion object {
        const val PREFIX = "addon-data/v1"
        const val HASH_METADATA = "rows-sha256"
        const val MAX_AGE_SECONDS = 300

        /** The addon's region number (`GetCurrentRegion()`), not the `region` table id. */
        fun addonRegionNumber(region: Region): Int =
            when (region) {
                Region.NorthAmerica -> 1
                Region.Korea -> 2
                Region.Europe -> 3
                Region.Taiwan -> 4
            }

        /** Null for MoP Classic, which the addon does not support. */
        fun targetFor(
            houseId: Int,
            region: Region,
            gameVersion: GameVersion,
        ): Target? {
            val number = addonRegionNumber(region)
            return when (gameVersion) {
                GameVersion.CLASSIC -> null
                GameVersion.FOREVER -> {
                    val house = ForeverHouses.byConnectedId(houseId) ?: return null
                    Target(region, gameVersion, houseId, "$number:ah${house.ahId}" + if (houseId < 0) ":c" else "")
                }
                GameVersion.RETAIL -> Target(region, gameVersion, houseId, if (houseId < 0) "$number" else "$number:$houseId")
            }
        }

        /**
         * Rows as `<itemKey>,<minBuyout>,<quantity>,<usualPrice>,<saleRatePermille>,<soldPerDayHundredths>` joined by
         * `;`; `<itemKey>` is the item id, or `<itemId>:0:0:<speciesId>` for a battle pet; unknown figures are empty.
         */
        fun pack(rows: List<AddonMarketRow>): String =
            rows
                .sortedWith(compareBy({ it.itemId }, { it.petSpeciesId }))
                .joinToString(";") { row ->
                    listOf(
                        itemKey(row.itemId, row.petSpeciesId),
                        "${row.minBuyout}",
                        "${row.quantity}",
                        row.usualPrice?.toString().orEmpty(),
                        scaled(row.saleRate, PERMILLE),
                        scaled(row.soldPerDay, HUNDREDTHS),
                    ).joinToString(",")
                }

        /** The addon's item key: the item id, or `<itemId>:0:0:<speciesId>` for a battle pet. */
        fun itemKey(
            itemId: Int,
            petSpeciesId: Int,
        ): String = if (petSpeciesId > 0) "$itemId:0:0:$petSpeciesId" else "$itemId"

        private const val PERMILLE = 1000
        private const val HUNDREDTHS = 100

        private fun scaled(
            value: Double?,
            factor: Int,
        ): String = value?.let { Math.round(it * factor).toString() }.orEmpty()

        fun sha256(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

        fun gzip(bytes: ByteArray): ByteArray =
            ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()
    }
}
