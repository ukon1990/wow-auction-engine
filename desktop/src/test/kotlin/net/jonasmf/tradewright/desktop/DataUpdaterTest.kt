package net.jonasmf.tradewright.desktop

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Conditional GETs against a real HTTP server: 200 with ETag, 304, 404 and 500. */
class DataUpdaterTest {
    @TempDir
    lateinit var temp: Path

    private lateinit var server: HttpServer
    private var marketStatus = 200
    private var marketBody = market(1)
    private var marketRequests = 0
    private var recentRequests = 0
    private var indexBody: String? = null

    private fun market(updatedAt: Long) = "TradewrightData.Load(\"market\", \"3:1305\", $updatedAt, \"1,2,3,,,\")"

    @BeforeEach
    fun startServer() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/addon-data/v1/retail/eu/index.json") { exchange ->
            val body = indexBody?.toByteArray()
            if (body == null) {
                exchange.sendResponseHeaders(404, -1)
            } else {
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.write(body)
            }
            exchange.close()
        }
        server.createContext("/addon-data/v1/retail/eu/1305.lua.gz") { exchange ->
            marketRequests++
            val etag = "\"${marketBody.hashCode()}\""
            when {
                marketStatus != 200 -> exchange.sendResponseHeaders(marketStatus, -1)
                exchange.requestHeaders.getFirst("If-None-Match") == etag -> exchange.sendResponseHeaders(304, -1)
                else -> {
                    val body = gzip(marketBody)
                    exchange.responseHeaders.add("ETag", etag)
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.write(body)
                }
            }
            exchange.close()
        }
        server.createContext("/addon-data/v1/retail/eu/1305.history.lua.gz") { exchange ->
            val body = gzip(HISTORY)
            exchange.responseHeaders.add("ETag", "\"history\"")
            if (exchange.requestHeaders.getFirst("If-None-Match") == "\"history\"") {
                exchange.sendResponseHeaders(304, -1)
            } else {
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.write(body)
            }
            exchange.close()
        }
        server.createContext("/addon-data/v1/retail/eu/1305.recent.lua.gz") { exchange ->
            recentRequests++
            val body = gzip(RECENT)
            exchange.responseHeaders.add("ETag", "\"recent\"")
            if (exchange.requestHeaders.getFirst("If-None-Match") == "\"recent\"") {
                exchange.sendResponseHeaders(304, -1)
            } else {
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.write(body)
            }
            exchange.close()
        }
        server.createContext("/") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.start()
    }

    @AfterEach
    fun stopServer() = server.stop(0)

    private fun setUp(): Triple<DataUpdater, SettingsStore, WowInstall> {
        val base = "http://127.0.0.1:${server.address.port}/"
        val config = testConfig(temp.resolve("home")).copy(dataBases = REGIONS.associateWith { URI(base) })
        val store = SettingsStore(config.settingsFile)
        store.update { it.copy(houses = mapOf("retail" to listOf(House("eu", 1305)))) }
        val install = findInstalls(fakeWowFolder(temp)).first()
        Files.createDirectories(install.dataAddon)
        return Triple(DataUpdater(config, store, Downloader()), store, install)
    }

    @Test
    fun `304 keeps the cache, 500 keeps the old file and forceWrite rewrites the install's files`() {
        val (updater, store, install) = setUp()
        val marketFile = install.dataAddon.resolve(MARKET_FILE)

        assertEquals(listOf("retail"), updater.refresh(listOf(install)))
        assertTrue(install.dataAddon.resolve(HISTORY_FILE).readText().contains(HISTORY))

        assertEquals(emptyList(), updater.refresh(listOf(install)), "304")
        assertTrue(marketFile.readText().contains(market(1)))
        assertTrue(install.dataAddon.resolve(HISTORY_FILE).readText().contains(HISTORY))

        marketBody = market(2)
        marketStatus = 500
        assertEquals(emptyList(), updater.refresh(listOf(install)), "an IOException keeps the old file")
        assertTrue(marketFile.readText().contains(market(1)))
        assertEquals(1L, store.current.dataFiles["retail/eu/1305"]?.updatedAt)

        marketStatus = 200
        marketBody = market(1)
        Files.delete(marketFile)
        assertEquals(listOf("retail"), updater.refresh(listOf(install), forceWrite = setOf("retail")), "forceWrite after 304")
        assertTrue(marketFile.readText().contains(market(1)))
    }

    @Test
    fun `with an index only newer files are fetched and the next check waits for the house's next update`() {
        val (updater, _, install) = setUp()
        val now = Instant.now().epochSecond
        fun index(market: Long) {
            indexBody = """{"updatedAt":1,"houses":{"1305":{"market":$market,"history":7,"nextUpdate":${now + 600}}}}"""
        }
        index(market = 1)
        assertEquals(listOf("retail"), updater.refresh(listOf(install)))
        assertEquals(1, marketRequests)

        assertEquals(emptyList(), updater.refresh(listOf(install)), "up to date: no file request")
        assertEquals(1, marketRequests)
        assertTrue(updater.nextCheckAt in now + 590..now + 610, "waits for the next update")

        marketBody = market(2)
        index(market = 2)
        assertEquals(listOf("retail"), updater.refresh(listOf(install)))
        assertTrue(install.dataAddon.resolve(MARKET_FILE).readText().contains(market(2)))

        index(market = 3)
        assertEquals(emptyList(), updater.refresh(listOf(install)), "the file is not written yet")
        assertEquals(3, marketRequests)
        assertTrue(updater.nextCheckAt <= Instant.now().epochSecond + 120, "checks again soon")
    }

    @Test
    fun `the recent file is fetched once the index has it, before the history file in Data_History`() {
        val (updater, _, install) = setUp()
        val now = Instant.now().epochSecond
        indexBody = """{"updatedAt":1,"houses":{"1305":{"market":1,"history":7,"nextUpdate":${now + 600}}}}"""
        updater.refresh(listOf(install))
        assertEquals(0, recentRequests, "no recent file in the index yet")

        indexBody = """{"updatedAt":2,"houses":{"1305":{"market":1,"history":7,"recent":8,"nextUpdate":${now + 600}}}}"""
        assertEquals(listOf("retail"), updater.refresh(listOf(install)))
        assertEquals(1, recentRequests)
        val lines = install.dataAddon.resolve(HISTORY_FILE).readText().lines().filter { it.startsWith("TradewrightData") }
        assertEquals(listOf(RECENT, HISTORY), lines)
    }

    @Test
    fun `a stale index entry falls back to conditional GETs every 5 minutes`() {
        val (updater, _, install) = setUp()
        val now = Instant.now().epochSecond
        indexBody = """{"updatedAt":1,"houses":{"1305":{"market":1,"history":7,"nextUpdate":${now - 3 * 3600}}}}"""
        updater.refresh(listOf(install))

        assertEquals(emptyList(), updater.refresh(listOf(install)))
        assertEquals(2, marketRequests, "the file is checked despite the index")
        assertTrue(updater.nextCheckAt in now + 290..now + 310)
    }

    @Test
    fun `a missing file counts as no file yet`() {
        val (updater, _, install) = setUp()
        updater.refresh(listOf(install))

        val community = updater.status(listOf(install)).single { it.auctionHouseId == null }
        assertNull(community.updatedAt)
        assertNotNull(community.checkedAt)
        assertFalse(cachedDataFile(temp.resolve("home/data"), "retail/community").exists())
    }

    private companion object {
        const val HISTORY = "TradewrightData.Load(\"history\", \"3:1305\", 7, \"19019,20400:1000|20401:1100\")"
        const val RECENT = "TradewrightData.Load(\"history\", \"3:1305\", 8, \"19019,20402:1200\")"
    }
}
