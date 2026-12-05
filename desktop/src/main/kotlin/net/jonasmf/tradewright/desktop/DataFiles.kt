package net.jonasmf.tradewright.desktop

import kotlinx.serialization.json.JsonElement
import java.nio.file.Files
import java.nio.file.Path

const val MARKET_FILE = "Data_Market.lua"
const val COMMUNITY_FILE = "Data_Community.lua"
const val PERSONAL_FILE = "Data_Personal.lua"
const val HISTORY_FILE = "Data_History.lua"

private const val HEADER = "-- Written by the Tradewright app. Changes are overwritten.\n"

/**
 * Key of a cached data file in the settings, under the cache folder and (plus `.lua.gz`) under `addon-data/v1/`;
 * community files have no house, a house's price history file ([history]) ends in `.history`.
 */
fun dataFileKey(
    gameVersion: String,
    region: String,
    auctionHouseId: Long?,
    history: Boolean = false,
): String =
    when {
        auctionHouseId == null -> "$gameVersion/community"
        history -> "$gameVersion/$region/$auctionHouseId.history"
        else -> "$gameVersion/$region/$auctionHouseId"
    }

fun cachedDataFile(
    cacheDir: Path,
    key: String,
): Path = cacheDir.resolve("$key.lua")

/**
 * Rewrites `Data_Market.lua` and `Data_History.lua` (the cached market and price history files of [houses],
 * concatenated) and `Data_Community.lua` of [install]. Does nothing when the data addon is not installed.
 */
fun writeDataFiles(
    install: WowInstall,
    houses: List<House>,
    cacheDir: Path,
) {
    if (!Files.isDirectory(install.dataAddon)) return
    listOf(MARKET_FILE to false, HISTORY_FILE to true).forEach { (file, history) ->
        val parts = houses.map { cachedDataFile(cacheDir, dataFileKey(install.gameVersion, it.region, it.auctionHouseId, history)) }
        writeConcatenated(install.dataAddon.resolve(file), parts)
    }
    writeConcatenated(
        install.dataAddon.resolve(COMMUNITY_FILE),
        listOf(cachedDataFile(cacheDir, dataFileKey(install.gameVersion, "", null))),
    )
}

private fun writeConcatenated(
    target: Path,
    parts: List<Path>,
) = writeAtomically(target) { temp ->
    Files.newOutputStream(temp).use { out ->
        out.write(HEADER.toByteArray())
        parts.filter { Files.isRegularFile(it) }.forEach {
            Files.copy(it, out)
            out.write('\n'.code)
        }
    }
}

fun writePersonalFile(
    install: WowInstall,
    exportedAt: Long,
    payload: JsonElement,
) {
    if (!Files.isDirectory(install.dataAddon)) throw BridgeException(409, "$DATA_ADDON is not installed")
    // Rendered before the file is touched, so an invalid payload (400) leaves the old file in place.
    val lua =
        buildString {
            append(HEADER)
            val load = buildString { writeLuaString(install.gameVersion, this) }
            writeChunkedLua(payload, this, "TradewrightData.Load(\"personal\", $load, $exportedAt, d)")
        }
    writeAtomically(install.dataAddon.resolve(PERSONAL_FILE), lua.toByteArray())
}

fun clearPersonalFile(install: WowInstall) {
    if (Files.isDirectory(install.dataAddon)) writeAtomically(install.dataAddon.resolve(PERSONAL_FILE), HEADER.toByteArray())
}

private val updatedAtPattern = Regex("""TradewrightData\.Load\(\s*"[^"]*"\s*,\s*"[^"]*"\s*,\s*(\d+)""")

/** The `updatedAt` of a data file: the third argument of its first `TradewrightData.Load` call. */
fun parseUpdatedAt(text: String): Long? =
    updatedAtPattern
        .find(text)
        ?.groupValues
        ?.get(1)
        ?.toLongOrNull()
