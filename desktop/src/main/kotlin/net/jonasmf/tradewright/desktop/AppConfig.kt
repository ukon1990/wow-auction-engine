package net.jonasmf.tradewright.desktop

import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.PublicKey

/** Where the app keeps its files and which servers it talks to; environment variables override the defaults. */
data class AppConfig(
    val home: Path,
    val siteUrl: String,
    val releasesBase: URI,
    val dataBases: Map<String, URI>,
    val appVersion: String,
    /** Verify the app and the addon manifests; null (placeholder resource) turns that feed's updates off. */
    val appReleaseKey: PublicKey? = null,
    val addonReleaseKey: PublicKey? = null,
    /** The Cognito hosted UI host the window may show for sign-in. */
    val authHost: String = DEFAULT_AUTH_HOST,
    /** `TRADEWRIGHT_URL` (development): the start page as given, whatever the locale setting. */
    val startUrlOverride: String? = null,
) {
    val siteOrigin: String get() = originOf(siteUrl)

    fun startUrl(locale: String): String = startUrlOverride ?: "$siteOrigin/$locale/app"
    val dataDir: Path get() = home.resolve("data")
    val settingsFile: Path get() = home.resolve("settings.json")
    val tempDir: Path get() = home.resolve("tmp")

    fun dataBase(region: String): URI = dataBases.getValue(region)
}

val REGIONS = setOf("us", "eu", "kr", "tw")

/** The production site's Cognito hosted UI (`infra/regions.json` `auth_domain_prefix`, `auth_region`). */
const val DEFAULT_AUTH_HOST = "wah-wow-auction-engine-prod.auth.eu-north-1.amazoncognito.com"

private val defaultBuckets = mapOf("us" to "wah-data-us", "eu" to "wah-data-eu", "kr" to "wah-data-as", "tw" to "wah-data-as")
private val bucketRegions = mapOf("wah-data-us" to "us-west-1", "wah-data-eu" to "eu-west-1", "wah-data-as" to "ap-northeast-2")

/** `--site <url>` on the command line wins over `TRADEWRIGHT_URL` (development: a local site on its own port). */
fun loadAppConfig(
    env: Map<String, String> = System.getenv(),
    args: List<String> = emptyList(),
): AppConfig {
    val site = argValue(args, "--site") ?: env["TRADEWRIGHT_URL"]
    return AppConfig(
        home = env["TRADEWRIGHT_HOME"]?.let(Path::of) ?: Path.of(System.getProperty("user.home"), ".tradewright-app"),
        siteUrl = site ?: "https://tw.jonaskf.net",
        startUrlOverride = site,
        releasesBase = withSlash(env["TRADEWRIGHT_RELEASES_URL"] ?: "https://wah-data-eu.s3.eu-west-1.amazonaws.com/"),
        dataBases =
            REGIONS.associateWith { region ->
                val bucket = defaultBuckets.getValue(region)
                withSlash(
                    env["TRADEWRIGHT_DATA_BASE_${region.uppercase()}"]
                        ?: "https://$bucket.s3.${bucketRegions.getValue(bucket)}.amazonaws.com/",
                )
            },
        appVersion = readAppVersion(),
        appReleaseKey = readReleaseKey("app"),
        addonReleaseKey = readReleaseKey("addons"),
        authHost = argValue(args, "--auth-host") ?: env["TRADEWRIGHT_AUTH_HOST"] ?: DEFAULT_AUTH_HOST,
    )
}

/** Creates the app home; on POSIX systems only its owner may read it (cookies, personal data). */
fun createPrivateDirectory(dir: Path) {
    Files.createDirectories(dir)
    if ("posix" in dir.fileSystem.supportedFileAttributeViews()) {
        Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"))
    }
}

private fun argValue(
    args: List<String>,
    name: String,
): String? = args.indexOf(name).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }

private fun withSlash(url: String): URI = URI(if (url.endsWith("/")) url else "$url/")

private fun readAppVersion(): String =
    AppConfig::class.java
        .getResource("/tradewright-version.txt")
        ?.readText()
        ?.trim()
        ?: "0.0.0"

fun originOf(url: String): String =
    runCatching {
        val uri = URI(url)
        val port = if (uri.port == -1) "" else ":${uri.port}"
        "${uri.scheme}://${uri.host}$port"
    }.getOrDefault("")

/** Numeric dotted version compare ("1.10.0" > "1.9.2"); non-numeric parts count as 0. */
fun compareVersions(
    version: String,
    other: String,
): Int {
    val left = version.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    val right = other.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    return (0..<maxOf(left.size, right.size))
        .map { left.getOrElse(it) { 0 }.compareTo(right.getOrElse(it) { 0 }) }
        .firstOrNull { it != 0 } ?: 0
}
