package net.jonasmf.tradewright.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BridgeCommandsTest {
    @TempDir
    lateinit var temp: Path

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ui = FakeUi()
    private lateinit var commands: BridgeCommands
    private var candidates = emptyList<Path>()

    @BeforeEach
    fun setUp() {
        val config = testConfig(temp.resolve("home"))
        val store = SettingsStore(config.settingsFile)
        store.update { it.copy(installFolders = allFolders(fakeWowFolder(temp))) }
        val installation = Installation(InstallKind.DEVELOPMENT, Path.of("java"))
        val core = AppCore(config, store, installation, scope, ui, gameRunning = { false }, wowFolderCandidates = { candidates })
        commands = BridgeCommands(core)
    }

    @AfterEach
    fun tearDown() = runBlocking { scope.coroutineContext.job.cancelAndJoin() }

    private fun run(request: String) = Json.parseToJsonElement(commands.handle(request))

    private fun refused(request: String) = assertFailsWith<BridgeException> { commands.handle(request) }.code

    @Test
    fun `lists installs with accounts and support`() {
        val installs = run("""{"command":"installs"}""").jsonArray.map { it.jsonObject }

        assertEquals(listOf("retail", "forever", "classic"), installs.map { it.getValue("id").jsonPrimitive.content })
        val account = installs[0].getValue("accounts").jsonArray.single().jsonObject
        assertEquals("ACCOUNT#1", account.getValue("name").jsonPrimitive.content)
        assertEquals("null", account.getValue("baseline").toString())
        assertEquals("false", installs[2].getValue("supported").jsonPrimitive.content)
    }

    @Test
    fun `rejects malformed requests and unknown commands`() {
        assertEquals(400, refused("status"))
        assertEquals(400, refused("""["status"]"""))
        assertEquals(400, refused("""{"command":1}"""))
        assertEquals(404, refused("""{"command":"rm -rf"}"""))
    }

    @Test
    fun `validates install, account and houses`() {
        run("""{"command":"session","signedIn":true}""")
        assertEquals(400, refused("""{"command":"readSavedVariables","installId":"ptr","account":"ACCOUNT#1"}"""))
        assertEquals(400, refused("""{"command":"readSavedVariables","installId":"classic","account":"CLASSIC"}"""))
        assertEquals(400, refused("""{"command":"readSavedVariables","installId":"retail","account":"../../.."}"""))
        assertEquals(400, refused("""{"command":"readSavedVariables","installId":"retail","account":"SavedVariables"}"""))
        assertEquals(400, refused("""{"command":"setHouses","installId":"retail","houses":[{"region":"cn","auctionHouseId":1}]}"""))
        assertEquals(400, refused("""{"command":"setHouses","installId":"retail","houses":[{"region":"eu","auctionHouseId":"1"}]}"""))
        assertEquals(400, refused("""{"command":"setHouses","installId":"retail","houses":{}}"""))
        assertEquals(400, refused("""{"command":"writePersonal","installId":"retail","gameVersion":"forever","exportedAt":1,"payload":{}}"""))
        assertEquals(400, refused("""{"command":"writePersonal","installId":"retail","gameVersion":"retail","exportedAt":1,"payload":[]}"""))
        assertEquals(409, refused("""{"command":"writePersonal","installId":"retail","gameVersion":"retail","exportedAt":1,"payload":{}}"""))
        assertEquals(400, refused("""{"command":"setSettings","syncPersonal":"yes"}"""))
        assertEquals(400, refused("""{"command":"session"}"""))
        assertEquals(400, refused("""{"command":"setSyncBaseline","installId":"retail","account":"ACCOUNT#1","importId":"7","localModifiedAt":1}"""))
    }

    @Test
    fun `saves only detected folders, per game version, for versions they hold`() {
        val both = fakeWowFolder(temp.resolve("both"))
        val retailOnly = Files.createDirectories(temp.resolve("other/World of Warcraft/_retail_/WTF")).parent.parent
        assertEquals(400, refused("""{"command":"setWowFolders","folders":{"retail":"$both"}}"""))
        candidates = listOf(both, retailOnly, temp.resolve("missing"))

        val detected = run("""{"command":"detectWowFolders"}""").jsonArray.map { it.jsonObject.getValue("path").jsonPrimitive.content }
        assertEquals(setOf(both.toRealPath().toString(), retailOnly.toRealPath().toString()), detected.toSet())
        assertEquals(400, refused("""{"command":"setWowFolders","folders":{"forever":"${retailOnly.toRealPath()}"}}"""))
        assertEquals(400, refused("""{"command":"setWowFolders","folders":{"retail":"${temp.toRealPath()}"}}"""))
        assertEquals(400, refused("""{"command":"setWowFolders","folders":{"ptr":"${both.toRealPath()}"}}"""))
        assertEquals(400, refused("""{"command":"setWowFolders","folders":{}}"""))

        val installs =
            run("""{"command":"setWowFolders","folders":{"retail":"${retailOnly.toRealPath()}","forever":"${both.toRealPath()}"}}""")
                .jsonArray
                .map { it.jsonObject }
        assertEquals(listOf("retail", "forever"), installs.map { it.getValue("id").jsonPrimitive.content })
        assertEquals(retailOnly.toRealPath().resolve("_retail_").toString(), installs[0].getValue("path").jsonPrimitive.content)
        val folders = run("""{"command":"status"}""").jsonObject.getValue("wowFolders").jsonObject
        assertEquals(both.toRealPath().toString(), folders.getValue("forever").jsonPrimitive.content)
        assertEquals(400, refused("""{"command":"chooseWowFolder","gameVersion":"ptr"}"""))
    }

    @Test
    fun `reads only the Tradewright SavedVariables of an account`() {
        val files = run("""{"command":"readSavedVariables","installId":"retail","account":"ACCOUNT#1"}""").jsonArray
        val file = files.single().jsonObject

        assertEquals("Tradewright.lua", file.getValue("name").jsonPrimitive.content)
        assertEquals("19", file.getValue("size").jsonPrimitive.content)
        assertEquals("TradewrightDB = {}\n", file.getValue("text").jsonPrimitive.content)
    }

    @Test
    fun `saves settings partially and asks before turning a power on`() {
        run("""{"command":"setSettings","syncPersonal":false}""")
        assertEquals(emptyList(), ui.confirmations)

        ui.agree = false
        assertEquals(409, refused("""{"command":"setSettings","contribute":true}"""))
        assertEquals(409, refused("""{"command":"setSettings","syncPersonal":true}"""))
        ui.agree = true
        run("""{"command":"setSettings","contribute":true}""")
        val settings = run("""{"command":"getSettings"}""").jsonObject

        assertEquals(3, ui.confirmations.size)
        assertEquals("false", settings.getValue("syncPersonal").jsonPrimitive.content)
        assertEquals("true", settings.getValue("contribute").jsonPrimitive.content)
        assertEquals("false", settings.getValue("startWithSystem").jsonPrimitive.content)
    }

    @Test
    fun `refuses an app update without a newer signed manifest`() {
        assertEquals(409, refused("""{"command":"installAppUpdate"}"""))
        assertEquals(emptyList(), ui.confirmations)
    }

    @Test
    fun `only the exact site origin is allowed`() {
        val origin = "https://tw.example.net"
        assertTrue(isAllowedUrl("https://tw.example.net/en/app", origin))
        assertFalse(isAllowedUrl("http://tw.example.net/en/app", origin))
        assertFalse(isAllowedUrl("https://tw.example.net.evil.com/", origin))
        assertFalse(isAllowedUrl("https://tw.example.net:8443/", origin))
        assertFalse(isAllowedUrl("https://evil.com/?https://tw.example.net", origin))
        assertFalse(isAllowedUrl(null, origin))
        assertFalse(isAllowedUrl("not a url", origin))
    }

    @Test
    fun `the window navigates only to the site and the Cognito hosted UI`() {
        val origin = "https://tw.example.net"
        val auth = "tradewright.auth.eu-west-1.amazoncognito.com"
        fun allowed(url: String?) = isNavigationAllowed(url, origin, auth)
        assertTrue(allowed("https://tw.example.net/auth/callback?code=1"))
        assertTrue(allowed("https://tradewright.auth.eu-west-1.amazoncognito.com/login"))
        assertFalse(allowed("https://attacker.auth.eu-west-1.amazoncognito.com/login"))
        assertFalse(allowed("https://login.amazoncognito.com/"))
        assertFalse(allowed("http://tradewright.auth.eu-west-1.amazoncognito.com/login"))
        assertFalse(allowed("https://tradewright.auth.eu-west-1.amazoncognito.com:8443/login"))
        assertFalse(allowed("https://tradewright.auth.eu-west-1.amazoncognito.com.evil.com/"))
        assertFalse(allowed("https://www.wowhead.com/item=1"))
        assertFalse(allowed("file:///etc/passwd"))
        assertFalse(allowed(null))
    }
}
