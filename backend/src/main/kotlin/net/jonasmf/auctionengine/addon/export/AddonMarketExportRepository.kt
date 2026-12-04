package net.jonasmf.auctionengine.addon.export

import net.jonasmf.auctionengine.auction.repository.RecipeReagentPricingSql
import net.jonasmf.auctionengine.auction.repository.SaleMetricSql
import net.jonasmf.auctionengine.auction.repository.saleRateSql
import net.jonasmf.auctionengine.auction.repository.saleStatJoin
import net.jonasmf.auctionengine.constant.GameVersion
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.time.Instant

/** One item (or battle pet species, [petSpeciesId] > 0) of a house's latest snapshot. */
data class AddonMarketRow(
    val itemId: Int,
    val petSpeciesId: Int,
    val minBuyout: Long,
    val quantity: Long,
    val usualPrice: Long?,
    val saleRate: Double?,
    val soldPerDay: Double?,
)

/** The latest snapshot of one house: when Blizzard published it and its rows. */
data class AddonMarketSnapshot(
    val lastModified: Instant,
    val rows: List<AddonMarketRow>,
)

/**
 * A house's latest snapshot per item with the market browser's figures: the variants' lowest buyout and total
 * quantity, usual price ([RecipeReagentPricingSql.MARKET_USUAL_PRICE_SQL]), sale rate ([saleRateSql] without an own
 * subject) and sold per day ([SaleMetricSql]) over all the item's variants on the house.
 */
@Repository
class AddonMarketExportRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    /** The ids of the realms of [connectedRealmId]. */
    fun realmIds(connectedRealmId: Int): List<Int> =
        jdbcTemplate.query("SELECT realms_id FROM connected_realm_realms WHERE connected_realm_id = ?", { rs, _ -> rs.getInt(1) }, connectedRealmId)

    /** Null when the house has no snapshot. [tsmRegion] is the `tsm_region_metric` region (null off retail). */
    fun latestSnapshot(
        houseId: Int,
        gameVersion: GameVersion,
        tsmRegion: String?,
    ): AddonMarketSnapshot? {
        val lastModified =
            jdbcTemplate
                .query(
                    "SELECT last_modified FROM connected_realm_update_history WHERE connected_realm_id = ? ORDER BY id DESC LIMIT 1",
                    { rs, _ -> rs.getTimestamp(1).toInstant() },
                    houseId,
                ).firstOrNull() ?: return null
        val rows = jdbcTemplate.query(snapshotSql(gameVersion), { rs, _ -> rs.toRow() }, houseId, houseId, tsmRegion)
        return AddonMarketSnapshot(lastModified, rows)
    }

    private fun snapshotSql(gameVersion: GameVersion): String {
        val scope =
            "s.auction_id IN (SELECT v.id FROM auction v WHERE v.connected_realm_id = a.connected_realm_id " +
                "AND v.item_id = a.item_id AND COALESCE(v.pet_species_id, -1) = a.pet_species_id)"
        return """
            SELECT a.item_id, a.pet_species_id, a.buyout, a.quantity,
                ${RecipeReagentPricingSql.MARKET_USUAL_PRICE_SQL} AS usual_price,
                ${saleRateSql(scope)} AS sale_rate,
                ${SaleMetricSql.soldPerDay(scope)} AS sold_per_day
            FROM (
                SELECT x.connected_realm_id, x.item_id, COALESCE(x.pet_species_id, -1) AS pet_species_id,
                    MIN(x.buyout) AS buyout, SUM(x.quantity) AS quantity
                FROM auction x
                WHERE x.connected_realm_id = ? AND x.buyout IS NOT NULL
                  AND x.update_history_id = (SELECT MAX(h.id) FROM connected_realm_update_history h WHERE h.connected_realm_id = ?)
                GROUP BY x.connected_realm_id, x.item_id, COALESCE(x.pet_species_id, -1)
            ) a
                LEFT JOIN tsm_region_metric tsm ON tsm.region = ? AND tsm.subject_type = 'ITEM' AND tsm.subject_id = a.item_id
                ${saleStatJoin(gameVersion, "a.item_id", null)}
            ORDER BY a.item_id, a.pet_species_id
            """.trimIndent()
    }

    private fun java.sql.ResultSet.toRow() =
        AddonMarketRow(
            itemId = getInt("item_id"),
            petSpeciesId = getInt("pet_species_id"),
            minBuyout = getLong("buyout"),
            quantity = getLong("quantity"),
            usualPrice = getLong("usual_price").takeUnless { wasNull() },
            saleRate = getDouble("sale_rate").takeUnless { wasNull() },
            soldPerDay = getDouble("sold_per_day").takeUnless { wasNull() },
        )
}
