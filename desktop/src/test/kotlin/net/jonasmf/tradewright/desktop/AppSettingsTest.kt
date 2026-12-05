package net.jonasmf.tradewright.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The design's settings, the tray status line and automatic addon updates. */
class AppSettingsTest {
    @TempDir
    lateinit var temp: Path

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ui = FakeUi()
    private val events = CopyOnWriteArrayList<JsonObject>()
    private var gameRunning = false

    private val config by lazy { testConfig(temp.resolve("home")) }
    private val wow by lazy { fakeWowFolder(temp) }

    private fun core(): AppCore {
        val store = SettingsStore(config.settingsFile)
        store.update { it.copy(installFolders = allFolders(wow)) }
        return AppCore(config, store, Installation(InstallKind.DEVELOPMENT, Path.of("java")), scope, ui, gameRunning = { gameRunning })
            .also { it.onEvent = events::add }
    }

    private fun BridgeCommands.run(request: String) = Json.parseToJsonElement(handle(request)).jsonObject

    private fun BridgeCommands.refused(request: String) = assertFailsWith<BridgeException> { handle(request) }.code

    @AfterEach
    fun tearDown() = runBlocking { scope.coroutineContext.job.cancelAndJoin() }

    @Test
    fun `moves the old single WoW folder to every game version it holds`() {
        Files.createDirectories(config.settingsFile.parent)
        Files.writeString(config.settingsFile, """{"deviceId":"d","wowFolder":"$wow"}""")

        val settings = SettingsStore(config.settingsFile).current

        assertEquals(allFolders(wow), settings.installFolders)
        assertEquals(null, settings.wowFolder)
        assertEquals(null, SettingsStore(config.settingsFile).current.wowFolder)
    }

    @Test
    fun `new settings have the design's defaults, validate and survive a restart`() {
        val commands = BridgeCommands(core())
        val defaults = commands.run("""{"command":"getSettings"}""")
        assertEquals("true", defaults.getValue("autoUpdateAddons").toString())
        assertEquals("true", defaults.getValue("closeToTray").toString())
        assertEquals("false", defaults.getValue("notifyUpdates").toString())
        assertEquals("en", defaults.getValue("siteLocale").jsonPrimitive.content)
        val hostName = defaults.getValue("deviceName").jsonPrimitive.content
        assertTrue(hostName.isNotEmpty())
        assertEquals("https://tw.example.net/en/app", core().startUrl())

        assertEquals(400, commands.refused("""{"command":"setSettings","deviceName":"   "}"""))
        assertEquals(400, commands.refused("""{"command":"setSettings","deviceName":"${"x".repeat(65)}"}"""))
        assertEquals(400, commands.refused("""{"command":"setSettings","siteLocale":"xx"}"""))
        assertEquals(400, commands.refused("""{"command":"setSettings","closeToTray":"no"}"""))
        commands.run("""{"command":"setSettings","deviceName":"  Gaming PC ","siteLocale":"de","closeToTray":false,"notifyUpdates":true}""")

        val restarted = core()
        val settings = restarted.settings()
        assertEquals("Gaming PC", settings.deviceName)
        assertEquals("Gaming PC", restarted.status().deviceName)
        assertEquals(false, settings.closeToTray)
        assertEquals(true, settings.notifyUpdates)
        assertEquals("https://tw.example.net/de/app", restarted.startUrl())
        assertEquals("http://localhost:4300/en/app", config.copy(startUrlOverride = "http://localhost:4300/en/app").startUrl("de"))
    }

    @Test
    fun `the page sets the tray status line and the tray asks the page to sync`() {
        val core = core()
        BridgeCommands(core).run("""{"command":"trayStatus","text":"In sync · prices 4 min old"}""")
        core.requestSync()

        assertEquals("In sync · prices 4 min old", core.trayStatus)
        assertEquals(listOf("In sync · prices 4 min old"), ui.trayStatuses)
        assertEquals(listOf("syncRequested"), events.map { it.getValue("type").jsonPrimitive.content })
    }

    private val toc get() = wow.resolve("_retail_/Interface/AddOns/Tradewright/Tradewright_Mainline.toc")

    /** Retail has suite 1.0.0 installed; the feed offers a signed 1.3.0. */
    private fun feedWithNewerSuite() {
        Files.createDirectories(toc.parent)
        Files.writeString(toc, "## Version: 1.0.0\n")
        val addons = Files.createDirectories(temp.resolve("home/releases/releases/addons"))
        val zip = Files.write(addons.resolve("Tradewright-1.3.0.zip"), zipOf(mapOf("Tradewright/Tradewright_Mainline.toc" to "## Version: 1.3.0\n")))
        writeSignedManifest(
            addons.resolve("manifest.json"),
            """{"version":"1.3.0","zip":"Tradewright-1.3.0.zip","sha256":"${sha256Hex(zip)}","folders":["Tradewright"]}""",
        )
    }

    private fun addonsUpdated() = events.filter { it.getValue("type").jsonPrimitive.content == "addonsUpdated" }

    @Test
    fun `installs a newer signed suite automatically when signed in and the game is not running`() {
        feedWithNewerSuite()
        val core = core()
        core.setSession(true)
        core.checkUpdates()

        assertEquals("## Version: 1.3.0\n", toc.readText())
        val event = addonsUpdated().single()
        assertEquals("retail", event.getValue("installId").jsonPrimitive.content)
        assertEquals("1.3.0", event.getValue("version").jsonPrimitive.content)
    }

    @Test
    fun `no automatic update while signed out, while the game runs, when turned off or unsigned`() {
        feedWithNewerSuite()
        val core = core()
        core.checkUpdates()
        assertEquals("## Version: 1.0.0\n", toc.readText(), "signed out")

        gameRunning = true
        core.setSession(true)
        core.checkUpdates()
        assertEquals("## Version: 1.0.0\n", toc.readText(), "game running")

        // Every later state forbids an update, so the check that signing in started can run at any point.
        core.updateSettings(core.settings().copy(autoUpdateAddons = false))
        gameRunning = false
        core.checkUpdates()
        assertEquals("## Version: 1.0.0\n", toc.readText(), "turned off")

        Files.delete(temp.resolve("home/releases/releases/addons/manifest.json.sig"))
        core.updateSettings(core.settings().copy(autoUpdateAddons = true))
        core.checkUpdates()
        assertEquals("## Version: 1.0.0\n", toc.readText(), "unsigned manifest")
        assertEquals(emptyList(), addonsUpdated())
    }

    @Test
    fun `notifies once per available version when asked to`() {
        feedWithNewerSuite()
        val core = core()
        core.updateSettings(core.settings().copy(notifyUpdates = true, autoUpdateAddons = false))
        core.checkUpdates()
        core.checkUpdates()

        assertEquals(listOf("Update available" to "The Tradewright addons 1.3.0 is ready to install."), ui.notifications)
    }
}
