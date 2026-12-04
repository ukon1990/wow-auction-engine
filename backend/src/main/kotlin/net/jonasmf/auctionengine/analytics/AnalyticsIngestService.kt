package net.jonasmf.auctionengine.analytics

import net.jonasmf.auctionengine.generated.model.AnalyticsEvent
import org.springframework.stereotype.Service
import java.net.URI
import java.time.Clock
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Who sent a batch; nothing here is stored except what [AnalyticsIngestService] derives from it. */
data class AnalyticsClient(
    val ip: String?,
    val userAgent: String?,
    val role: String,
)

data class AnalyticsRow(
    val occurredAt: LocalDateTime,
    val visitorHash: ByteArray?,
    val type: String,
    val name: String,
    val route: String?,
    val value: Double?,
    val entityId: Long?,
    val role: String,
    val device: String?,
    val browser: String?,
    val os: String?,
    val screen: String?,
    val connection: String?,
    val locale: String?,
    val country: String?,
    val wowRegion: String?,
    val realm: String?,
    val gameVersion: String?,
    val referrerHost: String?,
    val referrerPath: String? = null,
    val referrerTag: String? = null,
    val correlationId: String? = null,
)

val FEATURE_EVENTS =
    setOf(
        "realm_selected",
        "game_version_switched",
        "faction_switched",
        "auction_search",
        "auction_sort",
        "auction_filter",
        "item_opened",
        "crafting_search",
        "crafting_sort",
        "crafting_filter",
        "sign_in",
        "sign_up",
        "profession_saved",
        "wowhead_link",
    )
val VITALS = setOf("LCP", "INP", "CLS", "FCP", "TTFB", "page_load")

private const val MAX_VALUE = 3_600_000.0
private const val SECONDS_PER_MINUTE = 60L
private val ROUTE = Regex("^/[A-Za-z0-9_:{}./-]{0,119}$")
private val REGION = Regex("^[a-z]{2,4}$")
private val REFERRER_TAG = Regex("^[a-z0-9._/-]{1,64}$")
private val SLUG = Regex("^[a-z0-9-]{1,64}$")
private val LOCALE = Regex("^[A-Za-z]{2}(-[A-Za-z]{2})?$")
private val GAME_VERSIONS = setOf("retail", "classic", "forever")
private val UUID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
private const val IP_BUDGET_FACTOR = 10
private val URL_OR_QUERY = Regex("""https?://\S+|\?\S*""")
private val ASSET_FILE = Regex("""/([\w.-]+\.(?:m?js|css))(?:[?#]\S*)?$""")

/** URLs can carry ids and search terms; only the file name of a script or style asset (a failed chunk) is kept. */
private fun redactUrl(match: MatchResult): String = ASSET_FILE.find(match.value)?.groupValues?.get(1) ?: "…"
private val CONNECTIONS = setOf("slow-2g", "2g", "3g", "4g")

/** Validates, enriches and stores browser events. Bots and callers over the rate limit are dropped silently. */
@Service
class AnalyticsIngestService(
    private val properties: AnalyticsProperties,
    private val hasher: VisitorHasher,
    private val countries: CountryLookup,
    private val repository: AnalyticsRepository,
    private val clock: Clock,
) {
    private val budgets = ConcurrentHashMap<String, AtomicInteger>()

    @Volatile
    private var budgetMinute = 0L

    /** With [limited] (Global Privacy Control) only coarse, non-device fields are kept and no visitor is counted. */
    fun record(
        events: List<AnalyticsEvent>,
        client: AnalyticsClient,
        limited: Boolean = false,
    ): Int {
        val agent = UserAgentClassifier.classify(client.userAgent)
        if (!properties.enabled || agent.bot || events.isEmpty()) return 0
        val hash = hasher.hash(client.ip.orEmpty(), client.userAgent.orEmpty())
        // Per visitor, and per IP so a client cannot get a fresh budget by changing its user agent.
        val allowed =
            minOf(
                takeBudget(hash.toHexString(), events.size, properties.maxEventsPerMinute),
                takeBudget("ip:${client.ip}", events.size, properties.maxEventsPerMinute * IP_BUDGET_FACTOR),
            )
        if (allowed == 0) return 0
        val now = LocalDateTime.now(clock)
        val country = if (limited) null else countries.country(client.ip)
        val rows =
            events
                .take(allowed)
                .mapNotNull { it.toRow(now, hash, client.role, agent, country) }
                .map { if (limited) it.withoutDeviceDetails() else it }
        repository.insert(rows)
        return rows.size
    }

    private fun takeBudget(
        key: String,
        requested: Int,
        limit: Int,
    ): Int {
        val minute = clock.millis() / 1_000 / SECONDS_PER_MINUTE
        if (minute != budgetMinute) {
            budgetMinute = minute
            budgets.clear()
        }
        val used = budgets.computeIfAbsent(key) { AtomicInteger() }.getAndAdd(requested)
        return (limit - used).coerceIn(0, requested)
    }

    private fun AnalyticsEvent.toRow(
        now: LocalDateTime,
        hash: ByteArray,
        role: String,
        agent: UserAgentInfo,
        country: String?,
    ): AnalyticsRow? {
        val type = type.value
        val name = (if (type == "error") name.replace(URL_OR_QUERY, ::redactUrl) else name).trim().take(160)
        val valid =
            when (type) {
                "pageview", "engagement" -> ROUTE.matches(name)
                "event" -> name in FEATURE_EVENTS
                "vital" -> name in VITALS && value != null
                "api" -> ROUTE.matches(name) && value != null
                else -> name.isNotBlank()
            }
        if (!valid) return null
        return AnalyticsRow(
            occurredAt = now,
            visitorHash = hash,
            type = type,
            name = name,
            route = route?.takeIf(ROUTE::matches),
            value = value?.takeIf { it.isFinite() }?.coerceIn(0.0, MAX_VALUE),
            entityId = entityId?.takeIf { it > 0 },
            role = role,
            device = agent.device,
            browser = agent.browser,
            os = agent.os,
            screen = screen?.value,
            connection = connection?.takeIf { it in CONNECTIONS },
            locale = locale?.takeIf(LOCALE::matches),
            country = country,
            wowRegion = wowRegion?.lowercase()?.takeIf(REGION::matches),
            realm = realm?.lowercase()?.takeIf(SLUG::matches),
            gameVersion = gameVersion?.takeIf { it in GAME_VERSIONS },
            referrerHost = referrer?.let(::referrerHost),
            referrerPath = referrer?.let(::referrerPath),
            referrerTag = referrerTag?.lowercase()?.takeIf { type == "pageview" && REFERRER_TAG.matches(it) },
            correlationId = correlationId?.takeIf { type == "error" && UUID.matches(it) }?.lowercase(),
        )
    }
}

private fun AnalyticsRow.withoutDeviceDetails() =
    copy(
        visitorHash = null,
        device = null,
        browser = null,
        os = null,
        screen = null,
        connection = null,
        country = null,
        referrerHost = null,
        referrerPath = null,
        referrerTag = null,
        correlationId = null,
    )

/** Only the host of another site, without `www.`; anything unparsable is dropped. */
internal fun referrerHost(referrer: String): String? =
    runCatching { URI(referrer).host }
        .getOrNull()
        ?.lowercase()
        ?.removePrefix("www.")
        ?.takeIf { it.isNotBlank() && it.length <= 255 }

/** The referrer's path without query or fragment; null when the other site sent only its origin. */
internal fun referrerPath(referrer: String): String? =
    runCatching { URI(referrer).path }
        .getOrNull()
        ?.trimEnd('/')
        ?.takeIf { it.isNotEmpty() }
        ?.take(255)
