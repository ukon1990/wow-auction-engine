package net.jonasmf.auctionengine.analytics

import net.jonasmf.auctionengine.schedules.BackgroundWorkLauncher
import net.jonasmf.auctionengine.schedules.WorkPriority
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicBoolean

/** Deletes analytics events and server metrics older than their retention, daily and once after startup. */
@Component
class AnalyticsRetentionSchedule(
    private val properties: AnalyticsProperties,
    private val events: AnalyticsRepository,
    private val serverMetrics: ServerMetricsRepository,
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
        log.info("Analytics retention deleted {} events and {} server metric rows.", deletedEvents, deletedMetrics)
    }
}
