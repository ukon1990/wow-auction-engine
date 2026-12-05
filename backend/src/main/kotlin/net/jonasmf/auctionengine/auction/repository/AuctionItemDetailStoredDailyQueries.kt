package net.jonasmf.auctionengine.auction.repository

import java.sql.Date
import java.time.LocalDate

/**
 * Daily series from `auction_stats_daily`, which outlives the hourly stats (90 days against 14). Each row holds one
 * day, in the columns numbered by its day of month (`min01` … `min31`). A rollup listing combines every variant.
 */
internal fun AuctionItemDetailRepository.loadStoredDailySeries(
    connectedRealmId: Int,
    itemId: Int,
    fromDate: LocalDate,
    toDate: LocalDate,
    variant: Boolean,
    bonusKey: String,
    modifierKey: String,
    petSpeciesId: Int,
): List<AuctionItemDetailDailyRow> {
    if (fromDate > toDate) return emptyList()
    val variantWhere = if (variant) "AND asd.bonus_key <=> ? AND asd.modifier_key <=> ? AND asd.pet_species_id = ?" else ""
    val sql =
        """
        WITH RECURSIVE date_spine AS (
            SELECT ? AS stat_date
            UNION ALL
            SELECT DATE_ADD(stat_date, INTERVAL 1 DAY) FROM date_spine WHERE stat_date < ?
        ),
        stored AS (
            SELECT
                ds.stat_date,
                ${dayColumn("min")} AS min_price,
                ${dayColumn("avg")} AS avg_price,
                ${dayColumn("price_percentile_25_")} AS p25_price,
                ${dayColumn("price_percentile_75_")} AS p75_price,
                ${dayColumn("max")} AS max_price,
                ${dayColumn("min_quantity")} AS min_quantity,
                ${dayColumn("avg_quantity")} AS avg_quantity,
                ${dayColumn("max_quantity")} AS max_quantity
            FROM date_spine ds
            JOIN auction_stats_daily asd
              ON asd.connected_realm_id = ?
             AND asd.date = ds.stat_date
             AND asd.item_id = ?
             $variantWhere
        )
        SELECT
            ds.stat_date,
            MIN(s.min_price) AS min_price,
            AVG(s.avg_price) AS avg_price,
            MIN(s.p25_price) AS p25_price,
            MAX(s.p75_price) AS p75_price,
            MAX(s.max_price) AS max_price,
            SUM(s.min_quantity) AS min_quantity,
            SUM(s.avg_quantity) AS avg_quantity,
            SUM(s.max_quantity) AS max_quantity
        FROM date_spine ds
        LEFT JOIN stored s ON s.stat_date = ds.stat_date
        GROUP BY ds.stat_date
        ORDER BY ds.stat_date
        """.trimIndent()
    val variantParams: Array<Any?> = if (variant) arrayOf(bonusKey, modifierKey, petSpeciesId) else emptyArray()
    return jdbcTemplate.query(
        sql,
        AuctionItemDetailRowMappers.dailyRowMapper,
        Date.valueOf(fromDate),
        Date.valueOf(toDate),
        connectedRealmId,
        itemId,
        *variantParams,
    )
}

/** The `auction_stats_daily asd` column of `asd.date`'s day of month, e.g. `avg07` for [prefix] `avg`. */
internal fun dayColumn(prefix: String): String =
    (1..31).joinToString(" ", prefix = "CASE DAY(asd.date) ", postfix = " END") { day ->
        "WHEN $day THEN asd.$prefix%02d".format(day)
    }
