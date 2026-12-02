package net.jonasmf.auctionengine.admin.monitoring

import net.jonasmf.auctionengine.generated.model.AdminPerformanceRoute
import net.jonasmf.auctionengine.generated.model.AdminPerformanceSlowRequest
import org.springframework.stereotype.Component
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.LongAdder

const val OTHER_ROUTE = "other"
private const val SERVER_ERROR_STATUS = 500
private const val P50 = 0.50
private const val P95 = 0.95

data class RequestInterval(
    val latency: LatencySnapshot,
    val serverErrors: Long,
)

/**
 * HTTP request latency keyed by Spring route pattern, never raw paths, which can hold ids. Route aggregates are
 * capped at `maxRoutes`; later routes share [OTHER_ROUTE]. The monitoring endpoints themselves are not counted.
 */
@Component
class RequestMetrics(
    private val config: MonitoringProperties,
) {
    private val interval = LatencyHistogram()
    private val intervalServerErrors = LongAdder()
    private val routes = ConcurrentHashMap<String, RouteAccumulator>()
    private val slow = BoundedRing<AdminPerformanceSlowRequest>(config.recentSlowSize)

    @Volatile
    private var resetAt: Instant = Instant.now()

    val statsSince: Instant get() = resetAt

    fun record(
        method: String,
        routePattern: String?,
        status: Int,
        durationMs: Long,
        correlationId: String?,
    ) {
        if (!config.enabled || isMonitoringRoute(routePattern)) return
        val route = routePattern ?: UNMATCHED_ROUTE
        val serverError = status >= SERVER_ERROR_STATUS
        interval.record(durationMs)
        if (serverError) intervalServerErrors.increment()
        routeAccumulator(method, route).record(durationMs, serverError)
        if (durationMs >= config.slowRequestMs) {
            val at = Instant.now().atOffset(ZoneOffset.UTC)
            slow.add(AdminPerformanceSlowRequest(at, method, route, status.toLong(), durationMs, correlationId))
        }
    }

    fun intervalSnapshotAndReset(): RequestInterval =
        RequestInterval(interval.snapshotAndReset(), intervalServerErrors.sumThenReset())

    fun routes(): List<AdminPerformanceRoute> =
        routes.values.map {
            val latency = it.latency.snapshot()
            AdminPerformanceRoute(
                method = it.method,
                route = it.route,
                count = latency.count,
                errorCount = it.errors.sum(),
                totalMs = latency.sumMs,
                averageMs = latency.averageMs,
                p50Ms = latency.percentileMs(P50),
                p95Ms = latency.percentileMs(P95),
                maxMs = latency.maxMs,
            )
        }

    /** Newest first. */
    fun slowRequests(): List<AdminPerformanceSlowRequest> = slow.toList().asReversed()

    fun reset() {
        routes.clear()
        slow.clear()
        resetAt = Instant.now()
    }

    private fun routeAccumulator(
        method: String,
        route: String,
    ): RouteAccumulator {
        val key = "$method $route"
        routes[key]?.let { return it }
        if (routes.size >= config.maxRoutes) {
            return routes.computeIfAbsent("$method $OTHER_ROUTE") { RouteAccumulator(method, OTHER_ROUTE) }
        }
        return routes.computeIfAbsent(key) { RouteAccumulator(method, route) }
    }

    private class RouteAccumulator(
        val method: String,
        val route: String,
    ) {
        val latency = LatencyHistogram()
        val errors = LongAdder()

        fun record(
            durationMs: Long,
            serverError: Boolean,
        ) {
            latency.record(durationMs)
            if (serverError) errors.increment()
        }
    }
}
