package net.jonasmf.tradewright.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals

class SavedVariablesWatcherTest {
    @TempDir
    lateinit var temp: Path

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val changes = CopyOnWriteArrayList<AccountRef>()
    private val watcher = SavedVariablesWatcher(scope, debounceMillis = 300) { changes += it }

    @AfterEach
    fun tearDown() {
        watcher.close()
        scope.cancel()
    }

    @Test
    fun `a burst of writes is reported once, after it went quiet, and other files are ignored`() {
        val wow = fakeWowFolder(temp)
        val install = findInstalls(wow).first()
        val dir = install.savedVariablesDir("ACCOUNT#1")
        watcher.watch(listOf(install))
        watcher.start()

        repeat(5) {
            Files.writeString(dir.resolve("Tradewright.lua"), "TradewrightDB = { n = $it }\n")
            Thread.sleep(100)
        }
        Files.writeString(dir.resolve("Other.lua"), "Other = { 1 }\n")
        Thread.sleep(150)
        assertEquals(emptyList(), changes)

        Thread.sleep(500)
        assertEquals(listOf(AccountRef("retail", "ACCOUNT#1")), changes)
    }

    @Test
    fun `watching again adds new accounts and keeps the existing registrations`() {
        val wow = fakeWowFolder(temp)
        val install = findInstalls(wow).first()
        watcher.watch(listOf(install))
        watcher.start()
        val second = Files.createDirectories(install.savedVariablesDir("SECOND"))
        watcher.watch(listOf(install))

        Files.writeString(install.savedVariablesDir("ACCOUNT#1").resolve("Tradewright.lua"), "a")
        Files.writeString(second.resolve("Tradewright_Inventory.lua"), "b")
        Thread.sleep(800)

        assertEquals(setOf(AccountRef("retail", "ACCOUNT#1"), AccountRef("retail", "SECOND")), changes.toSet())
        assertEquals(2, changes.size)
    }
}

class PrivateHomeTest {
    @TempDir
    lateinit var temp: Path

    @Test
    @DisabledOnOs(OS.WINDOWS)
    fun `the app home is readable only by its owner`() {
        val home = temp.resolve("home")
        createPrivateDirectory(home)
        assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(home)))
    }
}
