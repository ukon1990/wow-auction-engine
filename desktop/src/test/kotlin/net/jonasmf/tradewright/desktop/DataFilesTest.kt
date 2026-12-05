package net.jonasmf.tradewright.desktop

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DataFilesTest {
    @TempDir
    lateinit var temp: Path

    private fun retail(withDataAddon: Boolean = true): WowInstall {
        val install = findInstalls(fakeWowFolder(temp)).first()
        if (withDataAddon) Files.createDirectories(install.dataAddon)
        return install
    }

    private fun market(
        key: String,
        updatedAt: Long,
    ) = "TradewrightData.Load(\"market\", \"$key\", $updatedAt, \"1,2,3,,,\")"

    @Test
    fun `concatenates the cached files of the chosen houses`() {
        val cache = temp.resolve("cache")
        val install = retail()
        writeAtomically(cachedDataFile(cache, "retail/eu/1305"), market("3:1305", 10).toByteArray())
        writeAtomically(cachedDataFile(cache, "retail/eu/-3"), market("3", 11).toByteArray())
        writeAtomically(cachedDataFile(cache, "retail/community"), "TradewrightData.Load(\"community\", \"retail\", 9, {})".toByteArray())
        val history = "TradewrightData.Load(\"history\", \"3\", 12, \"1,20000:5\")"
        writeAtomically(cachedDataFile(cache, dataFileKey("retail", "eu", -3, HouseFile.HISTORY)), history.toByteArray())
        val recent = "TradewrightData.Load(\"history\", \"3\", 13, \"1,20001:6\")"
        writeAtomically(cachedDataFile(cache, dataFileKey("retail", "eu", -3, HouseFile.RECENT)), recent.toByteArray())

        writeDataFiles(install, listOf(House("eu", 1305), House("eu", -3), House("eu", 999)), cache)

        val marketFile = install.dataAddon.resolve(MARKET_FILE).readText()
        assertTrue(marketFile.startsWith("--"))
        assertEquals(listOf(market("3:1305", 10), market("3", 11)), marketFile.lines().drop(1).filter { it.isNotBlank() })
        // Recent days first: the addon keeps the later call's price of a day, and the rollup's is final.
        assertEquals(listOf(recent, history), install.dataAddon.resolve(HISTORY_FILE).readText().lines().drop(1).filter { it.isNotBlank() })
        assertTrue(install.dataAddon.resolve(COMMUNITY_FILE).readText().contains("\"community\", \"retail\", 9"))
    }

    @Test
    fun `without houses the files hold only the header and nothing is written without the data addon`() {
        val install = retail()
        writeDataFiles(install, emptyList(), temp.resolve("cache"))
        assertEquals(1, install.dataAddon.resolve(MARKET_FILE).readText().lines().count { it.isNotBlank() })

        val other = WowInstall(Flavour.FOREVER, temp.resolve("World of Warcraft/_forever_"))
        writeDataFiles(other, emptyList(), temp.resolve("cache"))
        assertFalse(other.dataAddon.exists())
    }

    @Test
    fun `writes and clears the personal file`() {
        val install = retail()
        val payload = Json.parseToJsonElement("""{"characters":{"Name-Realm":{"meta":{"level":80}}},"holdings":{"12345":{"bags":2}}}""")

        writePersonalFile(install, 1_700_000_000, payload)

        assertEquals(
            listOf(
                "do local d = {characters={[\"Name-Realm\"]={meta={level=80}}},holdings={[12345]={bags=2}}}",
                "TradewrightData.Load(\"personal\", \"retail\", 1700000000, d)",
                "end",
            ),
            install.dataAddon.resolve(PERSONAL_FILE).readText().lines().subList(1, 4),
        )
        clearPersonalFile(install)
        assertFalse(install.dataAddon.resolve(PERSONAL_FILE).readText().contains("Load"))
    }

    @Test
    fun `reads updatedAt from the first Load call`() {
        assertEquals(1733312000L, parseUpdatedAt("-- x\nTradewrightData.Load(\"market\", \"3:1305\", 1733312000, \"\")"))
        assertNull(parseUpdatedAt("return {}"))
    }

    @Test
    fun `downloads gzipped files once and assembles the install's data files`() {
        val remote = Files.createDirectories(temp.resolve("remote/addon-data/v1/retail/eu"))
        Files.write(remote.resolve("1305.lua.gz"), gzip(market("3:1305", 42)))
        Files.write(remote.parent.resolve("community.lua.gz"), gzip("TradewrightData.Load(\"community\", \"retail\", 7, {})"))
        val config = testConfig(temp.resolve("home"), temp.resolve("remote"))
        val store = SettingsStore(config.settingsFile)
        store.update { it.copy(houses = mapOf("retail" to listOf(House("eu", 1305), House("eu", 404)))) }
        val updater = DataUpdater(config, store, Downloader())
        val installs = listOf(retail())

        assertEquals(listOf("retail"), updater.refresh(installs))
        assertEquals(emptyList(), updater.refresh(installs))

        assertTrue(installs[0].dataAddon.resolve(MARKET_FILE).readText().contains(market("3:1305", 42)))
        val status = updater.status(installs).associateBy { it.auctionHouseId }
        assertEquals(42L, status.getValue(1305).updatedAt)
        assertNull(status.getValue(404).updatedAt)
        assertEquals(7L, status.getValue(null).updatedAt)
        assertTrue(status.values.all { it.checkedAt != null })
    }
}
