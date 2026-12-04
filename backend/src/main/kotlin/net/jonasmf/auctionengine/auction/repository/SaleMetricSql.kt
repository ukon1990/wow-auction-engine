package net.jonasmf.auctionengine.auction.repository

/**
 * Sale rate and sold per day: the TSM regional metric (alias `tsm`) where one exists, else the estimate from our
 * own snapshots (`auction_sale_daily`, alias `s`) over the last 14 days, or fewer while less is recorded. `scope` is the predicate that picks the estimate's rows, such
 * as `s.auction_id = a.id`. COALESCE only runs the subquery for rows without a TSM metric.
 */
internal object SaleMetricSql {
    private const val WINDOW_DAYS = 14

    /** Below this many ended units the share that sold says too little to show. */
    private const val MIN_ENDED_FOR_SALE_RATE = 10

    /**
     * Days the window holds data for: 14 once estimates go back that far, else the days since the first recorded
     * one, today included. MIN over the date index is a single lookup.
     */
    private const val DAYS =
        "LEAST($WINDOW_DAYS, DATEDIFF(CURRENT_DATE, (SELECT MIN(d.`date`) FROM auction_sale_daily d)) + 1)"

    private const val ENDED = "SUM(s.sold_quantity + s.expired_quantity + s.cancelled_quantity)"

    fun saleRate(scope: String): String =
        estimateOr("tsm.sale_rate", "IF($ENDED >= $MIN_ENDED_FOR_SALE_RATE, SUM(s.sold_quantity) / $ENDED, NULL)", scope)

    fun soldPerDay(scope: String): String = estimateOr("tsm.sold_per_day", "SUM(s.sold_quantity) / $DAYS", scope)

    /**
     * [soldPerDay] over every variant of [itemId] on [houseIds]: per house an equality lookup on the auction rows'
     * variant index, then the sale rows by key. A scope subquery or an IN list of houses scans the whole house.
     * Without sales the estimate is 0, not null.
     */
    fun soldPerDayOfItem(
        itemId: String,
        houseIds: List<String>,
    ): String {
        val sold =
            houseIds.distinct().joinToString(" + ") { house ->
                "COALESCE((SELECT SUM(s.sold_quantity) FROM auction sa STRAIGHT_JOIN auction_sale_daily s ON s.auction_id = sa.id " +
                    "AND s.`date` > CURRENT_DATE - INTERVAL $WINDOW_DAYS DAY WHERE sa.connected_realm_id = $house AND sa.item_id = $itemId), 0)"
            }
        return "COALESCE(tsm.sold_per_day, ($sold) / $DAYS)"
    }

    private fun estimateOr(
        tsmColumn: String,
        estimate: String,
        scope: String,
    ): String =
        "COALESCE($tsmColumn, (SELECT $estimate FROM auction_sale_daily s " +
            "WHERE $scope AND s.`date` > CURRENT_DATE - INTERVAL $WINDOW_DAYS DAY))"
}
