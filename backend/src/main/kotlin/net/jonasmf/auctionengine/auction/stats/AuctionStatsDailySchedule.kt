package net.jonasmf.auctionengine.auction.stats

import net.jonasmf.auctionengine.addon.export.AddonHistoryExportService
import net.jonasmf.auctionengine.schedules.BackgroundWorkLauncher
import net.jonasmf.auctionengine.schedules.WorkPriority
import net.jonasmf.auctionengine.config.BlizzardApiProperties
import net.jonasmf.auctionengine.domain.realm.AuctionHouse
import net.jonasmf.auctionengine.auction.snapshot.AuctionHouseService
import net.jonasmf.auctionengine.auction.stats.AuctionStatsDailyService
import net.jonasmf.auctionengine.auction.resolveZone
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinInstant

@Component
class AuctionStatsDailySchedule(
    private val properties: BlizzardApiProperties,
    private val auctionHouseService: AuctionHouseService,
    private val auctionStatsDailyService: AuctionStatsDailyService,
    private val backgroundWorkLauncher: BackgroundWorkLauncher,
    private val addonHistoryExport: AddonHistoryExportService,
) {
    private val log = LoggerFactory.getLogger(AuctionStatsDailySchedule::class.java)
    private val updateRunning = AtomicBoolean(false)
    private val firstUpdateDate = LocalDate.of(2026, 1, 1)

    @Scheduled(
        fixedDelayString = "\${app.scheduling.daily-price-stats-delay:PT5M}",
        initialDelayString = "\${app.scheduling.initial-delay:PT30S}",
    )
    fun updateDailyPriceStatistics() {
        backgroundWorkLauncher.launchSingleFlight(updateRunning, "daily-price-statistics-update", WorkPriority.STATS) {
            log.info("Starting daily price statistics update for configured regions {}.", properties.configuredRegions)
            properties.configuredRegions.forEach { region ->
                val auctionHouses = auctionHouseService.findAllByRegion(region)
                if (auctionHouses.isEmpty()) {
                    log.info("No auction houses found for daily price statistics update in region {}.", region)
                    return@forEach
                }

                log.info(
                    "Found {} auction houses for daily price statistics update in region {}.",
                    auctionHouses.size,
                    region,
                )
                auctionHouses.forEach(::updateAuctionHouse)
            }
            log.info("Completed daily price statistics update for configured regions {}.", properties.configuredRegions)
        }
    }

    private fun updateAuctionHouse(auctionHouse: AuctionHouse) {
        val connectedRealmId = auctionHouse.connectedId.takeIf { it != 0 } ?: auctionHouse.id
        if (connectedRealmId == null || connectedRealmId == 0) {
            log.warn("Skipping daily price statistics update for auction house without connected realm id.")
            return
        }

        val zone = auctionHouse.resolveZone()
        val lastUpdatedDate =
            auctionHouse.lastDailyPriceUpdate
                ?.toJavaInstant()
                ?.atZone(zone)
                ?.toLocalDate()
                ?: firstUpdateDate.minusDays(1)
        val endDate = LocalDate.now(zone).minusDays(1)

        try {
            val result =
                auctionStatsDailyService.updateForDate(
                    connectedRealmId = connectedRealmId,
                    lastUpdated = lastUpdatedDate,
                    endDate = endDate,
                )
            val lastProcessedDate = result.lastProcessedDate
            if (lastProcessedDate == null) {
                log.info(
                    "No daily price statistics update needed for connected realm {}, last updated date {}, end date {}, zone {}.",
                    connectedRealmId,
                    lastUpdatedDate,
                    endDate,
                    zone,
                )
                return
            }

            val marker = lastProcessedDate.atStartOfDay(zone).toInstant().toKotlinInstant()
            auctionHouseService.updateLastDailyPriceUpdate(connectedRealmId, marker)
            addonHistoryExport.requestExport(connectedRealmId, auctionHouse.region, auctionHouse.gameVersion)
            log.info(
                "Updated daily price statistics marker for connected realm {} to local date {} in zone {} after {} rows.",
                connectedRealmId,
                lastProcessedDate,
                zone,
                result.updatedRows,
            )
        } catch (exception: Exception) {
            log.error(
                "Failed daily price statistics update for connected realm {} from date {} to {} in zone {}.",
                connectedRealmId,
                lastUpdatedDate,
                endDate,
                zone,
                exception,
            )
        }
    }
}
