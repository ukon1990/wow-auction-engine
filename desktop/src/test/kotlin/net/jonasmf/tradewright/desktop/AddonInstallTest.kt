package net.jonasmf.tradewright.desktop

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AddonInstallTest {
    @TempDir
    lateinit var temp: Path

    private val folders = listOf("Tradewright", "Tradewright_Data")

    private fun addOnsWithOldSuite(): Path {
        val addOns = Files.createDirectories(temp.resolve("AddOns"))
        Files.createDirectories(addOns.resolve("Tradewright/old"))
        Files.writeString(addOns.resolve("Tradewright/old/Gone.lua"), "old")
        Files.createDirectories(addOns.resolve("Tradewright_Data"))
        Files.writeString(addOns.resolve("Tradewright_Data/Data_Market.lua"), "market from the app")
        Files.writeString(addOns.resolve("Tradewright_Data/Old.lua"), "old")
        Files.createDirectories(addOns.resolve("AuctionHelper_UI"))
        Files.createDirectories(addOns.resolve("OtherAddon"))
        return addOns
    }

    private fun zip(entries: Map<String, String>): Path = Files.write(temp.resolve("suite.zip"), zipOf(entries))

    @Test
    fun `replaces the manifest folders, keeps the data files and removes retired folders`() {
        val addOns = addOnsWithOldSuite()
        val suite =
            zip(
                mapOf(
                    "Tradewright/Tradewright_Mainline.toc" to "## Version: 1.3.0\n",
                    "Tradewright_Data/Tradewright_Data.toc" to "## Version: 1.3.0\n",
                    "Tradewright_Data/Data_Market.lua" to "",
                    "Tradewright_Data/Data_Personal.lua" to "",
                    "__MACOSX/junk" to "x",
                ),
            )

        installAddonZip(suite, addOns, folders)

        assertEquals("## Version: 1.3.0\n", addOns.resolve("Tradewright/Tradewright_Mainline.toc").readText())
        assertFalse(addOns.resolve("Tradewright/old").exists())
        assertEquals("market from the app", addOns.resolve("Tradewright_Data/Data_Market.lua").readText())
        assertEquals("", addOns.resolve("Tradewright_Data/Data_Personal.lua").readText())
        assertFalse(addOns.resolve("Tradewright_Data/Old.lua").exists())
        assertFalse(addOns.resolve("AuctionHelper_UI").exists())
        assertFalse(addOns.resolve("__MACOSX").exists())
        assertEquals(listOf("OtherAddon", "Tradewright", "Tradewright_Data"), addOns.listDirectoryEntries().map { it.name }.sorted())
    }

    @Test
    fun `first install into an empty AddOns folder`() {
        val addOns = temp.resolve("fresh/AddOns")
        installAddonZip(zip(mapOf("Tradewright/a.lua" to "a", "Tradewright_Data/b.lua" to "b")), addOns, folders)

        assertTrue(addOns.resolve("Tradewright/a.lua").exists())
        assertTrue(addOns.resolve("Tradewright_Data/b.lua").exists())
    }

    @Test
    fun `rejects zip slip and leaves the installed suite alone`() {
        val addOns = addOnsWithOldSuite()
        val evil = zip(mapOf("Tradewright/ok.lua" to "x", "Tradewright/../../evil.lua" to "x"))

        assertFailsWith<IOException> { installAddonZip(evil, addOns, folders) }

        assertFalse(temp.resolve("evil.lua").exists())
        assertTrue(addOns.resolve("Tradewright/old/Gone.lua").exists())
        assertEquals(listOf("AuctionHelper_UI", "OtherAddon", "Tradewright", "Tradewright_Data"), addOns.listDirectoryEntries().map { it.name }.sorted())
    }

    @Test
    fun `rejects absolute entries and a zip that lacks a folder`() {
        val addOns = addOnsWithOldSuite()
        assertFailsWith<IOException> { installAddonZip(zip(mapOf("/tmp/evil.lua" to "x")), addOns, folders) }
        assertFailsWith<IOException> { installAddonZip(zip(mapOf("Tradewright/a.lua" to "a")), addOns, folders) }
        assertTrue(addOns.resolve("Tradewright/old/Gone.lua").exists())
    }

    @Test
    @DisabledOnOs(OS.WINDOWS, disabledReason = "Symbolic links need extra rights on Windows")
    fun `replaces a symlinked addon folder by removing only the link`() {
        val addOns = Files.createDirectories(temp.resolve("AddOns"))
        val checkout = Files.createDirectories(temp.resolve("checkout/Tradewright"))
        Files.writeString(checkout.resolve("Core.lua"), "dev code")
        Files.createSymbolicLink(addOns.resolve("Tradewright"), checkout)
        Files.createSymbolicLink(addOns.resolve("AuctionHelper"), checkout)

        installAddonZip(zip(mapOf("Tradewright/a.lua" to "a", "Tradewright_Data/b.lua" to "b")), addOns, folders)

        assertEquals("dev code", checkout.resolve("Core.lua").readText())
        assertFalse(Files.isSymbolicLink(addOns.resolve("Tradewright")))
        assertTrue(addOns.resolve("Tradewright/a.lua").exists())
        assertFalse(Files.exists(addOns.resolve("AuctionHelper"), LinkOption.NOFOLLOW_LINKS))
    }

    @Test
    fun `rolls back the swapped folders when a later one fails`() {
        val addOns = addOnsWithOldSuite()
        val failing: (Path, Path) -> Unit = { from, to ->
            if (from.startsWith(addOns.resolve("Tradewright_Data"))) throw IOException("disk full")
            Files.move(from, to)
        }

        assertFailsWith<IOException> { installAddonZip(zip(suite), addOns, folders, failing) }

        assertTrue(addOns.resolve("Tradewright/old/Gone.lua").exists())
        assertEquals("market from the app", addOns.resolve("Tradewright_Data/Data_Market.lua").readText())
        assertEquals(listOf("AuctionHelper_UI", "OtherAddon", "Tradewright", "Tradewright_Data"), addOns.listDirectoryEntries().map { it.name }.sorted())
    }

    @Test
    fun `keeps the backup when an old folder cannot be moved back`() {
        val addOns = addOnsWithOldSuite()
        val failing: (Path, Path) -> Unit = { from, to ->
            if (from.fileName.toString() == "Tradewright_Data" && !from.startsWith(addOns.resolve("Tradewright_Data"))) {
                throw IOException("locked")
            }
            if (from.parent.fileName.toString().startsWith(".tradewright-old-")) throw IOException("cannot restore")
            Files.move(from, to)
        }

        val error = assertFailsWith<IOException> { installAddonZip(zip(suite), addOns, folders, failing) }

        val backup = addOns.listDirectoryEntries(".tradewright-old-*").single()
        assertTrue(error.message!!.contains(backup.toString()))
        assertTrue(backup.resolve("Tradewright/old/Gone.lua").exists())
        assertTrue(backup.resolve("Tradewright_Data/Data_Market.lua").exists())
    }

    private val suite = mapOf("Tradewright/a.lua" to "a", "Tradewright_Data/b.lua" to "b")

    @Test
    fun `rejects folder names that could leave the AddOns folder`() {
        assertFailsWith<IllegalArgumentException> { installAddonZip(zip(mapOf("a/b" to "")), temp, listOf("..")) }
    }
}
