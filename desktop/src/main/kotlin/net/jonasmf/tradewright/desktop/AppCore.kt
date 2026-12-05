package net.jonasmf.tradewright.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.InetAddress
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger
import kotlin.io.path.isDirectory
import kotlin.io.path.name
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Serializable
data class AddonInfo(
    val installedVersion: String?,
    val latestVersion: String?,
    val dataAddon: Boolean,
)

@Serializable
data class AccountInfo(
    val name: String,
    /** Newest mtime of the account's Tradewright SavedVariables, epoch seconds. */
    val savedVariablesModifiedAt: Long?,
    val baseline: SyncBaseline?,
)

/** `id` equals `gameVersion` today (one install per game version); commands take the `id`. */
@Serializable
data class InstallInfo(
    val id: String,
    val gameVersion: String,
    val path: String,
    val supported: Boolean,
    val gameRunning: Boolean,
    val accounts: List<AccountInfo>,
    val addon: AddonInfo,
)

@Serializable
data class StatusInfo(
    val appVersion: String,
    val os: String,
    /** The chosen WoW folder per game version. */
    val wowFolders: Map<String, String>,
    val updateAvailable: Boolean,
    val latestAppVersion: String?,
    val updateSigning: UpdateSigning,
    val signedIn: Boolean,
    val deviceId: String,
    val deviceName: String,
)

/** Per feed `ok`, or `missing` while the build has no signing key for it (its updates are refused). */
@Serializable
data class UpdateSigning(
    val app: String,
    val addons: String,
)

@Serializable
data class SavedVariablesFile(
    val name: String,
    val size: Long,
    val text: String,
)

/** What the core needs from the window: native dialogs and notifications. */
interface DesktopUi {
    fun pickFolder(): Path?

    /** A native yes/no dialog; true when the user agreed. */
    fun confirm(message: String): Boolean

    fun notify(
        title: String,
        body: String,
    )

    fun sessionChanged(signedIn: Boolean) = Unit

    /** The page's one-line summary for the tray menu's status line. */
    fun trayStatusChanged(text: String) = Unit
}

private val log = Logger.getLogger("AppCore")

private const val NOTIFY_INTERVAL_MILLIS = 60_000L

/** Everything the bridge commands act on; the CEF side only forwards requests and events. */
class AppCore(
    val config: AppConfig,
    private val store: SettingsStore,
    private val installation: Installation,
    private val scope: CoroutineScope,
    private val ui: DesktopUi,
    private val downloader: Downloader = Downloader(),
    private val gameRunning: () -> Boolean = ::isGameRunning,
    private val clock: () -> Long = System::currentTimeMillis,
    private val wowFolderCandidates: () -> List<Path> = { defaultWowFolders() },
    savedVariablesDebounceMillis: Long = 5_000,
) {
    var onEvent: (JsonObject) -> Unit = {}
    var onQuit: () -> Unit = {}

    private val addonUpdater = AddonUpdater(config, downloader, gameRunning)
    private val dataUpdater = DataUpdater(config, store, downloader)
    private val appUpdater = AppUpdater(config, downloader, installation)
    private val watcher = SavedVariablesWatcher(scope, savedVariablesDebounceMillis, ::savedVariablesChanged)
    private val announced = ConcurrentHashMap.newKeySet<String>()

    /** Serialises everything that writes into `Tradewright_Data` or swaps addon folders. */
    private val dataFilesLock = Any()

    /** Changes seen while signed out, sent (one per account) after sign-in. */
    private val heldChanges = LinkedHashSet<AccountRef>()

    private var lastNotifiedAt: Long? = null

    /** What the site last reported; every launch starts signed out (never persisted). */
    @Volatile
    var signedIn = false
        private set

    /** The tray menu's status line as the page last set it (`trayStatus`). */
    @Volatile
    var trayStatus = ""
        private set

    /** The last [detectWowFolders] answer: the only paths [setWowFolders] accepts. */
    @Volatile
    private var detected: List<WowFolderCandidate> = emptyList()

    /** One install per game version the user chose a folder for. */
    fun installs(): List<WowInstall> {
        val folders = store.current.installFolders
        return Flavour.entries.mapNotNull { flavour ->
            folders[flavour.gameVersion]
                ?.let { WowInstall(flavour, Path.of(it).resolve(flavour.folder)) }
                ?.takeIf { it.path.isDirectory() }
        }
    }

    fun start() {
        watcher.start()
        scope.launch(Dispatchers.IO) {
            while (true) {
                runCatching { refreshData() }.onFailure { log.warning("Data refresh: ${it.message}") }
                // Until the next house update the index announces (at least 1, at most 30 minutes); 5 when signed out.
                val wait = dataUpdater.nextCheckAt - Instant.now().epochSecond
                delay(if (signedIn && wait > 0) wait.seconds else 5.minutes)
            }
        }
        scope.launch(Dispatchers.IO) {
            while (true) {
                runCatching { checkAppAndAddon() }.onFailure { log.warning("Update check: ${it.message}") }
                delay(6.hours)
            }
        }
    }

    fun stop() = watcher.close()

    fun status() =
        StatusInfo(
            appVersion = config.appVersion,
            os = System.getProperty("os.name"),
            wowFolders = store.current.installFolders,
            updateAvailable = appUpdater.updateAvailable,
            latestAppVersion = appUpdater.latest?.version,
            updateSigning =
                UpdateSigning(
                    app = if (config.appReleaseKey == null) "missing" else "ok",
                    addons = if (config.addonReleaseKey == null) "missing" else "ok",
                ),
            signedIn = signedIn,
            deviceId = store.current.deviceId,
            deviceName = settings().deviceName ?: hostName(),
        )

    /** Where the window starts: `<site>/<siteLocale>/app`. */
    fun startUrl(): String = config.startUrl(settings().siteLocale)

    fun setTrayStatus(text: String) {
        trayStatus = text
        ui.trayStatusChanged(text)
    }

    /** The tray's "Sync now": the page runs its sync check. */
    fun requestSync() = emit("syncRequested")

    /** The site reports its session; signing in sends the held changes and refreshes the data at once. */
    fun setSession(signedIn: Boolean) {
        val changed = synchronized(heldChanges) { (this.signedIn != signedIn).also { this.signedIn = signedIn } }
        if (!changed) return
        ui.sessionChanged(signedIn)
        if (!signedIn) return
        synchronized(heldChanges) { heldChanges.toList().also { heldChanges.clear() } }.forEach(::emitChange)
        scope.launch(Dispatchers.IO) {
            runCatching { refreshData() }
            runCatching { checkAppAndAddon() }
        }
    }

    fun installInfos(): List<InstallInfo> {
        val running = gameRunning()
        val baselines = store.current.syncBaselines
        return installs().map { install ->
            InstallInfo(
                id = install.id,
                gameVersion = install.gameVersion,
                path = install.path.toString(),
                supported = install.flavour.supported,
                gameRunning = running,
                accounts =
                    install.accountsWithModifiedAt().map { (name, modifiedAt) ->
                        AccountInfo(name, modifiedAt, baselines[install.id]?.get(name))
                    },
                addon = AddonInfo(install.installedAddonVersion(), addonUpdater.latest?.version, Files.isDirectory(install.dataAddon)),
            )
        }
    }

    /** WoW folders found on this computer; nothing is saved until the user picks (`setWowFolders`). */
    fun detectWowFolders(): List<WowFolderCandidate> = detectWowFolders(wowFolderCandidates()).also { detected = it }

    /** Saves the user's folder per game version; each must be a detected folder that holds that version. */
    fun setWowFolders(folders: Map<String, String>): List<InstallInfo> {
        if (folders.isEmpty()) throw BridgeException(400, "Choose at least one folder")
        folders.forEach { (version, path) ->
            detected.firstOrNull { it.path == path }?.installs?.firstOrNull { it.gameVersion == version }
                ?: throw BridgeException(400, "Not a detected folder for $version")
        }
        return useFolders(folders)
    }

    /** The native picker for [gameVersion], or for every version the picked folder holds when null. */
    fun chooseWowFolder(gameVersion: String?): List<InstallInfo> {
        val picked = ui.pickFolder() ?: return installInfos()
        // Picking `_retail_` itself means its parent.
        val folder = if (Flavour.entries.any { it.folder == picked.name }) picked.parent else picked
        val versions = findInstalls(folder).map { it.gameVersion }.filter { gameVersion == null || it == gameVersion }
        if (versions.isEmpty()) throw BridgeException(400, "No World of Warcraft install in $folder")
        return useFolders(store.current.installFolders + versions.associateWith { folder.toString() })
    }

    private fun useFolders(folders: Map<String, String>): List<InstallInfo> {
        store.update { it.copy(installFolders = folders) }
        scope.launch(Dispatchers.IO) { runCatching { refreshData() } }
        return installInfos()
    }

    fun savedVariables(
        install: WowInstall,
        account: String,
    ): List<SavedVariablesFile> =
        SAVED_VARIABLES_FILES
            .map { install.savedVariablesDir(account).resolve(it) }
            .filter { Files.isRegularFile(it) }
            .map { file ->
                // Read whole: the message router carries 80 MB answers (tested), so no file serving is needed.
                val bytes = Files.readAllBytes(file)
                SavedVariablesFile(file.name, bytes.size.toLong(), String(bytes, Charsets.UTF_8))
            }

    fun setHouses(
        install: WowInstall,
        houses: List<House>,
    ) {
        store.update { it.copy(houses = it.houses + (install.id to houses)) }
        scope.launch(Dispatchers.IO) { runCatching { refreshData(forceWrite = setOf(install.id)) } }
    }

    fun setSyncBaseline(
        install: WowInstall,
        account: String,
        baseline: SyncBaseline,
    ) {
        store.update {
            val accounts = it.syncBaselines[install.id].orEmpty() + (account to baseline)
            it.copy(syncBaselines = it.syncBaselines + (install.id to accounts))
        }
    }

    fun dataStatus() = dataUpdater.status(installs())

    fun checkUpdates(): JsonObject {
        checkAppAndAddon()
        refreshData()
        return buildJsonObject {
            put("app", settingsJson.encodeToJsonElement(StatusInfo.serializer(), status()))
            put("addon", buildJsonObject { put("latestVersion", addonUpdater.latest?.version) })
            put("data", settingsJson.encodeToJsonElement(ListSerializer(DataStatus.serializer()), dataStatus()))
        }
    }

    fun updateAddons(install: WowInstall): String {
        requireSignedIn()
        return withDataFiles {
            val version = addonUpdater.update(install)
            writeDataFiles(install, store.current.houses[install.id].orEmpty(), config.dataDir)
            version
        }
    }

    /** Runs [block] while nothing else writes into `Tradewright_Data` or swaps addon folders. */
    fun <T> withDataFiles(block: () -> T): T = synchronized(dataFilesLock, block)

    fun requireSignedIn() {
        if (!signedIn) throw BridgeException(401, "Sign in first")
    }

    fun clearPersonal() = withDataFiles { installs().filter { it.flavour.supported }.forEach(::clearPersonalFile) }

    fun installAppUpdate() {
        val manifest = appUpdater.installable()
        if (!ui.confirm("Install Tradewright ${manifest.version}? The app closes and the installer starts.")) {
            throw BridgeException(409, "declined")
        }
        appUpdater.install(manifest)
        scope.launch {
            // Lets the bridge answer before the app quits.
            delay(500.milliseconds)
            onQuit()
        }
    }

    /** The saved settings with the effective `deviceName` (the host name unless the user set one). */
    fun settings(): AppSettings = store.current.app.let { it.copy(deviceName = it.deviceName ?: hostName()) }

    /** Turning sync, contribution or autostart on needs the user's yes in a native dialog (not the page's). */
    fun updateSettings(settings: AppSettings): AppSettings {
        val previous = store.current.app
        val turnedOn =
            listOfNotNull(
                "sync your addon data with your account".takeIf { settings.syncPersonal && !previous.syncPersonal },
                "share anonymous data with the community".takeIf { settings.contribute && !previous.contribute },
                "start with your system".takeIf { settings.startWithSystem && !previous.startWithSystem },
            )
        if (turnedOn.isNotEmpty() && !ui.confirm("Allow Tradewright to ${turnedOn.joinToString(" and ")}?")) {
            throw BridgeException(409, "declined")
        }
        // The host name is the default, so it is not pinned when the page sends it back.
        store.update { it.copy(app = settings.copy(deviceName = settings.deviceName?.takeUnless { name -> name == hostName() })) }
        if (previous.startWithSystem != settings.startWithSystem) setStartWithSystem(settings.startWithSystem, installation)
        return settings
    }

    /** Shows a desktop notification, at most one a minute; false when rate-limited. */
    fun notify(
        title: String,
        body: String,
    ): Boolean {
        synchronized(this) {
            val now = clock()
            if (lastNotifiedAt?.let { now - it < NOTIFY_INTERVAL_MILLIS } == true) return false
            lastNotifiedAt = now
        }
        ui.notify(title, body)
        return true
    }

    private fun refreshData(forceWrite: Set<String> = emptySet()) {
        val installs = installs()
        watcher.watch(installs)
        // Signed out, the app only updates itself.
        if (!signedIn) return
        withDataFiles { dataUpdater.refresh(installs, forceWrite) }.forEach { emit("dataUpdated", "installId" to it) }
    }

    private fun savedVariablesChanged(ref: AccountRef) {
        val held = synchronized(heldChanges) { (!signedIn).also { if (it) heldChanges += ref } }
        if (!held) emitChange(ref)
    }

    private fun emitChange(ref: AccountRef) = emit("savedVariablesChanged", "installId" to ref.installId, "account" to ref.account)

    private fun checkAppAndAddon() {
        runCatching { appUpdater.check() }.onFailure { log.warning("App manifest: ${it.message}") }
        appUpdater.latest?.takeIf { appUpdater.updateAvailable }?.let { announce("app", it.version) }
        val addon = runCatching { addonUpdater.checkLatest() }.onFailure { log.warning("Addon manifest: ${it.message}") }
        val latest = addon.getOrNull()?.version ?: return
        if (signedIn && settings().autoUpdateAddons) autoUpdateAddons(latest)
        if (outdatedInstalls(latest).isNotEmpty()) announce("addon", latest)
    }

    private fun outdatedInstalls(latest: String) =
        installs().filter { install ->
            install.flavour.supported && install.installedAddonVersion()?.let { compareVersions(latest, it) > 0 } == true
        }

    /** Installs [latest] (from a signed manifest) wherever an older suite is installed, unless the game runs. */
    private fun autoUpdateAddons(latest: String) {
        if (gameRunning()) return
        outdatedInstalls(latest).forEach { install ->
            runCatching {
                // Checked again under the lock: a concurrent check may have installed it already.
                withDataFiles {
                    val installed = install.installedAddonVersion()
                    if (installed != null && compareVersions(latest, installed) > 0) updateAddons(install) else null
                }
            }.onSuccess { version -> version?.let { emit("addonsUpdated", "installId" to install.id, "version" to it) } }
                .onFailure { log.warning("Addon update of ${install.id}: ${it.message}") }
        }
    }

    private fun announce(
        kind: String,
        version: String,
    ) {
        if (!announced.add("$kind:$version")) return
        emit("updateAvailable", "kind" to kind, "version" to version)
        if (settings().notifyUpdates) {
            val name = if (kind == "app") "Tradewright" else "The Tradewright addons"
            ui.notify("Update available", "$name $version is ready to install.")
        }
    }

    private fun emit(
        type: String,
        vararg fields: Pair<String, String>,
    ) = onEvent(JsonObject(mapOf("type" to JsonPrimitive(type)) + fields.associate { it.first to JsonPrimitive(it.second) }))
}

private fun hostName(): String =
    (System.getenv("COMPUTERNAME") ?: runCatching { InetAddress.getLocalHost().hostName }.getOrNull() ?: "Unknown").take(64)
