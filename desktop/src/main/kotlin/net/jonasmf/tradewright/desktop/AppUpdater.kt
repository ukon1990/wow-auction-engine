package net.jonasmf.tradewright.desktop

import kotlinx.serialization.Serializable
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

@Serializable
data class AppFile(
    val url: String,
    val sha256: String,
)

@Serializable
data class AppManifest(
    val version: String,
    val publishedAt: String? = null,
    val files: Map<String, AppFile> = emptyMap(),
)

/** The app's own update feed, `releases/desktop/manifest.json`. */
class AppUpdater(
    private val config: AppConfig,
    private val downloader: Downloader,
    private val installation: Installation,
) {
    private val manifestUri = config.releasesBase.resolve("releases/desktop/manifest.json")

    @Volatile
    var latest: AppManifest? = null
        private set

    val updateAvailable: Boolean
        get() = latest?.let { compareVersions(it.version, config.appVersion) > 0 } == true

    fun check(): AppManifest =
        downloader.fetchSignedJson(manifestUri, AppManifest.serializer(), config.appReleaseKey).also { latest = it }

    /** The newer version this system can install; 409/404 when there is none. */
    fun installable(): AppManifest {
        val key = installation.kind.manifestKey ?: throw BridgeException(409, "Self-update is off in development")
        val manifest = check()
        if (compareVersions(manifest.version, config.appVersion) <= 0) throw BridgeException(409, "No newer version")
        if (key !in manifest.files) throw BridgeException(404, "No update for this system")
        return manifest
    }

    /** Downloads and verifies the installer of [manifest] and starts it; the caller quits the app afterwards. */
    fun install(manifest: AppManifest) {
        val file = installation.kind.manifestKey?.let(manifest.files::get) ?: throw BridgeException(404, "No update for this system")
        val source = manifestUri.resolve(file.url)
        val fileName = Path.of(source.path).name
        val target = config.home.resolve("updates").resolve(fileName)
        downloader.download(source, target)
        verifySha256(target, file.sha256)
        when (installation.kind) {
            InstallKind.WINDOWS -> {
                verifyInstallerSigner(target, installation.launcher)
                start("msiexec", "/i", target.toString())
            }
            InstallKind.MACOS -> start("open", target.toString())
            InstallKind.LINUX_DEB -> start("xdg-open", target.toString())
            InstallKind.LINUX_PORTABLE -> stagePortableUpdate(target)
            InstallKind.DEVELOPMENT -> Unit
        }
    }

    /** Unpacks the tar.gz next to the app; the next start swaps it in (see [applyPendingPortableUpdate]). */
    @OptIn(ExperimentalPathApi::class)
    private fun stagePortableUpdate(archive: Path) {
        // Next to the app, so the result moves into place on the same file system.
        val unpacked = Files.createTempDirectory(installation.appDir.parent, ".tradewright-update-")
        try {
            val tar = ProcessBuilder("tar", "-xzf", archive.toString(), "-C", unpacked.toString()).inheritIO().start()
            if (tar.waitFor() != 0) throw IOException("Could not unpack ${archive.name}")
            val appDir =
                listOf(unpacked).plus(unpacked.listDirectoryEntries()).firstOrNull { it.resolve("bin").isDirectory() }
                    ?: throw IOException("${archive.name} holds no app folder")
            installation.pendingUpdate.deleteRecursively()
            Files.move(appDir, installation.pendingUpdate)
        } finally {
            unpacked.deleteRecursively()
        }
        start(installation.launcher.toString(), AFTER_UPDATE_ARG, ProcessHandle.current().pid().toString())
    }

    private fun start(vararg command: String) {
        ProcessBuilder(*command).start()
    }
}
