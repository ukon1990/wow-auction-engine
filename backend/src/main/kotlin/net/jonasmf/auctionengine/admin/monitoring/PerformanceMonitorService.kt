package net.jonasmf.auctionengine.admin.monitoring

import net.jonasmf.auctionengine.generated.model.AdminPerformanceReport
import net.jonasmf.auctionengine.generated.model.AdminPerformanceSample
import net.jonasmf.auctionengine.generated.model.AdminPerformanceSummary
import net.jonasmf.auctionengine.generated.model.AdminPerformanceThresholds
import net.jonasmf.auctionengine.generated.model.AdminPerformanceWarning
import org.springframework.stereotype.Service
import java.lang.management.ManagementFactory
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

private const val HEAP_WARNING_RATIO = 0.85
private const val CPU_WARNING_PERCENT = 80.0
private const val MAX_REPORTED_ROUTES = 50

@Service
class PerformanceMonitorService(
    private val config: MonitoringProperties,
    private val sampler: PerformanceSampler,
    private val requests: RequestMetrics,
    private val queries: QueryMetrics,
) {
    private val thresholds =
        AdminPerformanceThresholds(
            slowRequestMs = config.slowRequestMs,
            slowQueryMs = config.slowQueryMs,
            sampleIntervalMs = config.sampleIntervalMs,
            historySize = config.historySize.toLong(),
        )

    fun summary(): AdminPerformanceSummary {
        val latest = sampler.latest()
        return AdminPerformanceSummary(
            uptimeMs = uptimeMs(),
            warnings = latest?.let(::warnings).orEmpty(),
            thresholds = thresholds,
            latest = latest,
        )
    }

    /**
     * The history for [range], averaged into buckets so it never exceeds [MAX_POINTS] points. With [since] (the
     * start of the newest point a client holds) only that point and newer ones are returned.
     */
    fun report(
        since: Instant?,
        range: Duration = Duration.ofHours(1),
    ): AdminPerformanceReport {
        val bucketMs = bucketMs(range, config.sampleIntervalMs)
        val rangeStart = Instant.ofEpochMilli((Instant.now().minus(range).toEpochMilli() / bucketMs) * bucketMs)
        val from = if (since != null && since.isAfter(rangeStart)) since else rangeStart
        return AdminPerformanceReport(
            uptimeMs = uptimeMs(),
            bucketMs = bucketMs,
            statsSince = requests.statsSince.atOffset(ZoneOffset.UTC),
            thresholds = thresholds,
            warnings = sampler.latest()?.let(::warnings).orEmpty(),
            samples = downsample(sampler.samples(from), bucketMs),
            routes = requests.routes().sortedByDescending { it.totalMs }.take(MAX_REPORTED_ROUTES),
            slowRequests = requests.slowRequests(),
            queries = queries.statements().sortedByDescending { it.totalMs },
            recentSlowQueries = queries.slowQueries(),
        )
    }

    /** Clears route and SQL statistics; the sample history is kept. */
    fun reset() {
        requests.reset()
        queries.reset()
    }

    fun warnings(sample: AdminPerformanceSample): List<AdminPerformanceWarning> =
        buildList {
            if (sample.heapMaxMb > 0 && sample.heapUsedMb >= sample.heapMaxMb * HEAP_WARNING_RATIO) {
                add(AdminPerformanceWarning.HEAP_HIGH)
            }
            if ((sample.processCpuPercent ?: 0.0) >= CPU_WARNING_PERCENT) add(AdminPerformanceWarning.CPU_HIGH)
            if (sample.poolPending > 0 || (sample.poolMax > 0 && sample.poolActive >= sample.poolMax)) {
                add(AdminPerformanceWarning.POOL_SATURATED)
            }
            if (sample.requestCount > 0 && sample.requestP95Ms >= config.slowRequestMs) {
                add(AdminPerformanceWarning.SLOW_REQUESTS)
            }
            if (sample.requestServerErrors > 0) add(AdminPerformanceWarning.SERVER_ERRORS)
        }

    private fun uptimeMs() = ManagementFactory.getRuntimeMXBean().uptime
}
