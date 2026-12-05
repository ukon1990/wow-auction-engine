package net.jonasmf.tradewright.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.logging.Logger

@Serializable
data class DataStatus(
    val installId: String,
    val region: String?,
    val auctionHouseId: Long?,
    val updatedAt: Long?,
    val checkedAt: Long?,
)

/** A house in the region's `index.json`: its files' `updatedAt` and Blizzard's next update, epoch seconds. */
@Serializable
data class IndexHouse(
    val market: Long? = null,
    val history: Long? = null,
    val recent: Long? = null,
    val nextUpdate: Long? = null,
)

@Serializable
data class DataIndex(
    val updatedAt: Long = 0,
    val houses: Map<String, IndexHouse> = emptyMap(),
)

private val log = Logger.getLogger("DataUpdater")

/** Waits until the next check (late house, house not in the index, bounds), when an index entry counts as stale, and the community file's (written nightly) check interval, in seconds. */
private const val MIN_WAIT = 60L
private const val LATE_WAIT = 120L
private const val UNINDEXED_WAIT = 300L
private const val STALE_INDEX = 2 * 3600L
private const val MAX_WAIT = 1800L
private const val COMMUNITY_INTERVAL = 6 * 3600L

/**
 * Keeps the market, history and community files of every supported install current. Each region's `index.json`
 * says when a house's files changed and when Blizzard updates it next, so only newer files are downloaded
 * (conditional GETs, cached per file) and [nextCheckAt] waits for the next update.
 */
class DataUpdater(
    private val config: AppConfig,
    private val store: SettingsStore,
    private val downloader: Downloader,
) {
    /** When [refresh] should run next (epoch seconds). */
    @Volatile
    var nextCheckAt: Long = 0
        private set

    /** Refreshes the files of [installs]; returns the ids of the installs whose `Tradewright_Data` files changed. */
    @Synchronized
    fun refresh(
        installs: List<WowInstall>,
        forceWrite: Set<String> = emptySet(),
    ): List<String> {
        val now = Instant.now().epochSecond
        val waits = mutableListOf(MAX_WAIT)
        val indexes = mutableMapOf<String, DataIndex?>()
        val changedInstalls =
            installs.filter { it.flavour.supported }.mapNotNull { install ->
                val houses = houses(install)
                val changedHouses =
                    houses.count { house ->
                        val index =
                            indexes.getOrPut("${install.gameVersion}/${house.region}") {
                                fetchIndex(install.gameVersion, house.region)
                            }
                        val (changed, wait) =
                            refreshHouse(install.gameVersion, house, index?.houses?.get(house.auctionHouseId.toString()), now)
                        waits += wait
                        changed
                    }
                val communityKey = dataFileKey(install.gameVersion, "", null)
                val communityChecked = store.current.dataFiles[communityKey]?.checkedAt ?: 0
                val changedCommunity =
                    now - communityChecked >= COMMUNITY_INTERVAL &&
                        refreshFile(install.gameVersion, communityRegion(houses), null)
                val changed = changedHouses > 0 || changedCommunity || install.id in forceWrite
                if (changed) writeDataFiles(install, houses, config.dataDir)
                install.id.takeIf { changed }
            }
        nextCheckAt = now + waits.min().coerceIn(MIN_WAIT, MAX_WAIT)
        return changedInstalls
    }

    /**
     * Refreshes [house]'s files ([HouseFile]): with a current [indexed] entry only those it has newer than the
     * cache, else all of them with conditional GETs. Returns whether one changed and the wait until the house's next check.
     */
    private fun refreshHouse(
        gameVersion: String,
        house: House,
        indexed: IndexHouse?,
        now: Long,
    ): Pair<Boolean, Long> {
        // A next update long past means the index is no longer written: then the files are checked themselves.
        val next = indexed?.nextUpdate?.takeIf { it > now - STALE_INDEX }
        val entry = indexed?.takeIf { next != null }
        var wait = if (next == null) UNINDEXED_WAIT else if (next > now) next - now else LATE_WAIT
        val changed =
            HouseFile.entries.count { file ->
                val key = dataFileKey(gameVersion, house.region, house.auctionHouseId, file)
                val due =
                    when (file) {
                        HouseFile.MARKET -> entry?.market
                        HouseFile.HISTORY -> entry?.history
                        HouseFile.RECENT -> entry?.recent
                    }
                val fetch = entry == null || (due != null && isBehind(key, due))
                fetch &&
                    refreshFile(gameVersion, house.region, house.auctionHouseId, file).also {
                        // The index is ahead of the file (still being written): look again soon.
                        if (due != null && isBehind(key, due)) wait = minOf(wait, LATE_WAIT)
                    }
            }
        return (changed > 0) to wait
    }

    /** Whether the cached file [key] is missing or older than [due], the `updatedAt` the index has for it. */
    private fun isBehind(
        key: String,
        due: Long,
    ): Boolean {
        val cached = store.current.dataFiles[key]?.updatedAt
        return cached == null || cached < due || !Files.isRegularFile(cachedDataFile(config.dataDir, key))
    }

    /** The region's index (cached with its ETag), or null when there is none yet: then every file is checked. */
    private fun fetchIndex(
        gameVersion: String,
        region: String,
    ): DataIndex? {
        val key = "$gameVersion/$region/index"
        val cache = config.dataDir.resolve("$key.json")
        val result = fetch(key, config.dataBase(region).resolve("addon-data/v1/$gameVersion/$region/index.json"), cache)
        if (result is Fetched.Body) {
            writeAtomically(cache, result.bytes)
            saveState(key, DataFileState(result.etag, null, Instant.now().epochSecond))
        }
        if (result == Fetched.NotFound || !Files.isRegularFile(cache)) return null
        return runCatching { settingsJson.decodeFromString<DataIndex>(Files.readString(cache)) }.getOrNull()
    }

    /** Conditional GET of [url] with the ETag of [key] while [cache] exists; null (logged) when it failed. */
    private fun fetch(
        key: String,
        url: URI,
        cache: Path,
    ): Fetched? {
        val etag = store.current.dataFiles[key]?.etag?.takeIf { Files.isRegularFile(cache) }
        return try {
            downloader.fetch(url, etag)
        } catch (e: IOException) {
            log.warning("Data file $key: ${e.message}")
            null
        }
    }

    private fun saveState(
        key: String,
        state: DataFileState,
    ) = store.update { it.copy(dataFiles = it.dataFiles + (key to state)) }

    fun status(installs: List<WowInstall>): List<DataStatus> =
        installs.filter { it.flavour.supported }.flatMap { install ->
            val houses = houses(install)
            val community = DataStatus(install.id, communityRegion(houses), null, null, null)
            (houses.map { DataStatus(install.id, it.region, it.auctionHouseId, null, null) } + community).map {
                val state = store.current.dataFiles[dataFileKey(install.gameVersion, it.region.orEmpty(), it.auctionHouseId)]
                it.copy(updatedAt = state?.updatedAt, checkedAt = state?.checkedAt)
            }
        }

    private fun houses(install: WowInstall) = store.current.houses[install.id].orEmpty()

    /** The community file is the same in every regional bucket; it comes from the first house's region. */
    private fun communityRegion(houses: List<House>) = houses.firstOrNull()?.region ?: "eu"

    private fun refreshFile(
        gameVersion: String,
        region: String,
        auctionHouseId: Long?,
        file: HouseFile = HouseFile.MARKET,
    ): Boolean {
        val key = dataFileKey(gameVersion, region, auctionHouseId, file)
        val cache = cachedDataFile(config.dataDir, key)
        val result = fetch(key, config.dataBase(region).resolve("addon-data/v1/$key.lua.gz"), cache) ?: return false
        val now = Instant.now().epochSecond
        if (result !is Fetched.Body) {
            saveState(key, (store.current.dataFiles[key] ?: DataFileState()).copy(checkedAt = now))
            return false
        }
        val bytes = gunzipIfNeeded(result.bytes)
        writeAtomically(cache, bytes)
        saveState(key, DataFileState(result.etag, parseUpdatedAt(String(bytes, Charsets.UTF_8)), now))
        return true
    }
}
