package net.jonasmf.tradewright.desktop

import kotlinx.serialization.Serializable
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readLines

enum class Flavour(
    val folder: String,
    val gameVersion: String,
    val supported: Boolean,
) {
    RETAIL("_retail_", "retail", true),
    FOREVER("_forever_", "forever", true),
    CLASSIC("_classic_", "classic", false),
}

/** The four files the website's parser reads, in `WTF/Account/<account>/SavedVariables`. */
val SAVED_VARIABLES_FILES =
    listOf("Tradewright.lua", "Tradewright_AuctionData.lua", "Tradewright_Inventory.lua", "Tradewright_Professions.lua")

const val DATA_ADDON = "Tradewright_Data"

/** One flavour folder of a WoW folder; [id] is its game version (one install per version). */
data class WowInstall(
    val flavour: Flavour,
    val path: Path,
) {
    val id: String get() = flavour.gameVersion
    val gameVersion: String get() = flavour.gameVersion
    val addOns: Path get() = path.resolve("Interface").resolve("AddOns")
    val dataAddon: Path get() = addOns.resolve(DATA_ADDON)

    /** Account names, the newest modified Tradewright SavedVariables first, then by name. */
    fun accounts(): List<String> = accountsWithModifiedAt().keys.toList()

    /** Accounts (ordered like [accounts]) with the newest mtime of their Tradewright files, epoch seconds. */
    fun accountsWithModifiedAt(): Map<String, Long?> =
        path
            .resolve("WTF")
            .resolve("Account")
            .takeIf { it.isDirectory() }
            ?.listDirectoryEntries()
            ?.filter { it.isDirectory() && it.name != "SavedVariables" }
            ?.map { it.name to savedVariablesModifiedAt(it.name) }
            ?.sortedWith(compareByDescending<Pair<String, Long?>> { it.second ?: Long.MIN_VALUE }.thenBy { it.first })
            ?.toMap()
            .orEmpty()

    private fun savedVariablesModifiedAt(account: String): Long? =
        SAVED_VARIABLES_FILES
            .map { savedVariablesDir(account).resolve(it) }
            .filter { Files.isRegularFile(it) }
            .maxOfOrNull { Files.getLastModifiedTime(it).to(TimeUnit.SECONDS) }

    fun savedVariablesDir(account: String): Path =
        path
            .resolve("WTF")
            .resolve("Account")
            .resolve(account)
            .resolve("SavedVariables")

    fun installedAddonVersion(): String? =
        listOf("Tradewright_Mainline.toc", "Tradewright.toc")
            .map { addOns.resolve("Tradewright").resolve(it) }
            .firstOrNull { Files.isRegularFile(it) }
            ?.let { toc -> parseTocVersion(toc.readLines()) }
}

/** The flavour folders of [wowFolder] that are WoW's (other Battle.net games have a `_retail_` too). */
fun findInstalls(wowFolder: Path): List<WowInstall> =
    Flavour.entries
        .map { WowInstall(it, wowFolder.resolve(it.folder)) }
        .filter { install ->
            listOf("WTF", "Interface").any { install.path.resolve(it).isDirectory() } || gameExecutables(install.path).isNotEmpty()
        }

fun parseTocVersion(lines: List<String>): String? =
    lines
        .map { it.trimStart('\uFEFF').trim() }
        .firstOrNull { it.startsWith("## Version:") }
        ?.substringAfter(":")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

/** One flavour of a found WoW folder; [lastPlayedAt] (epoch seconds) is its newest SavedVariables or game executable. */
@Serializable
data class CandidateInstall(
    val gameVersion: String,
    val lastPlayedAt: Long?,
)

/** A WoW folder found on this computer; [lastPlayedAt] is the newest of its [installs]. */
@Serializable
data class WowFolderCandidate(
    val path: String,
    val installs: List<CandidateInstall>,
    val lastPlayedAt: Long?,
)

private val wowFolderNames = listOf("Program Files (x86)/World of Warcraft", "Program Files/World of Warcraft")

/** The usual places; on Linux every Wine, Lutris and Steam (Proton) prefix plus a bounded search of mounted drives. */
fun defaultWowFolders(
    osName: String = System.getProperty("os.name"),
    home: Path = Path.of(System.getProperty("user.home")),
    mountRoots: List<Path> =
        listOf("/mnt", "/media/${home.name}", "/run/media/${home.name}").map(Path::of),
    budgetMillis: Long = 3_000,
): List<Path> =
    when {
        osName.startsWith("Windows") -> wowFolderNames.map { Path.of("C:\\", it) }
        osName.startsWith("Mac") -> listOf(Path.of("/Applications/World of Warcraft"))
        else -> {
            val driveCs =
                listOf(home.resolve(".wine/drive_c")) +
                    children(home.resolve("Games")).map { it.resolve("drive_c") } +
                    children(home.resolve(".local/share/Steam/steamapps/compatdata")).map { it.resolve("pfx/drive_c") }
            driveCs.flatMap { drive -> wowFolderNames.map(drive::resolve) } + searchWowFolders(mountRoots, budgetMillis)
        }
    }

private fun children(dir: Path): List<Path> = runCatching { dir.listDirectoryEntries() }.getOrDefault(emptyList())

private const val MOUNT_SEARCH_DEPTH = 6
private val gameRelatedWords =
    listOf("battle.net", "blizzard", "world of warcraft", "games", "spill", "spel", "jeux", "spiele", "juegos", "program files")
private val skippedFolders = setOf("\$recycle.bin", "system volume information", "node_modules", "windows", "windowsapps", "lost+found")

private fun skipped(name: String): Boolean = name.startsWith(".") || name.startsWith("found.") || name.lowercase() in skippedFolders

private fun gameRelated(name: String): Boolean = name.lowercase().let { lower -> gameRelatedWords.any { it in lower } }

private fun subfolders(dir: Path): List<Path> =
    runCatching { Files.newDirectoryStream(dir).use { entries -> entries.filter { Files.isDirectory(it, LinkOption.NOFOLLOW_LINKS) } } }
        .getOrDefault(emptyList())

/**
 * WoW folders (holding a flavour folder) at most six levels below each drive mounted under [mountRoots]
 * (`/mnt/<drive>`, `/media/<user>/<drive>`, …): breadth-first over folders, never through symbolic links, without
 * hidden and system folders, game-related names first (and everything below them); stops after [budgetMillis].
 */
fun searchWowFolders(
    mountRoots: List<Path>,
    budgetMillis: Long,
): List<Path> {
    val deadline = System.currentTimeMillis() + budgetMillis
    val found = mutableListOf<Path>()
    // A game-related folder and everything below it go first, otherwise breadth-first.
    val preferred = ArrayDeque<Pair<Path, Int>>()
    val rest = ArrayDeque<Pair<Path, Int>>()
    mountRoots.flatMap(::subfolders).forEach { rest += it to 0 }
    while (System.currentTimeMillis() < deadline) {
        val inPreferred = preferred.isNotEmpty()
        val (dir, depth) = preferred.removeFirstOrNull() ?: rest.removeFirstOrNull() ?: break
        val children = subfolders(dir)
        if (children.any { child -> Flavour.entries.any { it.folder == child.name } }) {
            found.add(dir)
            continue
        }
        if (depth >= MOUNT_SEARCH_DEPTH) continue
        children.filterNot { skipped(it.name) }.forEach { child ->
            (if (inPreferred || gameRelated(child.name)) preferred else rest).addLast(child to depth + 1)
        }
    }
    return found
}

/** The [candidates] that hold a flavour folder, once per real path, the last played first (never played last). */
fun detectWowFolders(candidates: List<Path> = defaultWowFolders()): List<WowFolderCandidate> =
    candidates
        .mapNotNull { candidate ->
            val installs = findInstalls(candidate)
            if (installs.isEmpty()) return@mapNotNull null
            val real = runCatching { candidate.toRealPath() }.getOrNull() ?: return@mapNotNull null
            val played = installs.map { CandidateInstall(it.gameVersion, lastPlayedAt(it)) }
            WowFolderCandidate(real.toString(), played, played.mapNotNull { it.lastPlayedAt }.maxOrNull())
        }.distinctBy { it.path }
        .sortedWith(compareByDescending<WowFolderCandidate> { it.lastPlayedAt ?: Long.MIN_VALUE }.thenBy { it.path })

private fun lastPlayedAt(install: WowInstall): Long? {
    val savedVariables =
        children(install.path.resolve("WTF").resolve("Account"))
            .flatMap { account -> matching(account.resolve("SavedVariables"), "*.lua") }
    return (savedVariables + gameExecutables(install.path)).maxOfOrNull { Files.getLastModifiedTime(it).to(TimeUnit.SECONDS) }
}

private fun gameExecutables(flavourFolder: Path) = matching(flavourFolder, "{Wow*.exe,World of Warcraft*.app}")

private fun matching(
    dir: Path,
    glob: String,
): List<Path> = runCatching { Files.newDirectoryStream(dir, glob).use { it.toList() } }.getOrDefault(emptyList())

/** Windows and Wine executables (live, PTR, beta, Classic) and the macOS app executables. */
private val gameProcessNames =
    setOf("wow", "wowt", "wowb", "wowclassic", "wowclassict", "wowclassicb") +
        listOf("", " classic", " test", " beta", " public test").map { "world of warcraft$it" }

fun isGameProcess(executable: String): Boolean =
    executable
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .lowercase()
        .removeSuffix(".exe") in gameProcessNames

/** Under Wine the game's exe is the first argument of the loader, so both are checked. */
fun isGameRunning(): Boolean =
    ProcessHandle.allProcesses().anyMatch { process ->
        val info = process.info()
        val names = listOfNotNull(info.command().orElse(null), info.arguments().orElse(null)?.firstOrNull())
        names.any(::isGameProcess)
    }
