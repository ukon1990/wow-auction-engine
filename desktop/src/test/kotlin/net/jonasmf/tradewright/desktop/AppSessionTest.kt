package net.jonasmf.tradewright.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.exists
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Sign-in gating, sync baselines, device id and notifications. */
class AppSessionTest {
    @TempDir
    lateinit var temp: Path

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ui = FakeUi()
    private val events = CopyOnWriteArrayList<JsonObject>()
    private var now = 1_000_000L

    private val config by lazy { testConfig(temp.resolve("home")) }
    private val wow by lazy { fakeWowFolder(temp) }

    private fun core(): AppCore {
        val store = SettingsStore(config.settingsFile)
        store.update { it.copy(installFolders = allFolders(wow)) }
        return AppCore(
            config,
            store,
            Installation(InstallKind.DEVELOPMENT, Path.of("java")),
            scope,
            ui,
            gameRunning = { false },
            clock = { now },
            savedVariablesDebounceMillis = 100,
        ).also { it.onEvent = events::add }
    }

    private fun BridgeCommands.run(request: String) = Json.parseToJsonElement(handle(request))

    private fun BridgeCommands.refused(request: String) = assertFailsWith<BridgeException> { handle(request) }.code

    // Wait for the app's background jobs (signing in starts a data refresh) before JUnit deletes the temp folder;
    // a job still writing there made the cleanup fail on slower CI machines.
    @AfterEach
    fun tearDown() = runBlocking { scope.coroutineContext.job.cancelAndJoin() }

    @Test
    fun `signed out, addon updates and restores answer 401 and status says so`() {
        val commands = BridgeCommands(core())
        Files.createDirectories(wow.resolve("_retail_/Interface/AddOns/Tradewright_Data"))

        assertEquals("false", commands.run("""{"command":"status"}""").jsonObject.getValue("signedIn").toString())
        assertEquals(401, commands.refused("""{"command":"updateAddons","installId":"retail"}"""))
        assertEquals(401, commands.refused("""{"command":"writePersonal","installId":"retail","gameVersion":"retail","exportedAt":1,"payload":{}}"""))
        commands.run("""{"command":"clearPersonal"}""")

        commands.run("""{"command":"session","signedIn":true}""")
        assertEquals("true", commands.run("""{"command":"status"}""").jsonObject.getValue("signedIn").toString())
        commands.run("""{"command":"writePersonal","installId":"retail","gameVersion":"retail","exportedAt":1,"payload":{}}""")
        assertTrue(wow.resolve("_retail_/Interface/AddOns/Tradewright_Data/$PERSONAL_FILE").exists())
    }

    @Test
    fun `signed out, no data is downloaded`() {
        val remote = Files.createDirectories(temp.resolve("home/remote/addon-data/v1/retail"))
        Files.write(remote.resolve("community.lua.gz"), gzip("TradewrightData.Load(\"community\", \"retail\", 7, {})"))
        val core = core()

        core.checkUpdates()
        assertFalse(cachedDataFile(config.dataDir, "retail/community").exists())

        core.setSession(true)
        core.checkUpdates()
        assertTrue(cachedDataFile(config.dataDir, "retail/community").exists())
    }

    @Test
    fun `holds SavedVariables changes while signed out and sends the latest per account after sign-in`() {
        val core = core()
        core.start()
        val file = wow.resolve("_retail_/WTF/Account/ACCOUNT#1/SavedVariables/Tradewright.lua")
        // The first refresh registers the folders.
        Thread.sleep(300)

        Files.writeString(file, "TradewrightDB = { a = 1 }\n")
        Thread.sleep(600)
        Files.writeString(file, "TradewrightDB = { a = 2 }\n")
        Thread.sleep(600)
        assertEquals(emptyList(), changes())

        core.setSession(true)
        assertEquals(listOf("retail/ACCOUNT#1"), changes())

        Files.writeString(file, "TradewrightDB = { a = 3 }\n")
        waitUntil { changes().size == 2 }
        core.stop()
    }

    @Test
    fun `sync baselines and the device id survive a restart`() {
        val commands = BridgeCommands(core())
        val deviceId = commands.run("""{"command":"status"}""").jsonObject.getValue("deviceId").jsonPrimitive.content
        commands.run("""{"command":"setSyncBaseline","installId":"retail","account":"ACCOUNT#1","importId":42,"localModifiedAt":1700000000}""")
        assertEquals(400, commands.refused("""{"command":"setSyncBaseline","installId":"retail","account":"NOPE","importId":1,"localModifiedAt":1}"""))

        val restarted = BridgeCommands(core())
        val status = restarted.run("""{"command":"status"}""").jsonObject
        val account = restarted.run("""{"command":"installs"}""").jsonArray[0].jsonObject.getValue("accounts").jsonArray[0].jsonObject

        assertEquals(deviceId, status.getValue("deviceId").jsonPrimitive.content)
        assertTrue(deviceId.length == 36)
        assertTrue(status.getValue("deviceName").jsonPrimitive.content.isNotEmpty())
        assertEquals("""{"importId":42,"localModifiedAt":1700000000}""", account.getValue("baseline").toString())
        assertTrue(account.getValue("savedVariablesModifiedAt").jsonPrimitive.content.toLong() > 0)
        assertEquals("""{"app":"ok","addons":"ok"}""", status.getValue("updateSigning").toString())
    }

    @Test
    fun `notifications are limited to one a minute`() {
        val commands = BridgeCommands(core())
        val notify = """{"command":"notify","title":"Sync conflict","body":"Choose which data to keep"}"""

        assertEquals("true", commands.run(notify).jsonObject.getValue("shown").toString())
        now += 59_000
        assertEquals("false", commands.run(notify).jsonObject.getValue("shown").toString())
        now += 1_000
        assertEquals("true", commands.run(notify).jsonObject.getValue("shown").toString())
        assertEquals(2, ui.notifications.size)
        assertEquals(400, commands.refused("""{"command":"notify","title":"x"}"""))
    }

    private fun changes() =
        events
            .filter { it.getValue("type").jsonPrimitive.content == "savedVariablesChanged" }
            .map { "${it.getValue("installId").jsonPrimitive.content}/${it.getValue("account").jsonPrimitive.content}" }

    private fun waitUntil(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "Timed out" }
            Thread.sleep(20)
        }
    }
}
