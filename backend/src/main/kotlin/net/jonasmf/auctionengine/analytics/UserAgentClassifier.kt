package net.jonasmf.auctionengine.analytics

data class UserAgentInfo(
    val device: String,
    val browser: String,
    val os: String,
    val bot: Boolean,
)

private val BOT =
    Regex(
        "bot|crawl|spider|slurp|headless|lighthouse|preview|monitor|curl|wget|python|java/|okhttp|go-http|axios|" +
            "node-fetch|facebookexternalhit|embedly",
        RegexOption.IGNORE_CASE,
    )

/** Coarse device, browser and OS families from a user agent; the user agent itself is never stored. */
object UserAgentClassifier {
    fun classify(userAgent: String?): UserAgentInfo {
        val ua = userAgent.orEmpty()
        return UserAgentInfo(device(ua), browser(ua), os(ua), bot = ua.isBlank() || BOT.containsMatchIn(ua))
    }

    private fun device(ua: String): String =
        when {
            "iPad" in ua || "Tablet" in ua || ("Android" in ua && "Mobile" !in ua) -> "tablet"
            "Mobi" in ua || "iPhone" in ua || "Android" in ua -> "mobile"
            else -> "desktop"
        }

    private fun browser(ua: String): String =
        when {
            "Edg/" in ua || "EdgA/" in ua || "EdgiOS/" in ua -> "Edge"
            "OPR/" in ua || "Opera" in ua -> "Opera"
            "SamsungBrowser" in ua -> "Samsung"
            "Firefox/" in ua || "FxiOS/" in ua -> "Firefox"
            "Chrome/" in ua || "CriOS/" in ua -> "Chrome"
            "Safari/" in ua -> "Safari"
            else -> "Other"
        }

    private fun os(ua: String): String =
        when {
            "Windows" in ua -> "Windows"
            "Android" in ua -> "Android"
            "iPhone" in ua || "iPad" in ua || "iPod" in ua -> "iOS"
            "Mac OS X" in ua || "Macintosh" in ua -> "macOS"
            "CrOS" in ua -> "ChromeOS"
            "Linux" in ua -> "Linux"
            else -> "Other"
        }
}
