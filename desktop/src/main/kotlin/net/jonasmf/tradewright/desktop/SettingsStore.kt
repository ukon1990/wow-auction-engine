package net.jonasmf.tradewright.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID

@Serializable
data class House(
    val region: String,
    val auctionHouseId: Long,
)

/** What the app knows about one cached data file (key: [dataFileKey]). */
@Serializable
data class DataFileState(
    val etag: String? = null,
    val updatedAt: Long? = null,
    val checkedAt: Long? = null,
)

@Serializable
data class AppSettings(
    /** Two-way sync of the player's own addon data (docs/desktop-app.md, "Two-way sync"). */
    val syncPersonal: Boolean = true,
    val contribute: Boolean = false,
    val startWithSystem: Boolean = false,
    /** Installs a newer signed addon suite into every supported install while the game is not running. */
    val autoUpdateAddons: Boolean = true,
    /** Closing the window hides it to the tray; false quits. */
    val closeToTray: Boolean = true,
    /** A desktop notification once per available addon or app version. */
    val notifyUpdates: Boolean = false,
    /** Shown with this device's uploads; null means the host name. */
    val deviceName: String? = null,
    /** The site's locale; the window starts at `<site>/<siteLocale>/app`. */
    val siteLocale: String = "en",
)

val SITE_LOCALES = setOf("en", "de", "es", "fr", "it", "ko", "pt", "ru", "zh")

/** The state of the last successful sync of one account: the server's import and the local files' mtime. */
@Serializable
data class SyncBaseline(
    val importId: Long,
    val localModifiedAt: Long,
)

@Serializable
data class Settings(
    /** Random, created once; the page sends it with uploads so it recognises this device's own imports. */
    val deviceId: String = "",
    /** Before per-version folders: one WoW folder for all; moved into [installFolders] on load. */
    val wowFolder: String? = null,
    /** Per game version, the WoW folder that holds its flavour folder; only ever set by the user. */
    val installFolders: Map<String, String> = emptyMap(),
    /** Houses to keep current, per install id. */
    val houses: Map<String, List<House>> = emptyMap(),
    val dataFiles: Map<String, DataFileState> = emptyMap(),
    val app: AppSettings = AppSettings(),
    /** Per install id, per account. */
    val syncBaselines: Map<String, Map<String, SyncBaseline>> = emptyMap(),
)

val settingsJson =
    Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

/** `settings.json` in the app home; every change is written at once (temp file, then move). */
class SettingsStore(
    private val file: Path,
) {
    @Volatile
    var current: Settings = load()
        private set

    init {
        if (current.deviceId.isEmpty()) update { it.copy(deviceId = UUID.randomUUID().toString()) }
        current.wowFolder?.let { old ->
            val versions = findInstalls(Path.of(old)).associate { it.gameVersion to old }
            update { it.copy(wowFolder = null, installFolders = versions + it.installFolders) }
        }
    }

    @Synchronized
    fun update(change: (Settings) -> Settings): Settings {
        current = change(current)
        writeAtomically(file, settingsJson.encodeToString(Settings.serializer(), current).toByteArray())
        return current
    }

    private fun load(): Settings =
        runCatching { settingsJson.decodeFromString(Settings.serializer(), Files.readString(file)) }
            .getOrDefault(Settings())
}

/** Writes through a temp file in the same folder and moves it over [target], so readers never see half a file. */
fun writeAtomically(
    target: Path,
    bytes: ByteArray,
) = writeAtomically(target) { Files.write(it, bytes) }

fun writeAtomically(
    target: Path,
    write: (Path) -> Unit,
) {
    Files.createDirectories(target.parent)
    val temp = Files.createTempFile(target.parent, ".${target.fileName}", ".tmp")
    try {
        write(temp)
        Files.move(
            temp,
            target,
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE,
        )
    } finally {
        Files.deleteIfExists(temp)
    }
}
