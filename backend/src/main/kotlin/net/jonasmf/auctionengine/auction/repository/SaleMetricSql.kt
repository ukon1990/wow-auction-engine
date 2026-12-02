package net.jonasmf.auctionengine.auction.repository

/**
 * Sale rate and sold per day: the TSM regional metric (alias `tsm`) where one exists, else the estimate from our
 * own snapshots (`auction_sale_daily`, alias `s`). `scope` is the predicate that picks the estimate's rows, such
 * as `s.auction_id = a.id`. COALESCE only runs the subquery for rows without a TSM metric.
 */
internal object SaleMetricSql {
    private const val WINDOW_DAYS = 14

    /** Below this many ended units the share that sold says too little to show. */
    private const val MIN_ENDED_FOR_SALE_RATE = 10
    private const val ENDED = "SUM(s.sold_quantity + s.expired_quantity + s.cancelled_quantity)"

    fun saleRate(scope: String): String =
        estimateOr("tsm.sale_rate", "IF($ENDED >= $MIN_ENDED_FOR_SALE_RATE, SUM(s.sold_quantity) / $ENDED, NULL)", scope)

    fun soldPerDay(scope: String): String = estimateOr("tsm.sold_per_day", "SUM(s.sold_quantity) / $WINDOW_DAYS", scope)

    private fun estimateOr(
        tsmColumn: String,
        estimate: String,
        scope: String,
    ): String =
        "COALESCE($tsmColumn, (SELECT $estimate FROM auction_sale_daily s " +
            "WHERE $scope AND s.`date` > CURRENT_DATE - INTERVAL $WINDOW_DAYS DAY))"
}
