package net.jonasmf.tradewright.desktop

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@EnabledOnOs(OS.LINUX)
class PortableUpdateTest {
    @TempDir
    lateinit var temp: Path

    /** An app folder whose launcher writes [marker] when started. */
    private fun appFolder(
        dir: Path,
        version: String,
        marker: Path,
    ): Path {
        val launcher = Files.createDirectories(dir.resolve("bin")).resolve("Tradewright")
        Files.writeString(launcher, "#!/bin/sh\necho $version > '$marker'\n")
        Files.setPosixFilePermissions(launcher, PosixFilePermissions.fromString("rwxr-xr-x"))
        Files.writeString(dir.resolve("version.txt"), version)
        return launcher
    }

    @Test
    fun `swaps the pending update in, keeps the old folder once and starts the new launcher`() {
        val marker = temp.resolve("started.txt")
        val launcher = appFolder(temp.resolve("Tradewright"), "old", marker)
        val installation = Installation(InstallKind.LINUX_PORTABLE, launcher)
        appFolder(installation.pendingUpdate, "new", marker)

        assertTrue(applyPendingPortableUpdate(installation, arrayOf(AFTER_UPDATE_ARG, "999999999")))

        assertEquals("new", installation.appDir.resolve("version.txt").readText())
        assertEquals("old", installation.previousVersion.resolve("version.txt").readText())
        assertFalse(installation.pendingUpdate.exists())
        val end = System.currentTimeMillis() + 5_000
        while (!marker.exists() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertEquals("new", marker.readText().trim())

        // The next start removes the old folder and has nothing to swap.
        assertFalse(applyPendingPortableUpdate(installation, emptyArray()))
        assertFalse(installation.previousVersion.exists())
    }

    @Test
    fun `other kinds of install never swap`() {
        val marker = temp.resolve("started.txt")
        val launcher = appFolder(temp.resolve("Tradewright"), "old", marker)
        val installation = Installation(InstallKind.LINUX_DEB, launcher)
        appFolder(installation.pendingUpdate, "new", marker)

        assertFalse(applyPendingPortableUpdate(installation, emptyArray()))
        assertEquals("old", installation.appDir.resolve("version.txt").readText())
    }
}
