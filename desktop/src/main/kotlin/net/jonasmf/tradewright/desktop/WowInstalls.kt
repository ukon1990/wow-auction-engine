package net.jonasmf.tradewright.desktop

import java.nio.file.Files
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

/** One flavour folder of the WoW folder; [id] is its game version (one WoW folder per app). */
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

fun findInstalls(wowFolder: Path): List<WowInstall> =
    Flavour.entries
        .map { WowInstall(it, wowFolder.resolve(it.folder)) }
        .filter { it.path.isDirectory() }

fun parseTocVersion(lines: List<String>): String? =
    lines
        .map { it.trimStart('\uFEFF').trim() }
        .firstOrNull { it.startsWith("## Version:") }
        ?.substringAfter(":")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

fun defaultWowFolders(
    osName: String = System.getProperty("os.name"),
    home: Path = Path.of(System.getProperty("user.home")),
): List<Path> =
    when {
        osName.startsWith("Windows") ->
            listOf("C:\\Program Files (x86)\\World of Warcraft", "C:\\Program Files\\World of Warcraft").map(Path::of)
        osName.startsWith("Mac") -> listOf(Path.of("/Applications/World of Warcraft"))
        // Wine and Lutris prefixes.
        else ->
            listOf("Games/battlenet", ".wine", "Games/world-of-warcraft")
                .map { home.resolve(it).resolve("drive_c/Program Files (x86)/World of Warcraft") }
    }

fun detectWowFolder(candidates: List<Path> = defaultWowFolders()): Path? = candidates.firstOrNull { findInstalls(it).isNotEmpty() }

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
