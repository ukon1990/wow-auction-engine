package net.jonasmf.tradewright.desktop

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.name

/** How this copy of the app was installed; the key matches `files` in the app manifest. */
enum class InstallKind(
    val manifestKey: String?,
) {
    WINDOWS("windows"),
    MACOS("macos"),
    LINUX_DEB("linux-deb"),
    LINUX_PORTABLE("linux-portable"),

    /** `./gradlew run`: no self-update, no autostart entry. */
    DEVELOPMENT(null),
}

data class Installation(
    val kind: InstallKind,
    /** The native launcher (`<appDir>/bin/Tradewright`, `Tradewright.exe`, `…/MacOS/Tradewright`). */
    val launcher: Path,
) {
    /** The folder `createDistributable` makes (`bin/`, `lib/`); a portable update is swapped in for it. */
    val appDir: Path get() = launcher.parent.parent
    val pendingUpdate: Path get() = appDir.resolveSibling("${appDir.name}.update")
    val previousVersion: Path get() = appDir.resolveSibling("${appDir.name}.old")
}

fun currentInstallation(osName: String = System.getProperty("os.name")): Installation {
    val launcher =
        ProcessHandle
            .current()
            .info()
            .command()
            .map { Path.of(it) }
            .orElse(Path.of("java"))
    val kind =
        when {
            launcher.name.startsWith("java") -> InstallKind.DEVELOPMENT
            osName.startsWith("Windows") -> InstallKind.WINDOWS
            osName.startsWith("Mac") -> InstallKind.MACOS
            // The deb installs under /opt (not writable by the user); the unpacked tar.gz is the user's own folder.
            Files.isWritable(launcher.parent.parent) -> InstallKind.LINUX_PORTABLE
            else -> InstallKind.LINUX_DEB
        }
    return Installation(kind, launcher)
}

const val AFTER_UPDATE_ARG = "--after-update"

/**
 * Portable Linux copies: swaps a downloaded update (`<appDir>.update`) in at start and starts the new launcher;
 * returns true when this process should exit. The process that downloaded it passes its pid so the swap waits for
 * it to quit.
 */
@OptIn(ExperimentalPathApi::class)
fun applyPendingPortableUpdate(
    installation: Installation,
    args: Array<String>,
): Boolean {
    if (installation.kind != InstallKind.LINUX_PORTABLE) return false
    installation.previousVersion.deleteRecursively()
    if (!installation.pendingUpdate.exists()) return false
    args
        .indexOf(AFTER_UPDATE_ARG)
        .takeIf { it >= 0 }
        ?.let { args.getOrNull(it + 1)?.toLongOrNull() }
        ?.let { pid ->
            ProcessHandle.of(pid).ifPresent { runCatching { it.onExit().get(30, TimeUnit.SECONDS) } }
        }
    Files.move(installation.appDir, installation.previousVersion)
    Files.move(installation.pendingUpdate, installation.appDir)
    ProcessBuilder(installation.launcher.toString()).start()
    return true
}
