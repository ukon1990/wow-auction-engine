package net.jonasmf.auctionengine.auction.repository

import net.jonasmf.auctionengine.constant.GameVersion

/**
 * SQL pieces that compare each search row with the other WoW Forever houses of the selected ruleset
 * ([AuctionSearchRequest.factionHouseIds]). Every house merges its realm and commodity side.
 */
internal object AuctionFactionSql {
    /** At most two other houses per ruleset; one price column each, padded with NULL. */
    const val PRICE_COLUMNS = 2

    /** The cheapest buyout of the row's variant on the other houses; NULL when none lists it. */
    const val BEST_OTHER = "fp.best_other"

    /** How much cheaper (positive) the cheapest other house is, in percent of this row's price. */
    const val GAP = "(a.buyout - $BEST_OTHER) * 100.0 / a.buyout"

    /** `faction_history` and `faction_prices` CTEs, starting with a comma; empty when there is nothing to compare. */
    fun ctes(
        request: AuctionSearchRequest,
        params: MutableList<Any?>,
    ): String {
        val ids = request.factionHouseIds
        if (ids.isEmpty()) return ""
        val sides = ids.flatMap { listOf(it, -it) }
        params.addAll(sides)
        params.addAll(ids)
        val priceColumns =
            ids.indices.joinToString(",\n") { "MIN(CASE WHEN ABS(a.connected_realm_id) = ? THEN a.buyout END) AS faction_price_$it" }
        return """
            ,
            faction_history AS (
                SELECT connected_realm_id, MAX(id) AS update_history_id
                FROM connected_realm_update_history
                WHERE connected_realm_id IN (${sides.joinToString(",") { "?" }})
                GROUP BY connected_realm_id
            ),
            faction_prices AS (
                SELECT
                    a.item_id, a.bonus_key, a.modifier_key, COALESCE(a.pet_species_id, -1) AS pet_species_id,
                    $priceColumns,
                    MIN(a.buyout) AS best_other
                FROM auction a
                    JOIN faction_history fh
                        ON fh.connected_realm_id = a.connected_realm_id
                        AND fh.update_history_id = a.update_history_id
                WHERE a.buyout IS NOT NULL
                GROUP BY a.item_id, a.bonus_key, a.modifier_key, COALESCE(a.pet_species_id, -1)
            )
            """.trimIndent()
    }

    fun join(request: AuctionSearchRequest): String =
        if (request.factionHouseIds.isEmpty()) {
            // A Forever house without sibling houses still answers dashboard rules on [BEST_OTHER], with no match.
            if (request.gameVersion == GameVersion.FOREVER) "LEFT JOIN (SELECT NULL AS best_other) fp ON FALSE" else ""
        } else {
            """
            LEFT JOIN faction_prices fp
                ON fp.item_id = a.item_id
                AND fp.bonus_key = a.bonus_key
                AND fp.modifier_key = a.modifier_key
                AND fp.pet_species_id = COALESCE(a.pet_species_id, -1)
            """.trimIndent()
        }

    /** `search_keys` columns carried to the page rows. */
    fun columns(request: AuctionSearchRequest): String {
        val count = request.factionHouseIds.size
        val prices = (0 until PRICE_COLUMNS).joinToString("") { if (it < count) "fp.faction_price_$it AS faction_price_$it, " else "NULL AS faction_price_$it, " }
        return prices + (if (count > 0) "$GAP AS faction_gap," else "NULL AS faction_gap,")
    }

    fun addPredicate(
        request: AuctionSearchRequest,
        predicates: MutableList<String>,
        params: MutableList<Any?>,
    ) {
        if (request.factionHouseIds.isEmpty()) return
        when (request.factionDeal) {
            "buy" -> predicates.add("$GAP >= ?")
            "sell" -> predicates.add("$GAP <= -?")
            else -> return
        }
        params.add(request.minFactionGapPercent)
    }
}
