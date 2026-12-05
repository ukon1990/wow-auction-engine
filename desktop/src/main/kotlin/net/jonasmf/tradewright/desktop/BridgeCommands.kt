package net.jonasmf.tradewright.desktop

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/** A refused or failed command; [code] follows HTTP (400 invalid, 401 sign in first, 404 unknown, 409 not now). */
class BridgeException(
    val code: Int,
    message: String,
) : Exception(message)

private const val MAX_HOUSES = 64
private const val MAX_TITLE = 100
private const val MAX_BODY = 300
const val MAX_DEVICE_NAME = 64

/** Parses, validates and runs the page's JSON requests. Nothing from the page is used as a path. */
class BridgeCommands(
    private val core: AppCore,
) {
    private val handlers: Map<String, (JsonObject) -> JsonElement> =
        mapOf(
            "status" to { _ -> encode(StatusInfo.serializer(), core.status()) },
            "detectWowFolders" to { _ -> encode(ListSerializer(WowFolderCandidate.serializer()), core.detectWowFolders()) },
            "setWowFolders" to { args -> encode(ListSerializer(InstallInfo.serializer()), core.setWowFolders(folders(args))) },
            "chooseWowFolder" to { args ->
                val version = args["gameVersion"]?.let { gameVersion(string(args, "gameVersion")) }
                encode(ListSerializer(InstallInfo.serializer()), core.chooseWowFolder(version))
            },
            "installs" to { _ -> encode(ListSerializer(InstallInfo.serializer()), core.installInfos()) },
            "readSavedVariables" to { args ->
                val install = install(args)
                encode(ListSerializer(SavedVariablesFile.serializer()), core.savedVariables(install, account(install, args)))
            },
            "setHouses" to { args -> core.setHouses(install(args), houses(args)).let { JsonObject(emptyMap()) } },
            "dataStatus" to { _ -> encode(ListSerializer(DataStatus.serializer()), core.dataStatus()) },
            "checkUpdates" to { _ -> core.checkUpdates() },
            "setSyncBaseline" to { args -> setSyncBaseline(args).let { JsonObject(emptyMap()) } },
            "session" to { args ->
                core.setSession(boolean(args, "signedIn") ?: throw BridgeException(400, "signedIn must be a boolean"))
                JsonObject(emptyMap())
            },
            "notify" to { args ->
                val shown = core.notify(string(args, "title").take(MAX_TITLE), string(args, "body").take(MAX_BODY))
                JsonObject(mapOf("shown" to JsonPrimitive(shown)))
            },
            "trayStatus" to { args -> core.setTrayStatus(string(args, "text").take(MAX_TITLE)).let { JsonObject(emptyMap()) } },
            "updateAddons" to { args -> JsonObject(mapOf("version" to JsonPrimitive(core.updateAddons(install(args))))) },
            "writePersonal" to { args -> writePersonal(args).let { JsonObject(emptyMap()) } },
            "clearPersonal" to { _ -> core.clearPersonal().let { JsonObject(emptyMap()) } },
            "installAppUpdate" to { _ -> core.installAppUpdate().let { JsonObject(emptyMap()) } },
            "getSettings" to { _ -> encode(AppSettings.serializer(), core.settings()) },
            "setSettings" to { args -> encode(AppSettings.serializer(), core.updateSettings(settings(args))) },
        )

    /** Runs [request] (`{ command, ...args }`) and returns the JSON result; throws [BridgeException]. */
    fun handle(request: String): String {
        val args =
            runCatching { Json.parseToJsonElement(request).jsonObject }
                .getOrElse { throw BridgeException(400, "The request must be a JSON object") }
        val command = string(args, "command")
        val handler = handlers[command] ?: throw BridgeException(404, "Unknown command")
        return handler(args).toString()
    }

    private fun install(args: JsonObject): WowInstall {
        val id = string(args, "installId")
        return core.installs().firstOrNull { it.id == id && it.flavour.supported }
            ?: throw BridgeException(400, "Unknown or unsupported install")
    }

    private fun account(
        install: WowInstall,
        args: JsonObject,
    ): String = string(args, "account").takeIf { it in install.accounts() } ?: throw BridgeException(400, "Unknown account")

    private fun gameVersion(version: String): String =
        version.takeIf { Flavour.entries.any { it.gameVersion == version } } ?: throw BridgeException(400, "Unknown gameVersion")

    private fun folders(args: JsonObject): Map<String, String> {
        val folders = args["folders"] as? JsonObject ?: throw BridgeException(400, "folders must be an object")
        return folders.keys.associate { version -> gameVersion(version) to string(folders, version) }
    }

    private fun houses(args: JsonObject): List<House> {
        val list = runCatching { args.getValue("houses").jsonArray }.getOrElse { throw BridgeException(400, "houses must be a list") }
        if (list.size > MAX_HOUSES) throw BridgeException(400, "Too many houses")
        return list
            .map { item ->
                val house = runCatching { item.jsonObject }.getOrElse { throw BridgeException(400, "Invalid house") }
                val region = string(house, "region").takeIf { it in REGIONS } ?: throw BridgeException(400, "Unknown region")
                House(region, long(house, "auctionHouseId"))
            }.distinct()
    }

    private fun writePersonal(args: JsonObject) {
        val install = install(args)
        if (string(args, "gameVersion") != install.gameVersion) throw BridgeException(400, "gameVersion does not match the install")
        val exportedAt = long(args, "exportedAt").takeIf { it >= 0 } ?: throw BridgeException(400, "Invalid exportedAt")
        val payload = args["payload"] as? JsonObject ?: throw BridgeException(400, "payload must be an object")
        core.requireSignedIn()
        core.withDataFiles { writePersonalFile(install, exportedAt, payload) }
    }

    private fun setSyncBaseline(args: JsonObject) {
        val install = install(args)
        val account = account(install, args)
        core.setSyncBaseline(install, account, SyncBaseline(long(args, "importId"), long(args, "localModifiedAt")))
    }

    private fun settings(args: JsonObject): AppSettings {
        val current = core.settings()
        return AppSettings(
            syncPersonal = boolean(args, "syncPersonal") ?: current.syncPersonal,
            contribute = boolean(args, "contribute") ?: current.contribute,
            startWithSystem = boolean(args, "startWithSystem") ?: current.startWithSystem,
            autoUpdateAddons = boolean(args, "autoUpdateAddons") ?: current.autoUpdateAddons,
            closeToTray = boolean(args, "closeToTray") ?: current.closeToTray,
            notifyUpdates = boolean(args, "notifyUpdates") ?: current.notifyUpdates,
            deviceName =
                args["deviceName"]?.let {
                    string(args, "deviceName").trim().takeIf { name -> name.length in 1..MAX_DEVICE_NAME }
                        ?: throw BridgeException(400, "deviceName must have 1 to $MAX_DEVICE_NAME characters")
                } ?: current.deviceName,
            siteLocale =
                args["siteLocale"]?.let {
                    string(args, "siteLocale").takeIf { it in SITE_LOCALES } ?: throw BridgeException(400, "Unknown siteLocale")
                } ?: current.siteLocale,
        )
    }
}

private fun <T> encode(
    serializer: KSerializer<T>,
    value: T,
): JsonElement = settingsJson.encodeToJsonElement(serializer, value)

private fun primitive(
    args: JsonObject,
    key: String,
): JsonPrimitive? = (args[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }

private fun string(
    args: JsonObject,
    key: String,
): String =
    primitive(args, key)?.takeIf { it.isString }?.contentOrNull ?: throw BridgeException(400, "$key must be a string")

private fun long(
    args: JsonObject,
    key: String,
): Long = primitive(args, key)?.takeUnless { it.isString }?.longOrNull ?: throw BridgeException(400, "$key must be an integer")

private fun boolean(
    args: JsonObject,
    key: String,
): Boolean? =
    args[key]?.let {
        (it as? JsonPrimitive)?.takeUnless { value -> value.isString }?.booleanOrNull
            ?: throw BridgeException(400, "$key must be a boolean")
    }

/** The bridge only serves pages whose origin is exactly the site's. */
fun isAllowedUrl(
    url: String?,
    allowedOrigin: String,
): Boolean = url != null && originOf(url) == allowedOrigin

/** The window may show the site and the one Cognito hosted UI host ([authHost], https) only. */
fun isNavigationAllowed(
    url: String?,
    siteOrigin: String,
    authHost: String,
): Boolean = isAllowedUrl(url, siteOrigin) || isAllowedUrl(url, "https://${authHost.lowercase()}")

