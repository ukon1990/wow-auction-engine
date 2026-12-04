package net.jonasmf.tradewright.desktop

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.logging.Logger
import java.util.zip.ZipInputStream
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

@Serializable
data class AddonManifest(
    val version: String,
    val publishedAt: String? = null,
    val zip: String,
    val sha256: String,
    val folders: List<String>,
    @SerialName("interface") val gameInterfaces: Map<String, List<Long>> = emptyMap(),
)

private val addonFolderName = Regex("[A-Za-z0-9_]+")
private val dataFileName = Regex("Data_[A-Za-z0-9_]+\\.lua")
private val log = Logger.getLogger("AddonUpdater")

/** A failed install whose rollback could not move every old folder back; the backup folder is kept. */
private class RollbackIncomplete(
    cause: IOException,
    backup: Path,
) : IOException("${cause.message}; the previous addon folders are kept in $backup", cause)

/** Installs and updates the addon suite from `releases/addons/manifest.json`. */
class AddonUpdater(
    private val config: AppConfig,
    private val downloader: Downloader,
    private val gameRunning: () -> Boolean = ::isGameRunning,
) {
    private val manifestUri = config.releasesBase.resolve("releases/addons/manifest.json")

    @Volatile
    var latest: AddonManifest? = null
        private set

    fun checkLatest(): AddonManifest =
        downloader.fetchSignedJson(manifestUri, AddonManifest.serializer(), config.addonReleaseKey).also { latest = it }

    /** Installs the latest suite into [install]; returns the installed version. */
    fun update(install: WowInstall): String {
        if (gameRunning()) throw BridgeException(409, "World of Warcraft is running")
        val manifest = checkLatest()
        val installed = install.installedAddonVersion()
        // An old (validly signed) manifest must not downgrade; the same version reinstalls (repair).
        if (installed != null && compareVersions(manifest.version, installed) < 0) {
            throw BridgeException(409, "The manifest has an older version than the installed $installed")
        }
        Files.createDirectories(config.tempDir)
        val zip = Files.createTempFile(config.tempDir, "addon-", ".zip")
        try {
            downloader.download(manifestUri.resolve(manifest.zip), zip)
            verifySha256(zip, manifest.sha256)
            installAddonZip(zip, install.addOns, manifest.folders)
        } finally {
            Files.deleteIfExists(zip)
        }
        return manifest.version
    }
}

/**
 * Replaces exactly [folders] in [addOns] with the zip's copies (unpacked next to them first, then swapped, rolled
 * back on failure), keeps `Tradewright_Data/Data_*.lua` and removes retired `AuctionHelper*` folders. Deleting never
 * follows symbolic links: a linked addon folder (a developer's checkout) loses only the link.
 */
@OptIn(ExperimentalPathApi::class)
fun installAddonZip(
    zip: Path,
    addOns: Path,
    folders: List<String>,
    move: (Path, Path) -> Unit = { from, to -> Files.move(from, to) },
) {
    require(folders.isNotEmpty() && folders.all(addonFolderName::matches)) { "Invalid folder list in the manifest" }
    Files.createDirectories(addOns)
    val staging = Files.createTempDirectory(addOns, ".tradewright-new-")
    val backup = Files.createTempDirectory(addOns, ".tradewright-old-")
    var keepBackup = false
    try {
        extractZip(zip, staging, folders.toSet())
        folders.forEach { if (!staging.resolve(it).isDirectory()) throw IOException("The zip lacks $it") }
        if (DATA_ADDON in folders) keepDataFiles(addOns.resolve(DATA_ADDON), staging.resolve(DATA_ADDON))
        swapFolders(addOns, staging, backup, folders, move)
        addOns.listDirectoryEntries("AuctionHelper*").forEach { it.deleteRecursively() }
    } catch (e: RollbackIncomplete) {
        keepBackup = true
        log.severe(e.message)
        throw e
    } finally {
        staging.deleteRecursively()
        if (!keepBackup) backup.deleteRecursively()
    }
}

/** Unpacks the entries under [folders]; an entry that would land outside [target] (zip slip) fails the install. */
fun extractZip(
    zip: Path,
    target: Path,
    folders: Set<String>,
) {
    val root = target.toAbsolutePath().normalize()
    ZipInputStream(Files.newInputStream(zip)).use { input ->
        generateSequence { input.nextEntry }.forEach { entry ->
            val destination = root.resolve(entry.name).normalize()
            if (!destination.startsWith(root) || destination == root) throw IOException("Unsafe zip entry ${entry.name}")
            val topFolder = root.relativize(destination).getName(0).name
            when {
                topFolder !in folders -> Unit
                entry.isDirectory -> Files.createDirectories(destination)
                else -> {
                    Files.createDirectories(destination.parent)
                    Files.copy(input, destination, StandardCopyOption.REPLACE_EXISTING)
                }
            }
        }
    }
}

private fun keepDataFiles(
    current: Path,
    staged: Path,
) {
    if (!current.isDirectory()) return
    current
        .listDirectoryEntries()
        .filter { dataFileName.matches(it.name) }
        .forEach { Files.copy(it, staged.resolve(it.name), StandardCopyOption.REPLACE_EXISTING) }
}

@OptIn(ExperimentalPathApi::class)
private fun swapFolders(
    addOns: Path,
    staging: Path,
    backup: Path,
    folders: List<String>,
    move: (Path, Path) -> Unit,
) {
    val moved = mutableListOf<String>()
    try {
        folders.forEach { folder ->
            val live = addOns.resolve(folder)
            // A symbolic link moves as the link itself.
            if (live.exists(LinkOption.NOFOLLOW_LINKS)) move(live, backup.resolve(folder))
            move(staging.resolve(folder), live)
            moved += folder
        }
    } catch (e: IOException) {
        // Every folder is tried, even after one fails.
        val restored =
            folders.map { folder ->
                runCatching {
                    if (folder in moved) addOns.resolve(folder).deleteRecursively()
                    val old = backup.resolve(folder)
                    if (old.exists(LinkOption.NOFOLLOW_LINKS)) move(old, addOns.resolve(folder))
                }.isSuccess
            }.all { it }
        throw if (restored) e else RollbackIncomplete(e, backup)
    }
}
