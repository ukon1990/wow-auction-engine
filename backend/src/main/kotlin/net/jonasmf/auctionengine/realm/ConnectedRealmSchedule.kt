package net.jonasmf.auctionengine.realm

import net.jonasmf.auctionengine.schedules.BackgroundWorkLauncher
import net.jonasmf.auctionengine.schedules.WorkPriority
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Connected realms hourly, and once after startup when the last successful update is over an hour old. Queued ahead of
 * other maintenance so a fresh database gets its auction houses before the long item and recipe syncs.
 */
@Component
@ConditionalOnProperty(name = ["app.scheduling.enabled"], havingValue = "true", matchIfMissing = true)
class ConnectedRealmSchedule(
    private val connectedRealmService: ConnectedRealmService,
    private val backgroundWorkLauncher: BackgroundWorkLauncher,
) {
    private val syncInProgress = AtomicBoolean(false)

    @Scheduled(cron = "\${app.scheduling.connected-realm-cron:0 10 * * * *}")
    fun updateRealms() = launch(null)

    @Scheduled(initialDelayString = "\${app.scheduling.initial-delay:PT30S}", fixedDelayString = "P3650D")
    fun updateRealmsAfterStartup() = launch(Duration.ofHours(1))

    private fun launch(dueAfter: Duration?) {
        backgroundWorkLauncher.launchSingleFlight(syncInProgress, "connected-realm-update", WorkPriority.STATS, dueAfter) {
            backgroundWorkLauncher.reportChanges(connectedRealmService.updateRealms())
        }
    }
}
