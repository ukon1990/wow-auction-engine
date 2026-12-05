package net.jonasmf.auctionengine.schedules

import net.jonasmf.auctionengine.addon.SaleStatsService
import net.jonasmf.auctionengine.addon.export.AddonCommunityExportService
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Recomputes the community sale stats nightly so sales older than 30 days drop out, and the salvage yields; then writes
 * the addon community files.
 */
@Component
class SaleStatsSchedule(
    private val saleStats: SaleStatsService,
    private val backgroundWorkLauncher: BackgroundWorkLauncher,
    private val communityExport: AddonCommunityExportService,
) {
    private val running = AtomicBoolean(false)
    private val exportRunning = AtomicBoolean(false)

    @Scheduled(
        cron = "\${app.scheduling.sale-stats-refresh-cron:0 30 4 * * *}",
        zone = "\${app.scheduling.sale-stats-refresh-zone:GMT+1}",
    )
    fun refresh() {
        backgroundWorkLauncher.launchSingleFlight(running, "sale-stats-refresh", WorkPriority.STATS, block = saleStats::refreshAll)
        backgroundWorkLauncher.launchSingleFlight(exportRunning, "addon-community-export", WorkPriority.STATS, block = communityExport::exportAll)
    }
}
