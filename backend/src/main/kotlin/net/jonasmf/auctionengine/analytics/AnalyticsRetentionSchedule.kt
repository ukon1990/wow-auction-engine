package net.jonasmf.auctionengine.analytics

import net.jonasmf.auctionengine.requestlog.RequestLogRepository
import net.jonasmf.auctionengine.schedules.BackgroundWorkLauncher
import net.jonasmf.auctionengine.schedules.WorkPriority
import net.jonasmf.auctionengine.tracing.TraceSpanRepository
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicBoolean

/** Deletes analytics events, server metrics, request logs and trace spans past their retention, daily and once after startup. */
@Component
class AnalyticsRetentionSchedule(
    private val properties: AnalyticsProperties,
    private val events: AnalyticsRepository,
    private val serverMetrics: ServerMetricsRepository,
    private val requestLogs: RequestLogRepository,
    private val traceSpans: TraceSpanRepository,
    private val launcher: BackgroundWorkLauncher,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(AnalyticsRetentionSchedule::class.java)
    private val running = AtomicBoolean(false)

    @Scheduled(cron = "\${app.analytics.retention-cron:0 20 3 * * *}", zone = "UTC")
    fun onSchedule() {
        launcher.launchSingleFlight(running, "analytics-retention", WorkPriority.MAINTENANCE) { deleteExpired() }
    }

    @Scheduled(initialDelayString = "PT2M", fixedDelayString = "P3650D")
    fun afterStartup() = onSchedule()

    fun deleteExpired() {
        val now = LocalDateTime.now(clock)
        val deletedEvents = events.deleteBefore(now.minus(properties.retention))
        val deletedMetrics = serverMetrics.deleteBefore(now.minus(properties.serverMetricsRetention))
        val deletedLogs =
            requestLogs.deleteBefore(now.minus(properties.requestLogRetention)) +
                requestLogs.trimTo(properties.requestLogMaxRows)
        val deletedSpans =
            traceSpans.deleteBefore(now.minus(properties.traceRetention)) + traceSpans.trimTo(properties.traceMaxRows)
        log.info(
            "Analytics retention deleted {} events, {} server metric rows and {} request log lines and {} trace spans.",
            deletedEvents,
            deletedMetrics,
            deletedLogs,
            deletedSpans,
        )
    }
}
