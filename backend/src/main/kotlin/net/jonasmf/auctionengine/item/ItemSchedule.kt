package net.jonasmf.auctionengine.item

import net.jonasmf.auctionengine.schedules.BackgroundWorkLauncher
import net.jonasmf.auctionengine.schedules.WorkPriority
import net.jonasmf.auctionengine.config.BlizzardApiProperties
import net.jonasmf.auctionengine.item.ItemSyncService
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean

@Component
class ItemSchedule(
    private val properties: BlizzardApiProperties,
    private val itemSyncService: ItemSyncService,
    private val backgroundWorkLauncher: BackgroundWorkLauncher,
    private val progress: ItemDiscoveryProgress,
    @Value("\${app.scheduling.static-data-sync-enabled:true}")
    private val staticDataSyncEnabled: Boolean,
) {
    private val log = LoggerFactory.getLogger(ItemSchedule::class.java)
    private val syncRunning = AtomicBoolean(false)

    @Scheduled(
        cron = "\${app.scheduling.item-sync-cron:0 0 * * * *}",
        zone = "\${app.scheduling.item-sync-zone:GMT+1}",
    )
    fun syncItemsOnSchedule() {
        if (!shouldRunStaticDataSync("scheduled")) return
        runSync("scheduled")
    }

    @Scheduled(
        initialDelayString = "\${app.scheduling.item-sync-startup-delay:PT30S}",
        fixedDelayString = "\${app.scheduling.item-sync-startup-repeat-delay:P3650D}",
    )
    fun syncItemsAfterStartup() {
        if (!shouldRunStaticDataSync("startup")) return
        runSync("startup", Duration.ofHours(1))
    }

    /** Admin "Run now" over every game version: false when a run is already queued or running. */
    fun syncItems(): Boolean = runSync("admin")

    private fun shouldRunStaticDataSync(trigger: String): Boolean {
        if (!staticDataSyncEnabled) {
            log.info(
                "Skipping {} item sync because static data sync is disabled for this deployment.",
                trigger,
            )
            return false
        }
        return true
    }

    /** Every run covers all game versions, so a rerun the launcher queues (it reuses the first block) misses none. */
    private fun runSync(
        trigger: String,
        dueAfter: Duration? = null,
    ): Boolean {
        val launched =
            backgroundWorkLauncher.launchSingleFlight(syncRunning, "item-sync", WorkPriority.MAINTENANCE, dueAfter) {
            log.info(
                "Starting {} item sync for region {} (configured regions={})",
                trigger,
                properties.staticDataRegion,
                properties.configuredRegions,
            )
            backgroundWorkLauncher.reportChanges(itemSyncService.syncConfiguredStaticDataRegion(trigger).sumOf { it.missingItemCount })
            log.info(
                "Completed {} item sync for region {} (configured regions={})",
                trigger,
                properties.staticDataRegion,
                properties.configuredRegions,
            )
        }
        // Marked only once launched: a startup run that is not due yet must not leave a "queued" run behind.
        if (launched) progress.queued(trigger)
        return launched
    }
}
