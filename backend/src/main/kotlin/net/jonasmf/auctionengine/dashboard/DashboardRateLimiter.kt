package net.jonasmf.auctionengine.dashboard

import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import org.springframework.web.server.ResponseStatusException
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap

private const val WINDOW_MILLIS = 60_000L
private const val MAX_KEYS = 10_000
private const val OVERFLOW_KEY = "overflow"

/**
 * Fixed one-minute windows per signed-in subject, else per client address, with separate budgets for previews,
 * saved dashboard rows and public searches. Only the SSR server reaches the backend; it sets `X-Forwarded-For` to the client address
 * express resolved with `TRUST_PROXY_HOPS`, so the right-most hop is the one to trust. Counts are kept in memory per
 * backend instance and dropped when the minute changes; once [MAX_KEYS] caller/budget pairs are counted in a minute,
 * further new callers share one overflow bucket per budget.
 */
@Component
class DashboardRateLimiter(
    @Value("\${wae.dashboards.previews-per-minute:30}") private val previewLimit: Int,
    @Value("\${wae.dashboards.rows-per-minute:120}") private val rowsLimit: Int,
    @Value("\${wae.dashboards.searches-per-minute:120}") private val searchLimit: Int,
) {
    internal var clock: Clock = Clock.systemUTC()
    private val counts = ConcurrentHashMap<String, Int>()

    @Volatile
    private var window = -1L

    fun acquirePreview(viewerSubject: String?) = acquire("preview", previewLimit, viewerSubject)

    fun acquireRows(viewerSubject: String?) = acquire("rows", rowsLimit, viewerSubject)

    fun acquireSearch(viewerSubject: String?) = acquire("search", searchLimit, viewerSubject)

    private fun acquire(
        budget: String,
        limit: Int,
        viewerSubject: String?,
    ) {
        val now = clock.millis() / WINDOW_MILLIS
        if (now != window) {
            synchronized(this) {
                if (now != window) {
                    counts.clear()
                    window = now
                }
            }
        }
        val caller = budget + (viewerSubject?.let { ":user:$it" } ?: ":client:${clientAddress()}")
        val key = if (counts.size >= MAX_KEYS && !counts.containsKey(caller)) "$budget:$OVERFLOW_KEY" else caller
        if ((counts.merge(key, 1, Int::plus) ?: 0) > limit) {
            throw ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many requests; try again in a minute")
        }
    }

    internal fun reset() = counts.clear()

    private fun clientAddress(): String {
        val request = (RequestContextHolder.currentRequestAttributes() as ServletRequestAttributes).request
        return request.getHeader("X-Forwarded-For")?.substringAfterLast(',')?.trim()?.takeIf(String::isNotEmpty) ?: request.remoteAddr
    }
}
