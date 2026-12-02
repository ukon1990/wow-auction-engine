package net.jonasmf.auctionengine.auction.repository

import net.jonasmf.auctionengine.auction.snapshot.PreviousListing
import net.jonasmf.auctionengine.auction.snapshot.SaleCounts
import net.jonasmf.auctionengine.constant.AuctionTimeLeft
import net.jonasmf.auctionengine.repository.JdbcBatchSupport.maxRowsPerStatement
import net.jonasmf.auctionengine.repository.JdbcBatchSupport.rowPlaceholders
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowCallbackHandler
import org.springframework.stereotype.Repository
import java.sql.Date
import java.time.LocalDate

/** Estimated sales per variant and day (`auction_sale_daily`), written while a snapshot is saved. */
@Repository
class AuctionSaleRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    /**
     * The house's completed snapshot just before [historyId], or null when the two cannot be compared: there is
     * none, it is more than [MAX_SNAPSHOT_GAP_MINUTES] older (listings with a long time left may have expired
     * unseen), or [historyId] was already saved once, which would count its sales twice.
     */
    fun findComparableSnapshotId(historyId: Long): Long? =
        jdbcTemplate
            .queryForList(
                """
                SELECT IF(TIMESTAMPDIFF(MINUTE, p.last_modified, n.last_modified) <= $MAX_SNAPSHOT_GAP_MINUTES, p.id, NULL)
                FROM connected_realm_update_history n
                    JOIN connected_realm_update_history p
                        ON p.connected_realm_id = n.connected_realm_id
                        AND p.last_modified < n.last_modified
                        AND p.completed_timestamp IS NOT NULL
                WHERE n.id = ? AND n.completed_timestamp IS NULL
                ORDER BY p.last_modified DESC
                LIMIT 1
                """.trimIndent(),
                Long::class.java,
                historyId,
            ).firstOrNull()

    /** Streams the listings stored by snapshot [historyId], one call of [action] per variant (`auction.id`). */
    fun forEachVariant(
        historyId: Long,
        action: (auctionId: String, listings: List<PreviousListing>) -> Unit,
    ) {
        var auctionId: String? = null
        var listings = mutableListOf<PreviousListing>()
        jdbcTemplate.query(
            { connection ->
                connection
                    .prepareStatement(
                        """
                        SELECT auction_id, id, buyout, quantity, time_left
                        FROM auction_price
                        WHERE update_history_id = ?
                        ORDER BY auction_id
                        """.trimIndent(),
                    ).apply {
                        fetchSize = STREAM_FETCH_SIZE
                        setLong(1, historyId)
                    }
            },
            RowCallbackHandler { rs ->
                val rowAuctionId = rs.getString("auction_id")
                if (rowAuctionId != auctionId) {
                    auctionId?.let { action(it, listings) }
                    auctionId = rowAuctionId
                    listings = mutableListOf()
                }
                listings +=
                    PreviousListing(
                        id = rs.getLong("id"),
                        buyout = rs.getLong("buyout").takeUnless { rs.wasNull() },
                        quantity = rs.getInt("quantity"),
                        timeLeft = rs.getInt("time_left").takeUnless { rs.wasNull() }?.let(AuctionTimeLeft.entries::get),
                    )
            },
        )
        auctionId?.let { action(it, listings) }
    }

    fun addSales(
        date: LocalDate,
        sales: Map<String, SaleCounts>,
    ): Int {
        val columnCount = 6
        val sqlDate = Date.valueOf(date)
        return sales.entries.chunked(maxRowsPerStatement(columnCount)).sumOf { chunk ->
            jdbcTemplate.update(
                """
                INSERT INTO auction_sale_daily (
                    auction_id, `date`, sold_quantity, expired_quantity, cancelled_quantity, sold_value
                ) VALUES ${rowPlaceholders(chunk.size, columnCount)}
                ON DUPLICATE KEY UPDATE
                    sold_quantity = sold_quantity + VALUES(sold_quantity),
                    expired_quantity = expired_quantity + VALUES(expired_quantity),
                    cancelled_quantity = cancelled_quantity + VALUES(cancelled_quantity),
                    sold_value = sold_value + VALUES(sold_value)
                """.trimIndent(),
                *chunk
                    .flatMap { (auctionId, counts) ->
                        listOf(auctionId, sqlDate, counts.sold, counts.expired, counts.cancelled, counts.soldValue)
                    }.toTypedArray(),
            )
        }
    }

    fun deleteBefore(
        date: LocalDate,
        batchSize: Int,
    ): Int = jdbcTemplate.update("DELETE FROM auction_sale_daily WHERE `date` < ? LIMIT ?", Date.valueOf(date), batchSize)

    private companion object {
        const val MAX_SNAPSHOT_GAP_MINUTES = 120
        const val STREAM_FETCH_SIZE = 1_000
    }
}
