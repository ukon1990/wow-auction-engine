package net.jonasmf.auctionengine.auction.repository

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.ZoneOffset

data class FactionPriceRow(
    val connectedRealmId: Int,
    val price: Long?,
    val quantity: Long?,
    val previousPrice: Long?,
    val lastModified: Instant?,
)

/** Prices of one item on every WoW Forever house of a ruleset; each house merges its realm and commodity side. */
@Repository
class FactionPriceRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    /**
     * Lowest buyout and total quantity in each house's latest snapshot, plus the lowest price at the same hour one
     * day earlier (Forever houses keep their hourly stats in UTC, like `last_modified`). [variantKeys] is empty for
     * the item-wide rollup, else bonus key, modifier key and pet species id.
     */
    fun loadItemPrices(
        houseIds: List<Int>,
        itemId: Int,
        variantKeys: List<Any>,
    ): List<FactionPriceRow> {
        if (houseIds.isEmpty()) return emptyList()
        val sides = houseIds.flatMap { listOf(it, -it) }
        val inSides = sides.joinToString(",") { "?" }
        val inHouses = houseIds.joinToString(",") { "?" }
        val auctionVariant =
            if (variantKeys.isEmpty()) "" else "AND a.bonus_key = ? AND a.modifier_key = ? AND COALESCE(a.pet_species_id, -1) = ?"
        val statsVariant =
            if (variantKeys.isEmpty()) "" else "AND s.bonus_key = ? AND s.modifier_key = ? AND s.pet_species_id = ?"
        val previousPrice = (0..23).joinToString(" ", "CASE HOUR(ah.last_modified) ", " END") { "WHEN $it THEN s.price%02d".format(it) }
        // One equality lookup per side: `IN (cr.id, -cr.id)` makes MariaDB scan the whole table.
        fun previousSide(side: String) =
            "(SELECT MIN($previousPrice) FROM auction_stats_hourly s WHERE s.connected_realm_id = $side " +
                "AND s.date = DATE(ah.last_modified) - INTERVAL 1 DAY AND s.item_id = ? $statsVariant)"
        val sql =
            """
            WITH latest AS (
                SELECT connected_realm_id, MAX(id) AS update_history_id
                FROM connected_realm_update_history
                WHERE connected_realm_id IN ($inSides)
                GROUP BY connected_realm_id
            ),
            current_prices AS (
                SELECT ABS(a.connected_realm_id) AS house_id, MIN(a.buyout) AS price, SUM(a.quantity) AS quantity
                FROM auction a
                    JOIN latest l ON l.connected_realm_id = a.connected_realm_id AND l.update_history_id = a.update_history_id
                WHERE a.item_id = ? AND a.buyout IS NOT NULL $auctionVariant
                GROUP BY ABS(a.connected_realm_id)
            )
            SELECT
                cr.id AS house_id,
                cp.price,
                cp.quantity,
                ah.last_modified,
                LEAST(COALESCE(${previousSide("cr.id")}, ${previousSide("-cr.id")}),
                      COALESCE(${previousSide("-cr.id")}, ${previousSide("cr.id")})) AS previous_price
            FROM connected_realm cr
                JOIN auction_house ah ON ah.id = cr.auction_house_id
                LEFT JOIN current_prices cp ON cp.house_id = cr.id
            WHERE cr.id IN ($inHouses)
            """.trimIndent()
        val previousParams = listOf<Any>(itemId) + variantKeys
        val params = sides + itemId + variantKeys + List(4) { previousParams }.flatten() + houseIds
        return jdbcTemplate.query(sql, { rs, _ ->
            FactionPriceRow(
                connectedRealmId = rs.getInt("house_id"),
                price = rs.getObject("price")?.let { (it as Number).toLong() },
                quantity = rs.getObject("quantity")?.let { (it as Number).toLong() },
                previousPrice = rs.getObject("previous_price")?.let { (it as Number).toLong() },
                lastModified = rs.getTimestamp("last_modified")?.toLocalDateTime()?.toInstant(ZoneOffset.UTC),
            )
        }, *params.toTypedArray())
    }
}
