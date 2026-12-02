package net.jonasmf.auctionengine.auction.repository

import net.jonasmf.auctionengine.constant.GameVersion

/**
 * Shared SQL fragments for recipe reagent pricing.
 *
 * When [recipe_reagent_rank] rows exist for a reagent, the priced item is the cheapest rank-specific
 * variant with rank >= the recipe output quality rank. Otherwise the base [v_recipe_reagent.item_id] is used.
 */
internal object RecipeReagentPricingSql {
    fun allPricingItemIdsSql(gameVersion: GameVersion): String =
        """
        SELECT DISTINCT item_id
        FROM (
            SELECT rr.item_id
            FROM v_recipe_reagent rr
            WHERE rr.game_version_id = ${gameVersion.id}
            UNION ALL
            SELECT rrk.item_id
            FROM recipe_reagent_rank rrk
                INNER JOIN v_recipe_reagent rr ON rr.internal_id = rrk.recipe_reagent_id
            WHERE rr.game_version_id = ${gameVersion.id}
        ) pricing_items
        """.trimIndent()

    /** Reagent item ids for a single recipe (bound twice in SQL). */
    fun pricingItemIdsForRecipeSql(gameVersion: GameVersion): String =
        """
        SELECT DISTINCT pricing_item_id AS item_id
        FROM (
            SELECT rr.item_id AS pricing_item_id
            FROM v_recipe_reagent rr
            WHERE rr.recipe_id = ? AND rr.game_version_id = ${gameVersion.id}
            UNION ALL
            SELECT rrk.item_id AS pricing_item_id
            FROM recipe_reagent_rank rrk
                INNER JOIN v_recipe_reagent rr ON rr.internal_id = rrk.recipe_reagent_id
            WHERE rr.recipe_id = ? AND rr.game_version_id = ${gameVersion.id}
        ) scoped_items
        """.trimIndent()

    /** Reagent item ids for recipes in an `IN (...)` clause (no extra binds). */
    fun pricingItemIdsForRecipesInClauseSql(
        recipeIdPlaceholders: String,
        gameVersion: GameVersion,
    ): String =
        """
        SELECT DISTINCT pricing_item_id AS item_id
        FROM (
            SELECT rr.item_id AS pricing_item_id
            FROM v_recipe_reagent rr
            WHERE rr.recipe_id IN ($recipeIdPlaceholders) AND rr.game_version_id = ${gameVersion.id}
            UNION ALL
            SELECT rrk.item_id AS pricing_item_id
            FROM recipe_reagent_rank rrk
                INNER JOIN v_recipe_reagent rr ON rr.internal_id = rrk.recipe_reagent_id
            WHERE rr.recipe_id IN ($recipeIdPlaceholders) AND rr.game_version_id = ${gameVersion.id}
        ) scoped_items
        """.trimIndent()

    fun targetRankExpr(recipeAlias: String = "r"): String = "COALESCE(NULLIF($recipeAlias.rank, 0), 1)"

    /**
     * [recipeIdList] is an optional comma-separated list of the only recipe ids the caller can reach.
     * Repeating it as a constant lets MariaDB push the filter into the recipe views instead of
     * materializing the whole catalogue for every reference.
     */
    fun craftingTargetRankExpr(
        recipeAlias: String = "r",
        recipeOutputAlias: String = "ro",
        recipeOutputsCte: String = "recipe_outputs",
        recipeIdList: String? = null,
    ): String =
        """
        CASE
            WHEN (
                SELECT COUNT(*)
                FROM $recipeOutputsCte output_count
                WHERE output_count.recipe_id = $recipeAlias.id
                  AND output_count.game_version_id = $recipeAlias.game_version_id
                ${recipeIdList.toInClause("output_count.recipe_id")}
            ) > 1 THEN $recipeOutputAlias.sort_order + 1
            ELSE ${targetRankExpr(recipeAlias)}
        END
        """.trimIndent()

    fun recipeReagentLinesCte(
        recipeSource: String = "v_recipe",
        recipeOutputsCte: String = "recipe_outputs",
        rankExpr: String = targetRankExpr("r"),
        priceCte: String = "reagent_unit",
        recipeIdList: String? = null,
    ): String =
        cheapestValidReagentLinesFromSeed(
            seedCteSql =
                """
                SELECT
                    r.id AS recipe_id,
                    $rankExpr AS target_rank,
                    rr.internal_id AS recipe_reagent_id,
                    rr.item_id AS slot_item_id,
                    rr.quantity
                FROM $recipeSource r
                    INNER JOIN $recipeOutputsCte ro
                        ON ro.recipe_id = r.id AND ro.game_version_id = r.game_version_id ${recipeIdList.toInClause("r.id")}
                    LEFT JOIN v_recipe_reagent rr
                        ON rr.recipe_id = r.id AND rr.game_version_id = r.game_version_id ${recipeIdList.toInClause("rr.recipe_id")}
                """.trimIndent(),
            priceCte = priceCte,
            includePurchaseRank = false,
        )

    fun recipeReagentLinesForCraftedItemCte(
        recipeIdFilterSql: String,
        gameVersion: GameVersion,
        priceCte: String = "reagent_price",
    ): String =
        """
        recipe_target_ranks AS (
            SELECT
                ro.recipe_id,
                ${craftingTargetRankExpr(recipeAlias = "r", recipeOutputAlias = "ro", recipeOutputsCte = "v_recipe_crafted_output")} AS target_rank
            FROM v_recipe_crafted_output ro
                INNER JOIN v_recipe r ON r.id = ro.recipe_id AND r.game_version_id = ro.game_version_id
            WHERE ro.crafted_item_id = ?
              AND ro.game_version_id = ${gameVersion.id}
              AND ($recipeIdFilterSql)
        ),
        ${cheapestValidReagentLinesFromSeed(
            seedCteSql =
                """
                SELECT
                    rr.recipe_id,
                    rtr.target_rank,
                    rr.internal_id AS recipe_reagent_id,
                    rr.item_id AS slot_item_id,
                    rr.quantity
                FROM v_recipe_reagent rr
                    INNER JOIN recipe_target_ranks rtr ON rtr.recipe_id = rr.recipe_id
                WHERE rr.game_version_id = ${gameVersion.id}
                """.trimIndent(),
            priceCte = priceCte,
            includePurchaseRank = true,
        )}
        """.trimIndent()

    fun recipeReagentCostCte(): String =
        """
        recipe_reagent_agg AS (
            SELECT
                rl.recipe_id,
                rl.target_rank,
                SUM(rl.recipe_reagent_id IS NOT NULL AND rl.price IS NULL) AS missing_reagents,
                SUM(CASE WHEN rl.recipe_reagent_id IS NULL THEN 0 ELSE COALESCE(rl.price, 0) * rl.quantity END)
                    AS reagent_cost_partial
            FROM recipe_reagent_lines rl
            GROUP BY rl.recipe_id, rl.target_rank
        ),
        recipe_reagent_cost AS (
            SELECT
                recipe_id,
                target_rank,
                CASE WHEN missing_reagents > 0 THEN NULL ELSE reagent_cost_partial END AS reagent_cost,
                missing_reagents = 0 AS reagents_fully_priced
            FROM recipe_reagent_agg
        )
        """.trimIndent()

    /**
     * Per-day (or per-day-and-hour when [hourly]) reagent cost of one recipe (bound as `?`) crafting [itemId],
     * reading prices from a `reagent_price` CTE keyed by `stat_date` (and `hour_of_day`). Each reagent slot
     * uses its cheapest rank at or above the output's target rank, the same choice as the crafting card.
     */
    fun analyticsReagentCostCte(
        itemId: Int,
        gameVersion: GameVersion,
        hourly: Boolean,
    ): String {
        val hourSelect = if (hourly) "h.hour_of_day," else ""
        val hourJoin = if (hourly) "CROSS JOIN hours_t h" else ""
        val hourMatch = if (hourly) "AND rp.hour_of_day = h.hour_of_day" else ""
        val hourGroup = if (hourly) ", h.hour_of_day" else ""
        val hourOuter = if (hourly) "hour_of_day," else ""
        val hourOuterGroup = if (hourly) ", hour_of_day" else ""
        val targetRank =
            craftingTargetRankExpr(recipeAlias = "r", recipeOutputAlias = "target_output", recipeOutputsCte = "v_recipe_crafted_output")
        return """
        reagent_slot_price AS (
            SELECT ds.stat_date, $hourSelect rr.internal_id, rr.quantity, MIN(rp.price) AS price
            FROM date_spine ds
            $hourJoin
            JOIN v_recipe r ON r.id = ? AND r.game_version_id = ${gameVersion.id}
            JOIN v_recipe_crafted_output target_output
                ON target_output.recipe_id = r.id AND target_output.game_version_id = r.game_version_id
               AND target_output.crafted_item_id = $itemId
            JOIN v_recipe_reagent rr ON rr.recipe_id = r.id AND rr.game_version_id = r.game_version_id
            LEFT JOIN recipe_reagent_rank rrk
                ON rrk.recipe_reagent_id = rr.internal_id
               AND rrk.rank >= $targetRank
            LEFT JOIN reagent_price rp
                ON rp.stat_date = ds.stat_date $hourMatch
               AND rp.item_id = COALESCE(rrk.item_id, rr.item_id)
            GROUP BY ds.stat_date$hourGroup, rr.internal_id, rr.quantity
        ),
        reagent_cost AS (
            SELECT stat_date, $hourOuter
                   SUM(CASE WHEN price IS NULL THEN 1 ELSE 0 END) AS missing_reagents,
                   SUM(COALESCE(price, 0) * quantity) AS partial_cost
            FROM reagent_slot_price
            GROUP BY stat_date$hourOuterGroup
        )
        """.trimIndent()
    }

    private fun String?.toInClause(column: String): String = if (this == null) "" else "AND $column IN ($this)"

    private fun cheapestValidReagentLinesFromSeed(
        seedCteSql: String,
        priceCte: String,
        includePurchaseRank: Boolean,
    ): String {
        val purchaseRankColumn = if (includePurchaseRank) ",\n                purchase_rank" else ""
        return """
        reagent_line_seed AS (
            $seedCteSql
        ),
        reagent_rank_candidates AS (
            SELECT
                seed.recipe_id,
                seed.target_rank,
                seed.recipe_reagent_id,
                seed.quantity,
                variant.rank AS purchase_rank,
                COALESCE(variant.item_id, seed.slot_item_id) AS pricing_item_id,
                COALESCE(rp.price, 9223372036854775807) AS unit_price
            FROM reagent_line_seed seed
                LEFT JOIN recipe_reagent_rank variant
                    ON variant.recipe_reagent_id = seed.recipe_reagent_id
                    AND variant.rank >= seed.target_rank
                LEFT JOIN $priceCte rp ON rp.item_id = COALESCE(variant.item_id, seed.slot_item_id)
            WHERE seed.recipe_reagent_id IS NOT NULL
        ),
        reagent_rank_picked AS (
            SELECT
                recipe_id,
                target_rank,
                recipe_reagent_id,
                quantity,
                pricing_item_id,
                purchase_rank,
                unit_price,
                ROW_NUMBER() OVER (
                    PARTITION BY recipe_id, target_rank, recipe_reagent_id
                    ORDER BY unit_price ASC, purchase_rank ASC
                ) AS rn
            FROM reagent_rank_candidates
        ),
        recipe_reagent_lines AS (
            SELECT
                recipe_id,
                target_rank,
                recipe_reagent_id,
                quantity,
                pricing_item_id,
                NULLIF(unit_price, 9223372036854775807) AS price$purchaseRankColumn
            FROM reagent_rank_picked
            WHERE rn = 1
        )
        """.trimIndent()
    }
}
