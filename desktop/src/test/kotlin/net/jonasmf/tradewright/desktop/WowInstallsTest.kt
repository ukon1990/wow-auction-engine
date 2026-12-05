package net.jonasmf.tradewright.desktop

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WowInstallsTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun `finds the flavour folders and their accounts without the SavedVariables folder`() {
        val installs = findInstalls(fakeWowFolder(temp))

        assertEquals(listOf("retail", "forever", "classic"), installs.map { it.id })
        assertEquals(listOf(true, true, false), installs.map { it.flavour.supported })
        assertEquals(listOf("ACCOUNT#1"), installs[0].accounts())
        assertEquals(listOf("CLASSIC"), installs[2].accounts())
    }

    @Test
    fun `sorts accounts by their newest Tradewright SavedVariables, then by name`() {
        val install = findInstalls(fakeWowFolder(temp)).first()
        fun account(
            name: String,
            modifiedAt: Long?,
        ) {
            val dir = Files.createDirectories(install.savedVariablesDir(name))
            if (modifiedAt == null) return
            Files.setLastModifiedTime(Files.writeString(dir.resolve("Tradewright_Inventory.lua"), "x"), FileTime.from(modifiedAt, TimeUnit.SECONDS))
        }
        account("ACCOUNT#1", null)
        Files.delete(install.savedVariablesDir("ACCOUNT#1").resolve("Tradewright.lua"))
        account("OLD", 1_000)
        account("NEW", 2_000)
        account("B_NONE", null)

        assertEquals(listOf("NEW", "OLD", "ACCOUNT#1", "B_NONE"), install.accounts())
        assertEquals(mapOf("NEW" to 2_000L, "OLD" to 1_000L, "ACCOUNT#1" to null, "B_NONE" to null), install.accountsWithModifiedAt())
    }

    @Test
    fun `a folder without flavour folders has no installs`() {
        assertTrue(findInstalls(temp).isEmpty())
        assertTrue(detectWowFolders(listOf(temp, temp.resolve("missing"))).isEmpty())
    }

    @Test
    fun `detects folders once per real path, the last played first, never played last`() {
        fun played(
            file: Path,
            at: Long,
        ) {
            Files.createDirectories(file.parent)
            Files.setLastModifiedTime(Files.writeString(file, "x"), FileTime.from(at, TimeUnit.SECONDS))
        }
        val old = fakeWowFolder(temp.resolve("old"))
        val current = fakeWowFolder(temp.resolve("current"))
        val never = Files.createDirectories(temp.resolve("never/World of Warcraft/_classic_/Interface")).parent.parent
        val otherGame = Files.createDirectories(temp.resolve("Call of Duty/_retail_")).parent
        Files.walk(temp).use { files -> files.filter(Files::isRegularFile).forEach { played(it, 0) } }
        played(old.resolve("_retail_/WTF/Account/ACCOUNT#1/SavedVariables/Tradewright.lua"), 1_000)
        played(current.resolve("_forever_/WTF/Account/FOREVER/SavedVariables/Blizzard_Other.lua"), 3_000)
        played(current.resolve("_retail_/Wow.exe"), 2_000)
        val link = Files.createSymbolicLink(temp.resolve("link"), current)

        val found = detectWowFolders(listOf(never, old, temp.resolve("empty"), otherGame, link, current))

        assertEquals(listOf(current, old, never).map { it.toRealPath().toString() }, found.map { it.path })
        assertEquals(listOf(3_000L, 1_000L, null), found.map { it.lastPlayedAt })
        assertEquals(
            listOf(CandidateInstall("retail", 2_000), CandidateInstall("forever", 3_000), CandidateInstall("classic", null)),
            found[0].installs,
        )
        assertEquals(listOf("classic"), found[2].installs.map { it.gameVersion })
    }

    @Test
    fun `searches mounted drives for WoW folders without hidden, system or linked folders`() {
        val drive = temp.resolve("mnt/drive")
        val wow = Files.createDirectories(drive.resolve("Media/Spill/Battle.net/World of Warcraft/_retail_")).parent
        Files.createDirectories(wow.resolve("_retail_/Deep/_forever_"))
        Files.createDirectories(drive.resolve("\$RECYCLE.BIN/World of Warcraft/_retail_"))
        Files.createDirectories(drive.resolve(".hidden/World of Warcraft/_retail_"))
        Files.createDirectories(drive.resolve("a/b/c/d/e/f/World of Warcraft/_retail_"))
        Files.createSymbolicLink(drive.resolve("Games"), wow.parent)

        assertEquals(listOf(wow), searchWowFolders(listOf(temp.resolve("mnt")), 3_000))
    }

    @Test
    fun `reads the version from the mainline toc and falls back to the plain toc`() {
        val install = findInstalls(fakeWowFolder(temp)).first()
        val addon = Files.createDirectories(install.addOns.resolve("Tradewright"))
        assertNull(install.installedAddonVersion())

        Files.writeString(addon.resolve("Tradewright.toc"), "## Interface: 120105\n## Version: 1.2.0\n")
        assertEquals("1.2.0", install.installedAddonVersion())

        Files.writeString(addon.resolve("Tradewright_Mainline.toc"), "\uFEFF## Title: Tradewright\r\n## Version:  1.3.0 \r\n")
        assertEquals("1.3.0", install.installedAddonVersion())
    }

    @Test
    fun `toc without a version line has none`() {
        assertNull(parseTocVersion(listOf("## Title: X", "## Version:", "Tradewright.lua")))
    }

    @Test
    fun `recognises the game executables on every system`() {
        val windows = listOf("Wow.exe", "C:\\Games\\World of Warcraft\\_retail_\\Wow.exe", "WowT.exe", "WowB.exe", "WowClassic.exe")
        val wine = listOf("Wow", "Z:\\home\\me\\Games\\World of Warcraft\\_retail_\\Wow.exe", "/x/_classic_/WowClassic.exe", "WowT")
        val macos =
            listOf("", " Classic", " Test", " Beta")
                .map { "/Applications/World of Warcraft/_retail_/World of Warcraft$it.app/Contents/MacOS/World of Warcraft$it" }
        (windows + wine + macos).forEach { assertTrue(isGameProcess(it), it) }
        listOf("wowup", "Battle.net.exe", "java", "/usr/bin/Wowza", "/Applications/World of Warcraft/Uninstaller")
            .forEach { assertFalse(isGameProcess(it), it) }
    }

    @Test
    fun `compares versions numerically`() {
        assertTrue(compareVersions("1.10.0", "1.9.2") > 0)
        assertEquals(0, compareVersions("1.3", "1.3.0"))
        assertTrue(compareVersions("0.1.0", "0.2.0") < 0)
    }
}
