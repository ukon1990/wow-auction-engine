package net.jonasmf.auctionengine.auction.repository

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.dbo.rds.realm.AuctionHouse
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.Optional

@Repository
interface AuctionHouseRepository : JpaRepository<AuctionHouse, Int> {
    fun findByConnectedId(connectedId: Int): Optional<AuctionHouse>

    fun findAllByConnectedIdIn(connectedIds: Collection<Int>): List<AuctionHouse>

    fun findAllByRegion(region: Region): List<AuctionHouse>

    fun findAllByRegionAndGameVersionAndNextUpdateLessThanEqualAndAutoUpdateOrderByNextUpdateAsc(
        region: Region,
        gameVersion: GameVersion,
        nextUpdate: Instant,
        autoUpdate: Boolean,
        pageable: Pageable,
    ): List<AuctionHouse>

    fun findAllByLastHistoryDeleteEventBefore(lastHistoryDeleteEvent: Instant): List<AuctionHouse>

    fun findAllByLastHistoryDeleteEventDailyBefore(lastHistoryDeleteEventDaily: Instant): List<AuctionHouse>

    @Modifying
    @Transactional
    @Query(
        """
        UPDATE AuctionHouse a
        SET a.lastDailyPriceUpdate = :lastDailyPriceUpdate
        WHERE a.connectedId = :connectedId
        """,
    )
    fun updateLastDailyPriceUpdate(
        @Param("connectedId") connectedId: Int,
        @Param("lastDailyPriceUpdate") lastDailyPriceUpdate: Instant,
    ): Int

    @Modifying
    @Transactional
    @Query(
        """
        UPDATE AuctionHouse a
        SET a.lastTsmRegionSync = :lastTsmRegionSync
        WHERE a.connectedId = :connectedId
        """,
    )
    fun updateLastTsmRegionSync(
        @Param("connectedId") connectedId: Int,
        @Param("lastTsmRegionSync") lastTsmRegionSync: Instant,
    ): Int

    @Modifying
    @Transactional
    @Query(
        """
        UPDATE AuctionHouse a
        SET a.lastHistoryDeleteEvent = :lastHistoryDeleteEvent
        WHERE a.connectedId = :connectedRealmId
    """,
    )
    fun updateLastHistoryDeleteEvent(
        connectedRealmId: Int,
        lastHistoryDeleteEvent: Instant,
    ): Int

    @Modifying
    @Transactional
    @Query(
        """
        UPDATE AuctionHouse a
        SET a.lastAuctionPriceDeleteEvent = :lastAuctionPriceDeleteEvent
        WHERE a.connectedId = :connectedRealmId
    """,
    )
    fun updateLastAuctionPriceDeleteEvent(
        connectedRealmId: Int,
        lastAuctionPriceDeleteEvent: Instant,
    ): Int

    @Modifying
    @Transactional
    @Query(
        """
        UPDATE AuctionHouse a
        SET a.lastHistoryDeleteEventDaily = :lastHistoryDeleteEventDaily
        WHERE a.connectedId = :connectedRealmId
    """,
    )
    fun updateLastHistoryDeleteEventDaily(
        connectedRealmId: Int,
        lastHistoryDeleteEventDaily: Instant,
    ): Int
}
