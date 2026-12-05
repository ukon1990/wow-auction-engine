package net.jonasmf.auctionengine.health

import net.jonasmf.auctionengine.generated.model.BlizzardRegionStatus
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.ExchangeFilterFunction
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap

private const val HTTP_TOO_MANY_REQUESTS = 429
private const val HTTP_CLIENT_ERROR = 400
private const val HTTP_SERVER_ERROR = 500
private const val DEGRADED_FAILURE_SHARE = 0.2
private const val AUCTIONS_AREA = "auctions"

/** One timeout in a quiet window is not an outage. */
private const val MIN_FAILURES = 3
private val STATUS_WINDOW: Duration = Duration.ofMinutes(10)
private val STATUS_CACHE: Duration = Duration.ofSeconds(30)

data class BlizzardCallKey(
    val minute: LocalDateTime,
    val region: String,
    val area: String,
)

class BlizzardCallCounts {
    var ok = 0
    var clientErrors = 0
    var serverErrors = 0
    var rateLimited = 0
    var maxMs = 0
}

/**
 * Counts Blizzard API outcomes per minute, region and area in memory ([filter] on the Blizzard web clients), writes
 * finished minutes to `blizzard_api_status_minute` and derives the public per-region status from the last 10 minutes.
 * Status is per region and area; client errors (404 for unknown items) are normal and never count as failures. Calls
 * that fail before reaching Blizzard (no access token) count as failures of their area.
 */
@Component
class BlizzardApiStatusTracker(
    private val repository: BlizzardApiStatusRepository,
    private val clock: Clock,
) {
    private val counts = ConcurrentHashMap<BlizzardCallKey, BlizzardCallCounts>()

    @Volatile
    private var cached: Pair<Instant, List<BlizzardRegionStatus>>? = null

    fun filter(): ExchangeFilterFunction =
        ExchangeFilterFunction { request, next ->
            val started = System.nanoTime()
            next
                .exchange(request)
                .doOnNext { record(request.url(), it.statusCode().value(), started) }
                .doOnError { record(request.url(), null, started) }
                // A timeout or caller giving up before the response counts as failed.
                .doOnCancel { record(request.url(), null, started) }
        }

    fun record(
        url: URI,
        status: Int?,
        startedNanos: Long,
    ) {
        val key = BlizzardCallKey(utcNow().truncatedTo(ChronoUnit.MINUTES), blizzardRegion(url), blizzardArea(url.path.orEmpty()))
        val ms = Duration.ofNanos(System.nanoTime() - startedNanos).toMillis().toInt()
        counts.computeIfAbsent(key) { BlizzardCallCounts() }.apply {
            synchronized(this) {
                when {
                    // A refused token request (bad credentials) stops every call, unlike a 404 for one item.
                    status == null || status >= HTTP_SERVER_ERROR || (key.area == "oauth" && status >= HTTP_CLIENT_ERROR) -> serverErrors++
                    status == HTTP_TOO_MANY_REQUESTS -> rateLimited++
                    status >= HTTP_CLIENT_ERROR -> clientErrors++
                    else -> ok++
                }
                maxMs = maxOf(maxMs, ms)
            }
        }
    }

    @Scheduled(cron = "5 * * * * *", zone = "UTC")
    fun flush() {
        val current = utcNow().truncatedTo(ChronoUnit.MINUTES)
        counts.keys.filter { it.minute.isBefore(current) }.forEach { key ->
            counts.remove(key)?.let { minute ->
                // Kept for the next flush when the database is unavailable.
                runCatching { repository.add(key, minute) }.onFailure { counts.putIfAbsent(key, minute) }
            }
        }
    }

    /** Auction house endpoints only: the status players see, since stale prices are what they notice. */
    fun auctionStatuses(): List<BlizzardRegionStatus> = statuses().filter { it.area == AUCTIONS_AREA }

    /** Every API area per region in the last 10 minutes (and the last success within a day). */
    @Synchronized
    fun statuses(): List<BlizzardRegionStatus> {
        val now = clock.instant()
        cached?.takeIf { it.first.isAfter(now.minus(STATUS_CACHE)) }?.let { return it.second }
        val windows = repository.windows(utcNow().minus(STATUS_WINDOW)).associateBy { it.region to it.area }
        val lastSuccess = repository.lastSuccess(utcNow().minusDays(1))
        val statuses =
            (windows.keys + lastSuccess.keys).sortedWith(compareBy({ it.first }, { it.second })).map { key ->
                val ok = windows[key]?.ok ?: 0
                val failures = windows[key]?.failures ?: 0
                val status =
                    when {
                        ok == 0 && failures >= MIN_FAILURES -> BlizzardRegionStatus.Status.DOWN
                        failures >= MIN_FAILURES && failures > (ok + failures) * DEGRADED_FAILURE_SHARE -> BlizzardRegionStatus.Status.DEGRADED
                        else -> BlizzardRegionStatus.Status.OK
                    }
                BlizzardRegionStatus(
                    region = key.first,
                    area = key.second,
                    status = status,
                    calls = ok + failures + (windows[key]?.clientErrors ?: 0),
                    failures = failures,
                    lastSuccessAt = lastSuccess[key]?.atOffset(ZoneOffset.UTC),
                )
            }
        cached = now to statuses
        return statuses
    }

    private fun utcNow() = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
}

/** `eu` from `eu.api.blizzard.com` or `eu.battle.net`; `global` for hosts without a region. */
internal fun blizzardRegion(url: URI): String =
    url.host
        ?.substringBefore('.')
        ?.lowercase()
        ?.takeIf { it.length == 2 } ?: "global"

/** The API area of a path: `auctions`, `oauth`, else the first resource after `/data/wow/` (or the first segment). */
internal fun blizzardArea(path: String): String {
    val segments = path.trim('/').split('/')
    return when {
        "auctions" in segments -> "auctions"
        "oauth" in segments || segments.lastOrNull() == "token" -> "oauth"
        segments.firstOrNull() == "data" -> segments.getOrNull(2)
        else -> segments.firstOrNull()
    }?.ifBlank { null }?.take(64) ?: "other"
}
