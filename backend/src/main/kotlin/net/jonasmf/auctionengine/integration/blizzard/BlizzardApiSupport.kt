package net.jonasmf.auctionengine.integration.blizzard

import net.jonasmf.auctionengine.config.BlizzardApiProperties
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.util.UriComponentsBuilder

/**
 * This is a helper for using blizzard API's.
 * It will fallback to North America if region is not provided, as I'm asuming this is where new patches setc
 * are released first.
 */
@Component
class BlizzardApiSupport(
    private val properties: BlizzardApiProperties,
    private val webClientWithAuth: WebClient,
) {
    fun webClient(): WebClient = webClientWithAuth

    fun buildRegionalUri(
        region: Region = getPropertyRegionOrFallback(),
        path: String,
        namespace: String? = null,
        locale: String? = null,
    ): String {
        val builder =
            UriComponentsBuilder
                .fromUriString(determineBaseUrl(region))
                .path(normalizePathForBaseUrl(path))

        if (namespace != null) {
            builder.queryParam("namespace", namespace)
        }

        if (locale != null) {
            builder.queryParam("locale", locale)
        }

        return builder.toUriString()
    }

    /**
     * Profile APIs live at the host root (`/profile/wow/...`), not under the game data base path (`/data/wow`).
     */
    fun buildProfileUri(
        region: Region,
        path: String,
        namespace: String,
    ): String =
        UriComponentsBuilder
            .fromUriString("https://${region.code}.${properties.baseUrl.removePrefix("https://").substringBefore('/')}")
            .path("/${path.removePrefix("/")}")
            .queryParam("namespace", namespace)
            .toUriString()

    fun determineBaseUrl(region: Region = getPropertyRegionOrFallback()): String =
        "https://${region.code}.${properties.baseUrl.removePrefix("https://")}"

    fun defaultRegion(): Region = getPropertyRegionOrFallback()

    fun dynamicNamespace(
        region: Region,
        gameVersion: GameVersion = GameVersion.RETAIL,
    ): String = namespace("dynamic", region, gameVersion)

    fun staticNamespace(
        region: Region,
        gameVersion: GameVersion = GameVersion.RETAIL,
    ): String = namespace("static", region, gameVersion)

    fun profileNamespace(
        region: Region,
        gameVersion: GameVersion = GameVersion.RETAIL,
    ): String = namespace("profile", region, gameVersion)

    private fun namespace(
        kind: String,
        region: Region,
        gameVersion: GameVersion,
    ): String = listOfNotNull(kind, gameVersion.code.takeIf { gameVersion != GameVersion.RETAIL }, region.code).joinToString("-")

    private fun normalizePathForBaseUrl(path: String): String {
        val normalizedPath = "/${path.removePrefix("/")}"
        val basePath =
            "/${properties.baseUrl.removePrefix("https://").substringAfter('/', "").trim('/')}"
                .trimEnd('/')
                .takeIf { it != "/" }
                ?: ""

        return when {
            basePath.isNotEmpty() && normalizedPath == basePath -> ""
            basePath.isNotEmpty() && normalizedPath.startsWith("$basePath/") -> normalizedPath.removePrefix(basePath)
            else -> normalizedPath
        }
    }

    private fun getPropertyRegionOrFallback(): Region =
        properties.configuredRegions.firstOrNull() ?: Region.NorthAmerica
}
