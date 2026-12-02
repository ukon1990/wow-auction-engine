package net.jonasmf.auctionengine.auction.snapshot

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.dbo.rds.realm.ConnectedRealm
import net.jonasmf.auctionengine.auction.repository.AuctionHouseStateRepository
import net.jonasmf.auctionengine.realm.repository.ConnectedRealmUpdateHistoryRepository
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.data.jpa.domain.AbstractPersistable_.id
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.OffsetDateTime
import kotlin.math.min
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import net.jonasmf.auctionengine.auction.repository.AuctionHouseRepository as AuctionHouseEntityRepository

@Service
class AuctionHouseService(
    val repository: AuctionHouseStateRepository,
    private val auctionHouseEntityRepository: AuctionHouseEntityRepository,
    private val connectedRealmUpdateHistoryRepository: ConnectedRealmUpdateHistoryRepository,
) {
    companion object {
        private const val DEFAULT_DELAY_MINUTES = 45L
        private const val MINIMUM_DELAY_FLOOR_MINUTES = 30L
        private const val MAXIMUM_DELAY_CEILING_MINUTES = 120L

        /**
         * Blizzard publishes hourly. Scheduling further out would only ever observe that longer gap again (after a
         * pause, or for a new house), so the learned delay could never come back down.
         */
        private const val MAXIMUM_NEXT_UPDATE_MINUTES = 60L
    }

    val log: Logger = LoggerFactory.getLogger(this.javaClass)

    fun createIfMissing(connectedRealm: ConnectedRealm) {
        if (connectedRealm.realms.isEmpty()) return

        val seededAt = Instant.fromEpochSeconds(0L).toJavaInstant()
        val region =
            connectedRealm.realms
                .first()
                .region.type
        val auctionHouse =
            auctionHouseEntityRepository
                .findByConnectedId(connectedRealm.id)
                .orElse(connectedRealm.auctionHouse)

        auctionHouse?.let {
            it.connectedId = connectedRealm.id
            it.region = region
            it.lastModified = auctionHouse.lastModified ?: seededAt
            it.nextUpdate = auctionHouse.nextUpdate ?: seededAt
            it.lowestDelay = auctionHouse.lowestDelay
            it.avgDelay = auctionHouse.avgDelay
            it.highestDelay = auctionHouse.highestDelay
            it.updateAttempts = auctionHouse.updateAttempts
        }

        try {
            auctionHouse?.autoUpdate = true
            val savedAuctionHouse = auctionHouseEntityRepository.save(auctionHouse)
            if (savedAuctionHouse !== null && connectedRealm.auctionHouse.id != savedAuctionHouse.id) {
                connectedRealm.auctionHouse = savedAuctionHouse
            }
        } catch (e: Exception) {
            log.error("Error creating a new Auction House for $id", e)
        }
    }

    fun updateTimes(
        id: Int,
        newLastModified: Instant?,
        isSuccess: Boolean,
    ) {
        val auctionHouse = repository.findById(id) ?: return

        if (isSuccess && newLastModified != null) {
            auctionHouse.lastModified = newLastModified
            auctionHouse.updateAttempts = 0
            repository.save(auctionHouse)

            val (lowestDelay, avgDelay, highestDelay) = getUpdateStats(id)
            auctionHouse.lowestDelay = lowestDelay
            auctionHouse.avgDelay = avgDelay
            auctionHouse.highestDelay = highestDelay
            auctionHouse.nextUpdate = newLastModified.plus(min(lowestDelay, MAXIMUM_NEXT_UPDATE_MINUTES).minutes)
        } else {
            val now = Clock.System.now()
            auctionHouse.updateAttempts += 1
            val retryDelayMinutes = min(auctionHouse.updateAttempts * 2, 30)
            val jitter = (0..1).random().toLong()

            auctionHouse.nextUpdate = now.plus(retryDelayMinutes.minutes + jitter.minutes)
        }

        repository.save(auctionHouse)
    }

    /**
     * Returns the min, avg and max delay summary based on successful snapshot rows from the past 72 hours.
     */
    private fun getUpdateStats(id: Int): Triple<Long, Long, Long> {
        val stats = connectedRealmUpdateHistoryRepository.findDelayStatsByConnectedId(id)
        // All three values get the floor and ceiling: after a pause the only interval in the window is the pause
        // itself. Scheduling caps the lowest delay further (MAXIMUM_NEXT_UPDATE_MINUTES).
        val lowestDelay =
            stats.getMinDelayMinutes()?.coerceIn(MINIMUM_DELAY_FLOOR_MINUTES, MAXIMUM_DELAY_CEILING_MINUTES)
                ?: DEFAULT_DELAY_MINUTES
        val avgDelay =
            stats.getAvgDelayMinutes()?.coerceIn(MINIMUM_DELAY_FLOOR_MINUTES, MAXIMUM_DELAY_CEILING_MINUTES)
                ?: DEFAULT_DELAY_MINUTES
        val highestDelay =
            stats.getMaxDelayMinutes()?.coerceIn(MINIMUM_DELAY_FLOOR_MINUTES, MAXIMUM_DELAY_CEILING_MINUTES)
                ?: DEFAULT_DELAY_MINUTES

        return Triple(lowestDelay, avgDelay, highestDelay)
    }

    fun findAllByRegion(region: Region) = repository.findAllByRegion(region)

    fun findAll() = repository.findAll()

    fun findById(id: Int) = repository.findById(id)

    @Transactional
    fun updateLastDailyPriceUpdate(
        connectedRealmId: Int,
        lastDailyPriceUpdate: Instant,
    ): Int =
        auctionHouseEntityRepository.updateLastDailyPriceUpdate(
            connectedRealmId,
            lastDailyPriceUpdate.toJavaInstant(),
        )

    @Transactional
    fun updateLastTsmRegionSync(
        connectedRealmId: Int,
        lastTsmRegionSync: Instant,
    ): Int =
        auctionHouseEntityRepository.updateLastTsmRegionSync(
            connectedRealmId,
            lastTsmRegionSync.toJavaInstant(),
        )

    @Transactional
    fun updateLastHistoryDeleted(
        connectedRealmId: Int,
        lastDeletedTime: OffsetDateTime,
    ) = auctionHouseEntityRepository.updateLastHistoryDeleteEvent(connectedRealmId, lastDeletedTime.toInstant())

    @Transactional
    fun updateLastDailyHistoryDeleted(
        connectedRealmId: Int,
        lastDeletedTime: OffsetDateTime,
    ) = auctionHouseEntityRepository.updateLastHistoryDeleteEventDaily(connectedRealmId, lastDeletedTime.toInstant())

    fun getReadyForUpdate(
        region: Region,
        gameVersion: GameVersion,
    ) = repository.findReadyForUpdateByRegionAndAutoUpdate(region, gameVersion)

    fun getReadyForHourlyStatsCleanup(hourlyTTL: OffsetDateTime) =
        repository.findAllByLastHistoryDeleteEventBefore(hourlyTTL)

    fun getReadyForDailyStatsCleanup(dailyTTL: OffsetDateTime) =
        repository.findAllByLastHistoryDeleteEventDailyBefore(dailyTTL)
}
