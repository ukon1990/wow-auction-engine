package net.jonasmf.auctionengine.analytics

import net.jonasmf.auctionengine.admin.monitoring.MonitoringProperties
import net.jonasmf.auctionengine.admin.monitoring.PerformanceSampler
import net.jonasmf.auctionengine.admin.monitoring.RequestMetrics
import net.jonasmf.auctionengine.schedules.BackgroundWorkLauncher
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

private const val JOBS_COLUMN_LENGTH = 255

/**
 * Persists server load without touching the request path: once a minute the in-memory 5-second samples of the past
 * minute become one row, and once an hour the per-route latency since the previous hour becomes one row per route.
 */
@Component
class ServerMetricsRecorder(
    private val analytics: AnalyticsProperties,
    private val monitoring: MonitoringProperties,
    private val sampler: PerformanceSampler,
    private val requests: RequestMetrics,
    private val launcher: BackgroundWorkLauncher,
    private val repository: ServerMetricsRepository,
    private val clock: Clock,
) {
    @Scheduled(cron = "\${app.analytics.server-metrics-cron:5 * * * * *}", zone = "UTC")
    fun recordPreviousMinute() {
        if (!enabled()) return
        val start = clock.instant().truncatedTo(ChronoUnit.MINUTES).minus(Duration.ofMinutes(1))
        recordMinute(start)
    }

    @Scheduled(cron = "\${app.analytics.route-timings-cron:0 0 * * * *}", zone = "UTC")
    fun recordPreviousHour() {
        if (!enabled()) return
        val hour = clock.instant().truncatedTo(ChronoUnit.HOURS).minus(Duration.ofHours(1))
        repository.insertRouteHour(LocalDateTime.ofInstant(hour, ZoneOffset.UTC), requests.drainHourRoutes())
    }

    fun recordMinute(start: Instant) {
        val end = start.plus(Duration.ofMinutes(1))
        val samples = sampler.samples(start).filter { it.at.toInstant().isBefore(end) }
        if (samples.isEmpty()) return
        val cpu = samples.mapNotNull { it.systemCpuPercent ?: it.processCpuPercent }
        repository.upsertMinute(
            ServerMinuteRow(
                minute = LocalDateTime.ofInstant(start, ZoneOffset.UTC),
                samples = samples.size,
                cpuAvgPercent = cpu.takeIf { it.isNotEmpty() }?.average(),
                cpuMaxPercent = cpu.maxOrNull(),
                heapUsedMb = samples.maxOf { it.heapUsedMb },
                heapMaxMb = samples.maxOf { it.heapMaxMb },
                gcMs = samples.sumOf { it.gcTimeMs },
                threadsMax = samples.maxOf { it.threads },
                poolActiveMax = samples.maxOf { it.poolActive },
                poolMax = samples.maxOf { it.poolMax },
                poolPendingMax = samples.maxOf { it.poolPending },
                requests = samples.sumOf { it.requestCount },
                serverErrors = samples.sumOf { it.requestServerErrors },
                requestP95Ms = samples.maxOf { it.requestP95Ms },
                queryP95Ms = samples.maxOf { it.queryP95Ms },
                dbThreadsRunningMax = samples.mapNotNull { it.dbThreadsRunning }.maxOrNull(),
                dbQpsAvg = samples.mapNotNull { it.dbQueriesPerSecond }.takeIf { it.isNotEmpty() }?.average(),
                jobs = launcher.drainTaskNames().joinToString(",").take(JOBS_COLUMN_LENGTH).ifBlank { null },
            ),
        )
    }

    private fun enabled() = analytics.enabled && monitoring.enabled
}
