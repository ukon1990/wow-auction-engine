package net.jonasmf.auctionengine.auction.snapshot

import net.jonasmf.auctionengine.config.BlizzardApiProperties
import net.jonasmf.auctionengine.schedules.WorkPriority
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.health.RuntimeHealthTracker
import net.jonasmf.auctionengine.schedules.BackgroundWorkLauncher
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.atomic.AtomicBoolean

@Component
class AuctionHouseSchedule(
    private val properties: BlizzardApiProperties,
    private val blizzardAuctionService: BlizzardAuctionService,
    private val auctionHouseService: AuctionHouseService,
    private val runtimeHealthTracker: RuntimeHealthTracker,
    private val backgroundWorkLauncher: BackgroundWorkLauncher,
) {
    val logger: Logger = LoggerFactory.getLogger(AuctionHouseSchedule::class.java)
    private val retailBatchRunning = AtomicBoolean(false)
    private val foreverBatchRunning = AtomicBoolean(false)
    private val classicBatchRunning = AtomicBoolean(false)

    @Scheduled(
        fixedDelayString = "PT1M",
        initialDelayString = "\${app.scheduling.initial-delay:PT30S}",
    )
    fun checkForUpdates() = runBatch(GameVersion.RETAIL, retailBatchRunning)

    /** Forever houses run in their own single-flight loop so retail never waits on Forever downloads. */
    @Scheduled(
        fixedDelayString = "PT1M",
        initialDelayString = "\${app.scheduling.initial-delay:PT30S}",
    )
    fun checkForForeverUpdates() = runBatch(GameVersion.FOREVER, foreverBatchRunning)

    /** MoP Classic realms run in their own single-flight loop as well. */
    @Scheduled(
        fixedDelayString = "PT1M",
        initialDelayString = "\${app.scheduling.initial-delay:PT30S}",
    )
    fun checkForClassicUpdates() = runBatch(GameVersion.CLASSIC, classicBatchRunning)

    private fun runBatch(
        gameVersion: GameVersion,
        running: AtomicBoolean,
    ) {
        // Only the retail batch drives the stalled-update health check.
        val health = runtimeHealthTracker.takeIf { gameVersion == GameVersion.RETAIL }
        backgroundWorkLauncher.launchSingleFlight(running, "${gameVersion.code}-auction-house-update", WorkPriority.AUCTION) {
            val startTime = System.currentTimeMillis()
            health?.markUpdateBatchStarted(properties.configuredRegions)
            try {
                val updated =
                    properties.configuredRegions.sumOf { region ->
                        health?.markUpdateBatchProgress("load-ready-auctions", region = region)
                        val houses = auctionHouseService.getReadyForUpdate(region, gameVersion)
                        if (houses.isNotEmpty()) {
                            health?.markUpdateBatchProgress("update-auctions", region = region)
                            blizzardAuctionService.updateAuctionHouses(region, houses)
                        }
                        houses.size
                    }
                if (updated > 0) {
                    val elapsed = System.currentTimeMillis() - startTime
                    logger.info("Updated {} {} auction houses in {}ms.", updated, gameVersion.code, elapsed)
                }
                health?.markUpdateBatchCompleted()
            } catch (exception: Exception) {
                health?.markUpdateBatchFailed("auction-house-schedule")
                throw exception
            }
        }
    }
}
