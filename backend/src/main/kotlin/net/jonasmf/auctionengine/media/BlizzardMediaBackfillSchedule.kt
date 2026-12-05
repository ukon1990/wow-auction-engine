package net.jonasmf.auctionengine.media

import net.jonasmf.auctionengine.schedules.BackgroundWorkLauncher
import net.jonasmf.auctionengine.schedules.WorkPriority
import net.jonasmf.auctionengine.config.BlizzardApiProperties
import net.jonasmf.auctionengine.media.BlizzardMediaBackfillService
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean

@Component
class BlizzardMediaBackfillSchedule(
    private val properties: BlizzardApiProperties,
    private val blizzardMediaBackfillService: BlizzardMediaBackfillService,
    private val backgroundWorkLauncher: BackgroundWorkLauncher,
    @Value("\${app.scheduling.static-data-sync-enabled:true}")
    private val staticDataSyncEnabled: Boolean,
) {
    private val log = LoggerFactory.getLogger(BlizzardMediaBackfillSchedule::class.java)
    private val backfillRunning = AtomicBoolean(false)

    @Scheduled(
        cron = "\${app.scheduling.media-backfill-cron:0 30 * * * *}",
        zone = "\${app.scheduling.media-backfill-zone:GMT+1}",
    )
    fun backfillMediaOnSchedule() {
        if (!shouldRunStaticDataSync("scheduled")) return
        runBackfill("scheduled")
    }

    @Scheduled(
        initialDelayString = "\${app.scheduling.media-backfill-startup-delay:PT2M}",
        fixedDelayString = "\${app.scheduling.media-backfill-startup-repeat-delay:P3650D}",
    )
    fun backfillMediaAfterStartup() {
        if (!shouldRunStaticDataSync("startup")) return
        runBackfill("startup", Duration.ofHours(1))
    }

    /** Starts a backfill now; false when one is already running (it then runs once more afterwards). */
    fun backfillMedia(): Boolean = runBackfill("manual")

    private fun shouldRunStaticDataSync(trigger: String): Boolean {
        if (!staticDataSyncEnabled) {
            log.info(
                "Skipping {} media backfill because static data sync is disabled for this deployment.",
                trigger,
            )
            return false
        }
        return true
    }

    private fun runBackfill(
        trigger: String,
        dueAfter: Duration? = null,
    ): Boolean =
        backgroundWorkLauncher.launchSingleFlight(backfillRunning, "blizzard-media-backfill", WorkPriority.MAINTENANCE, dueAfter) {
            log.info(
                "Starting {} media backfill for region {} (configured regions={})",
                trigger,
                properties.staticDataRegion,
                properties.configuredRegions,
            )
            val result = blizzardMediaBackfillService.backfillConfiguredStaticDataRegion()
            backgroundWorkLauncher.reportChanges(result.totalUpdates)
            log.info(
                "Completed {} media backfill for region {} itemUpdates={} itemAppearanceUpdates={} recipeUpdates={} professionUpdates={} npcPortraitUpdates={} totalUpdates={}",
                trigger,
                result.region,
                result.itemUpdates,
                result.itemAppearanceUpdates,
                result.recipeUpdates,
                result.professionUpdates,
                result.npcPortraitUpdates,
                result.totalUpdates,
            )
        }
}
