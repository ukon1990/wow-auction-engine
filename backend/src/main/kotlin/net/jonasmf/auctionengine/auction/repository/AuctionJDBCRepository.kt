package net.jonasmf.auctionengine.auction.repository

import net.jonasmf.auctionengine.dbo.rds.auction.Auction
import net.jonasmf.auctionengine.dbo.rds.auction.AuctionPrice
import net.jonasmf.auctionengine.dbo.rds.realm.ConnectedRealmUpdateHistory
import net.jonasmf.auctionengine.repository.JdbcBatchSupport.maxRowsPerStatement
import net.jonasmf.auctionengine.repository.JdbcBatchSupport.rowPlaceholders
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.sql.Timestamp
import java.time.OffsetDateTime

@Repository
class AuctionJDBCRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    @Transactional
    fun upsertAuctions(auctions: Collection<Auction>): Int {
        if (auctions.isEmpty()) return 0
        var totalRows = 0
        val columnCount = 21
        auctions
            .sortedWith(compareBy(Auction::id, Auction::id))
            .chunked(maxRowsPerStatement(columnCount))
            .forEach { chunk ->
                val sql =
                    """
                    INSERT INTO auction (
                        id,
                        connected_realm_id,
                        item_id,
                        context,
                        pet_breed_id,
                        pet_species_id,
                        pet_quality_id,
                        pet_level,
                        modifier_key,
                        bonus_key,
                        buyout,
                        bid,
                        p25,
                        p75,
                        quantity,
                        first_seen,
                        last_seen,
                        update_history_id,
                        cheapest_auction_id,
                        cheapest_quantity,
                        cheapest_since
                    ) VALUES ${rowPlaceholders(chunk.size, columnCount)}
                    ON DUPLICATE KEY UPDATE
                        buyout = VALUES(buyout),
                        bid = VALUES(bid),
                        p25 = VALUES(p25),
                        p75 = VALUES(p75),
                        quantity = VALUES(quantity),
                        last_seen = VALUES(last_seen),
                        update_history_id = VALUES(update_history_id),
                        -- MariaDB applies these left to right: compare with the stored id and quantity before
                        -- replacing them. A partially bought commodity keeps its id but loses units: it is selling.
                        cheapest_since = IF(
                            cheapest_auction_id <=> VALUES(cheapest_auction_id)
                                AND NOT COALESCE(VALUES(cheapest_quantity) < cheapest_quantity, FALSE),
                            cheapest_since,
                            VALUES(cheapest_since)
                        ),
                        cheapest_auction_id = VALUES(cheapest_auction_id),
                        cheapest_quantity = VALUES(cheapest_quantity)
                    """.trimIndent()
                val params =
                    ArrayList<Any?>(chunk.size * columnCount).apply {
                        chunk.forEach { auction ->
                            add(auction.id)
                            add(auction.connectedRealm.id)
                            add(auction.itemId)
                            add(auction.context)
                            add(auction.petBreedId)
                            add(auction.petSpeciesId)
                            add(auction.petQualityId)
                            add(auction.petLevel)
                            add(auction.modifierKey)
                            add(auction.bonusKey)
                            add(auction.buyout)
                            add(auction.bid)
                            add(auction.p25)
                            add(auction.p75)
                            add(auction.quantity)
                            add(auction.firstSeen?.toSqlTimestamp())
                            add(auction.lastSeen?.toSqlTimestamp())
                            add(auction.updateHistory.id)
                            add(auction.cheapestAuctionId)
                            add(auction.cheapestQuantity)
                            add(auction.cheapestSince?.toSqlTimestamp())
                        }
                    }
                totalRows += jdbcTemplate.update(sql, *params.toTypedArray())
            }
        return totalRows
    }

    @Transactional
    fun upsertAuctionPrices(
        auctions: Collection<AuctionPrice>,
        updateHistory: ConnectedRealmUpdateHistory,
    ): Int {
        if (auctions.isEmpty()) return 0
        var totalRows = 0
        val columnCount = 8
        auctions
            .sortedWith(compareBy(AuctionPrice::id, AuctionPrice::id))
            .chunked(maxRowsPerStatement(columnCount))
            .forEach { chunk ->
                val sql = // Fetch auction id via query
                    """
                    INSERT INTO auction_price (
                        id,
                        auction_id,
                        buyout,
                        bid,
                        quantity,
                        last_modified,
                        update_history_id,
                        time_left
                    ) VALUES ${rowPlaceholders(chunk.size, columnCount)}
                    ON DUPLICATE KEY UPDATE
                        buyout = VALUES(buyout),
                        bid = VALUES(bid),
                        quantity = VALUES(quantity),
                        last_modified = VALUES(last_modified),
                        update_history_id = VALUES(update_history_id),
                        time_left = VALUES(time_left)
                    """.trimIndent()
                val params =
                    ArrayList<Any?>(chunk.size * columnCount).apply {
                        chunk.forEach { auction ->
                            add(auction.id)
                            add(auction.auction.id)
                            add(auction.buyout)
                            add(auction.bid)
                            add(auction.quantity)
                            add(auction.lastModified)
                            add(updateHistory.id)
                            add(auction.timeLeft?.ordinal)
                        }
                    }
                totalRows += jdbcTemplate.update(sql, *params.toTypedArray())
            }
        return totalRows
    }
}

private fun OffsetDateTime.toSqlTimestamp(): Timestamp = Timestamp.from(toInstant())
