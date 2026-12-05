package net.jonasmf.tradewright.desktop

import kotlinx.serialization.Serializable
import java.io.IOException
import java.nio.file.Files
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

private val log = Logger.getLogger("DataUpdater")

/** Keeps the market and community files of every supported install current (conditional GETs, cached per file). */
class DataUpdater(
    private val config: AppConfig,
    private val store: SettingsStore,
    private val downloader: Downloader,
) {
    /** Refreshes the files of [installs]; returns the ids of the installs whose `Tradewright_Data` files changed. */
    @Synchronized
    fun refresh(
        installs: List<WowInstall>,
        forceWrite: Set<String> = emptySet(),
    ): List<String> =
        installs.filter { it.flavour.supported }.mapNotNull { install ->
            val houses = houses(install)
            val changedHouses =
                houses.count { refreshFile(install.gameVersion, it.region, it.auctionHouseId) } +
                    houses.count { refreshFile(install.gameVersion, it.region, it.auctionHouseId, history = true) }
            val changedCommunity = refreshFile(install.gameVersion, communityRegion(houses), null)
            val changed = changedHouses > 0 || changedCommunity || install.id in forceWrite
            if (changed) writeDataFiles(install, houses, config.dataDir)
            install.id.takeIf { changed }
        }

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
        history: Boolean = false,
    ): Boolean {
        val key = dataFileKey(gameVersion, region, auctionHouseId, history)
        val path = "$key.lua.gz"
        val cache = cachedDataFile(config.dataDir, key)
        val state = store.current.dataFiles[key]
        val etag = state?.etag?.takeIf { Files.isRegularFile(cache) }
        val result =
            try {
                downloader.fetch(config.dataBase(region).resolve("addon-data/v1/$path"), etag)
            } catch (e: IOException) {
                log.warning("Data file $key: ${e.message}")
                return false
            }
        val now = Instant.now().epochSecond
        if (result !is Fetched.Body) {
            store.update { it.copy(dataFiles = it.dataFiles + (key to (state ?: DataFileState()).copy(checkedAt = now))) }
            return false
        }
        val bytes = gunzipIfNeeded(result.bytes)
        writeAtomically(cache, bytes)
        val updatedAt = parseUpdatedAt(String(bytes, Charsets.UTF_8))
        store.update { it.copy(dataFiles = it.dataFiles + (key to DataFileState(result.etag, updatedAt, now))) }
        return true
    }
}
