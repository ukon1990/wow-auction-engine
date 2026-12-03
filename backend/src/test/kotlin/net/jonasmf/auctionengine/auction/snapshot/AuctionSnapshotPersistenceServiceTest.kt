package net.jonasmf.auctionengine.auction.snapshot

import jakarta.transaction.Transactional
import net.jonasmf.auctionengine.config.IntegrationTestBase
import net.jonasmf.auctionengine.constant.AuctionTimeLeft
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.dbo.rds.auction.Auction
import net.jonasmf.auctionengine.dbo.rds.auction.AuctionPrice
import net.jonasmf.auctionengine.dbo.rds.realm.AuctionHouse
import net.jonasmf.auctionengine.dbo.rds.realm.ConnectedRealm
import net.jonasmf.auctionengine.dbo.rds.realm.ConnectedRealmUpdateHistory
import net.jonasmf.auctionengine.integration.blizzard.dto.Link
import net.jonasmf.auctionengine.integration.blizzard.dto.Links
import net.jonasmf.auctionengine.auction.dto.AuctionDTO
import net.jonasmf.auctionengine.auction.dto.AuctionData
import net.jonasmf.auctionengine.auction.dto.AuctionItemDTO
import net.jonasmf.auctionengine.auction.repository.AuctionRepository
import net.jonasmf.auctionengine.realm.repository.ConnectedRealmRepository
import net.jonasmf.auctionengine.testsupport.writeJsonToDisk
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AuctionSnapshotPersistenceServiceTest : IntegrationTestBase() {
    @Autowired
    lateinit var service: AuctionSnapshotPersistenceService

    @Autowired
    lateinit var realmService: ConnectedRealmRepository

    @Autowired
    lateinit var auctionRepository: AuctionRepository

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    @Nested
    open inner class SaveSnapshot {
        @Transactional
        @Test
        open fun `Can save snapshot to the database`() {
            val realm = createRealm(9_999)
            val lastModified = ZonedDateTime.of(2026, 5, 25, 5, 0, 0, 0, ZoneOffset.UTC)
            val auctions =
                listOf(
                    AuctionDTO(
                        id = 1,
                        item = AuctionItemDTO(id = 82800),
                        bid = null,
                        unit_price = 99,
                        buyout = null,
                        time_left = AuctionTimeLeft.SHORT,
                        quantity = 30,
                    ),
                    AuctionDTO(
                        id = 2,
                        item = AuctionItemDTO(id = 82800),
                        bid = 100,
                        unit_price = 1,
                        buyout = null,
                        time_left = AuctionTimeLeft.SHORT,
                        quantity = 6,
                    ),
                    AuctionDTO(
                        id = 3,
                        item = AuctionItemDTO(id = 82800),
                        bid = null,
                        unit_price = 2,
                        buyout = null,
                        time_left = AuctionTimeLeft.LONG,
                        quantity = 3,
                    ),
                    AuctionDTO(
                        id = 4,
                        item = AuctionItemDTO(id = 82800),
                        bid = null,
                        unit_price = 3,
                        buyout = null,
                        time_left = AuctionTimeLeft.SHORT,
                        quantity = 7,
                    ),
                    AuctionDTO(
                        id = 5,
                        item = AuctionItemDTO(id = 82800),
                        bid = 11,
                        unit_price = 4,
                        buyout = null,
                        time_left = AuctionTimeLeft.SHORT,
                        quantity = 5,
                    ),
                    AuctionDTO(
                        id = 7,
                        item = AuctionItemDTO(id = 82800),
                        bid = 5,
                        unit_price = null,
                        buyout = null,
                        time_left = AuctionTimeLeft.SHORT,
                        quantity = 1,
                    ),
                    AuctionDTO(
                        id = 8,
                        item = AuctionItemDTO(id = 200),
                        bid = 11,
                        unit_price = 4,
                        buyout = null,
                        time_left = AuctionTimeLeft.SHORT,
                        quantity = 5,
                    ),
                    AuctionDTO(
                        id = 9,
                        item = AuctionItemDTO(id = 201),
                        bid = 50,
                        unit_price = null,
                        buyout = null,
                        time_left = AuctionTimeLeft.SHORT,
                        quantity = 1,
                    ),
                )
            val auctionFile =
                createFileForAuctions(
                    auctions = auctions,
                )
            var result =
                AuctionSnapshotPersistenceSummary(
                    0,
                    0,
                    Pair<MutableList<Auction>, MutableList<AuctionPrice>>(
                        mutableListOf(),
                        mutableListOf(),
                    ),
                    ConnectedRealmUpdateHistory(
                        id = 0L,
                        auctionCount = 0,
                        lastModified = null,
                        updateTimestamp = null,
                        completedTimestamp = null,
                        connectedRealm = realm,
                    ),
                )
            if (auctionFile?.fileName != null) {
                result = service.saveSnapshot(auctionFile.toAbsolutePath(), realm, lastModified)!!
            }

            val auctionsFromDb = auctionRepository.findAll().toList()
            val firstItem = result.groupedResult.first.single { it.itemId == 82800 }
            val onlyBidItem = result.groupedResult.first.single { it.itemId == 201 }
            assertEquals(8, auctions.size)
            assertEquals(1, firstItem.buyout)
            assertEquals(5, firstItem.bid)
            assertEquals(2, firstItem.p25)
            assertEquals(4, firstItem.p75)
            assertEquals(52, firstItem.quantity)
            assertNull(onlyBidItem.buyout)
            assertEquals(50, onlyBidItem.bid)
            assertNull(onlyBidItem.p25)
            assertNull(onlyBidItem.p75)
            assertEquals(8, result.processedAuctions)
            assertEquals(8, result.updateHistory.auctionCount)
            assertEquals(3, result.uniqueItems)
            assertEquals(3, auctionsFromDb.size)
            assertEquals(
                8,
                jdbcTemplate.queryForObject(
                    "SELECT auction_count FROM connected_realm_update_history WHERE id = ?",
                    Int::class.java,
                    result.updateHistory.id,
                ),
            )
            assertEquals(
                1,
                jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM connected_realm_update_history WHERE connected_realm_id = ?",
                    Int::class.java,
                    realm.id,
                ),
            )
            assertEquals(
                0,
                jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM auction WHERE buyout = 0 OR p25 = 0 OR p75 = 0",
                    Int::class.java,
                ),
            )
            assertEquals(
                0,
                jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM auction_price WHERE buyout = 0",
                    Int::class.java,
                ),
            )
            assertEquals(
                2,
                jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM auction_price WHERE id IN (7, 9) AND buyout IS NULL",
                    Int::class.java,
                ),
            )
        }
    }

    @Nested
    inner class CheapestListing {
        private val firstSnapshot = ZonedDateTime.of(2026, 5, 25, 5, 0, 0, 0, ZoneOffset.UTC)

        @Test
        fun `keeps cheapest_since while the same auction stays the cheapest`() {
            val realm = createRealm(9_998)
            saveSnapshot(realm, firstSnapshot, listOf(listing(id = 21, price = 100), listing(id = 22, price = 300)))
            saveSnapshot(realm, firstSnapshot.plusHours(1), listOf(listing(id = 21, price = 100), listing(id = 23, price = 200)))

            assertEquals(21L to 1, cheapestListingAndAgeHours(realm.id))
        }

        @Test
        fun `resets cheapest_since when another auction becomes the cheapest`() {
            val realm = createRealm(9_997)
            saveSnapshot(realm, firstSnapshot, listOf(listing(id = 31, price = 100)))
            saveSnapshot(realm, firstSnapshot.plusHours(1), listOf(listing(id = 31, price = 100)))
            saveSnapshot(realm, firstSnapshot.plusHours(2), listOf(listing(id = 32, price = 150)))

            assertEquals(32L to 0, cheapestListingAndAgeHours(realm.id))
        }

        @Test
        fun `resets cheapest_since when units of the cheapest commodity listing were bought`() {
            val realm = createRealm(9_996)
            saveSnapshot(realm, firstSnapshot, listOf(listing(id = 41, price = 100, quantity = 50)))
            saveSnapshot(realm, firstSnapshot.plusHours(1), listOf(listing(id = 41, price = 100, quantity = 50)))
            saveSnapshot(realm, firstSnapshot.plusHours(2), listOf(listing(id = 41, price = 100, quantity = 30)))

            assertEquals(41L to 0, cheapestListingAndAgeHours(realm.id))
        }

        @Test
        fun `keeps cheapest_since while the cheapest commodity listing keeps its units`() {
            val realm = createRealm(9_995)
            saveSnapshot(realm, firstSnapshot, listOf(listing(id = 51, price = 100, quantity = 50)))
            saveSnapshot(realm, firstSnapshot.plusHours(2), listOf(listing(id = 51, price = 100, quantity = 50)))

            assertEquals(51L to 2, cheapestListingAndAgeHours(realm.id))
        }

        private fun listing(
            id: Long,
            price: Long,
            quantity: Int = 1,
        ) = AuctionDTO(
            id = id,
            item = AuctionItemDTO(id = 82800),
            bid = null,
            unit_price = price,
            buyout = null,
            time_left = AuctionTimeLeft.LONG,
            quantity = quantity,
        )

        private fun saveSnapshot(
            realm: ConnectedRealm,
            lastModified: ZonedDateTime,
            auctions: List<AuctionDTO>,
        ) {
            val file = requireNotNull(createFileForAuctions(auctions, "auctions-${realm.id}-${lastModified.hour}"))
            service.saveSnapshot(file.toAbsolutePath(), realm, lastModified)
        }

        private fun cheapestListingAndAgeHours(connectedRealmId: Int): Pair<Long, Int> =
            jdbcTemplate.queryForObject(
                """
                SELECT cheapest_auction_id, TIMESTAMPDIFF(HOUR, cheapest_since, last_seen) AS age_hours
                FROM auction
                WHERE connected_realm_id = ? AND item_id = 82800
                """.trimIndent(),
                { rs, _ -> rs.getLong("cheapest_auction_id") to rs.getInt("age_hours") },
                connectedRealmId,
            )!!
    }

    @Nested
    inner class Sales {
        private val firstSnapshot = ZonedDateTime.of(2026, 5, 25, 5, 0, 0, 0, ZoneOffset.UTC)
        private val listings = listOf(listing(61, price = 100, quantity = 50), listing(62, price = 150, quantity = 5))

        /** A listing of another item, so a snapshot without item 82800 is not an empty (skipped) one. */
        private val otherItem = AuctionDTO(69, AuctionItemDTO(id = 82801), 1, unit_price = 1, buyout = null, time_left = AuctionTimeLeft.LONG)

        @Test
        fun `skips an empty snapshot, keeping the previous one latest and recording no sales`() {
            val realm = createRealm(-9_991)
            saveSnapshot(realm, firstSnapshot, listings)
            saveSnapshot(realm, firstSnapshot.plusHours(1), emptyList())

            assertEquals(emptyList<SaleCounts>(), sales(realm.id))
            assertEquals(
                1,
                jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM connected_realm_update_history WHERE connected_realm_id = ?",
                    Int::class.java,
                    realm.id,
                ),
            )
        }

        @Test
        fun `records what left a commodity house since the previous snapshot`() {
            val realm = createRealm(-9_994)
            saveSnapshot(realm, firstSnapshot, listings + listing(63, price = 90, quantity = 4, timeLeft = AuctionTimeLeft.SHORT))
            // 20 units of the cheapest listing were bought, the pricier listing 62 was cancelled, 63 expired.
            saveSnapshot(realm, firstSnapshot.plusHours(1), listOf(listing(61, price = 100, quantity = 30)))
            // The rest of listing 61 sells an hour later, on the same day.
            saveSnapshot(realm, firstSnapshot.plusHours(2), listOf(otherItem))

            assertEquals(listOf(SaleCounts(sold = 50, expired = 4, cancelled = 5, soldValue = 5_000)), sales(realm.id))
        }

        @Test
        fun `records nothing when the previous snapshot is too old to compare`() {
            val realm = createRealm(-9_993)
            saveSnapshot(realm, firstSnapshot, listings)
            saveSnapshot(realm, firstSnapshot.plusHours(3), listOf(otherItem))

            assertEquals(emptyList<SaleCounts>(), sales(realm.id))
        }

        @Test
        fun `saving the same snapshot again does not count its sales twice`() {
            val realm = createRealm(-9_992)
            saveSnapshot(realm, firstSnapshot, listings)
            repeat(2) { saveSnapshot(realm, firstSnapshot.plusHours(1), listOf(listing(62, price = 150, quantity = 5))) }

            assertEquals(listOf(SaleCounts(sold = 50, soldValue = 5_000)), sales(realm.id))
        }

        private fun listing(
            id: Long,
            price: Long,
            quantity: Int,
            timeLeft: AuctionTimeLeft = AuctionTimeLeft.LONG,
        ) = AuctionDTO(id, AuctionItemDTO(id = 82800), quantity, unit_price = price, buyout = null, time_left = timeLeft)

        private fun saveSnapshot(
            realm: ConnectedRealm,
            lastModified: ZonedDateTime,
            auctions: List<AuctionDTO>,
        ) {
            val file = requireNotNull(createFileForAuctions(auctions, "sales-${realm.id}-${lastModified.hour}"))
            service.saveSnapshot(file.toAbsolutePath(), realm, lastModified)
        }

        private fun sales(connectedRealmId: Int): List<SaleCounts> =
            jdbcTemplate.query(
                """
                SELECT s.sold_quantity, s.expired_quantity, s.cancelled_quantity, s.sold_value
                FROM auction_sale_daily s JOIN auction a ON a.id = s.auction_id
                WHERE a.connected_realm_id = ? AND s.`date` = '2026-05-25'
                """.trimIndent(),
                { rs, _ -> SaleCounts(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getLong(4)) },
                connectedRealmId,
            )
    }

    private fun createFileForAuctions(
        auctions: List<AuctionDTO>,
        fileName: String = "auctions",
    ) = writeJsonToDisk(
        fileName,
        AuctionData(
            _links = Links(Link(href = "")),
            auctions = auctions,
        ),
    )

    private fun createRealm(id: Int) =
        realmService.save(
            ConnectedRealm(
                id = id,
                auctionHouse =
                    AuctionHouse(
                        connectedId = id,
                        region = Region.Europe,
                        lastModified = null,
                        lastRequested = null,
                        nextUpdate = Instant.EPOCH,
                        lowestDelay = 60,
                        avgDelay = 60,
                        highestDelay = 60,
                        updateAttempts = 0,
                    ),
                realms = mutableListOf(),
            ),
        )
}
