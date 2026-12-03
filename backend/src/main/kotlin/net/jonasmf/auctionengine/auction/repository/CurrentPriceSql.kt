package net.jonasmf.auctionengine.auction.repository

/**
 * SQL expression for the current unit price of [itemId]: the cheapest buyout in the latest snapshot of [houseId],
 * else of [commodityId]. All three arguments are SQL expressions (columns or literals).
 */
internal fun currentUnitPriceSql(
    itemId: String,
    houseId: String,
    commodityId: String,
): String =
    "COALESCE(${cheapestBuyoutSql(itemId, houseId)}, ${cheapestBuyoutSql(itemId, commodityId)})"

private fun cheapestBuyoutSql(
    itemId: String,
    houseId: String,
): String =
    """
    (SELECT MIN(a.buyout) FROM auction a
     WHERE a.update_history_id = (SELECT MAX(id) FROM connected_realm_update_history WHERE connected_realm_id = $houseId)
       AND a.connected_realm_id = $houseId AND a.item_id = $itemId)
    """.trimIndent()
