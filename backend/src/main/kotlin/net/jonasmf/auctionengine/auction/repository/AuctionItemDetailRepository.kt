package net.jonasmf.auctionengine.auction.repository

import net.jonasmf.auctionengine.constant.GameVersion
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Date
import java.time.LocalDate

@Repository
class AuctionItemDetailRepository(
    internal val jdbcTemplate: JdbcTemplate,
) {
    fun loadCurrentListings(
        connectedRealmId: Int,
        itemId: Int,
        variant: Boolean,
        bonusKey: String,
        modifierKey: String,
        petSpeciesId: Int,
    ): List<AuctionItemCurrentListingRow> {
        val (sql, params) =
            buildCurrentListingsSqlAndArgs(
                connectedRealmId,
                itemId,
                variant,
                bonusKey,
                modifierKey,
                petSpeciesId,
            )
        return jdbcTemplate.query(sql, AuctionItemDetailRowMappers.currentListingRowMapper, *params)
    }

    fun loadDailySeries(
        connectedRealmId: Int,
        itemId: Int,
        fromDate: LocalDate,
        toDate: LocalDate,
        variant: Boolean,
        bonusKey: String,
        modifierKey: String,
        petSpeciesId: Int,
    ): List<AuctionItemDetailDailyRow> {
        val (sql, params) =
            buildDailySqlAndArgs(
                connectedRealmId,
                itemId,
                fromDate,
                toDate,
                variant,
                bonusKey,
                modifierKey,
                petSpeciesId,
            )
        return jdbcTemplate.query(sql, AuctionItemDetailRowMappers.dailyRowMapper, *params)
    }

    fun loadHourlySeries(
        connectedRealmId: Int,
        itemId: Int,
        fromDate: LocalDate,
        toDate: LocalDate,
        variant: Boolean,
        bonusKey: String,
        modifierKey: String,
        petSpeciesId: Int,
    ): List<AuctionItemDetailHourlyRow> {
        val (sql, params) =
            buildHourlySqlAndArgs(
                connectedRealmId,
                itemId,
                fromDate,
                toDate,
                variant,
                bonusKey,
                modifierKey,
                petSpeciesId,
            )
        return jdbcTemplate.query(sql, AuctionItemDetailRowMappers.hourlyRowMapper, *params)
    }

    fun loadQuantityPie(
        connectedRealmId: Int,
        itemId: Int,
        statDate: LocalDate,
        variant: Boolean,
        bonusKey: String,
        modifierKey: String,
        petSpeciesId: Int,
    ): List<AuctionItemDetailPieRow> {
        val (sql, params) =
            buildPieSqlAndArgs(
                connectedRealmId,
                itemId,
                statDate,
                variant,
                bonusKey,
                modifierKey,
                petSpeciesId,
            )
        return jdbcTemplate.query(sql, AuctionItemDetailRowMappers.pieRowMapper, *params)
    }

    fun loadCraftings(
        connectedRealmId: Int,
        commodityConnectedRealmId: Int,
        itemId: Int,
        statDate: LocalDate,
        commodityStatDate: LocalDate,
        hourOfDay: Int,
        commodityHourOfDay: Int,
        variant: Boolean,
        bonusKey: String,
        modifierKey: String,
        petSpeciesId: Int,
        preferredRecipeId: Int?,
        localeColumnSuffix: String,
        gameVersion: GameVersion,
    ): List<AuctionItemCraftingRow> {
        val recipeIds = findRecipeIdsCrafting(itemId, gameVersion)
        if (recipeIds.isEmpty()) return emptyList()
        val (sql, params) =
            buildCraftingSqlAndArgs(
                connectedRealmId,
                commodityConnectedRealmId,
                itemId,
                recipeIds,
                statDate,
                commodityStatDate,
                hourOfDay,
                commodityHourOfDay,
                variant,
                bonusKey,
                modifierKey,
                petSpeciesId,
                preferredRecipeId,
                localeColumnSuffix,
                gameVersion,
            )
        return jdbcTemplate.query(sql, AuctionItemDetailRowMappers.craftingRowMapper, *params)
    }

    private fun findRecipeIdsCrafting(
        itemId: Int,
        gameVersion: GameVersion,
    ): List<Int> =
        jdbcTemplate
            .queryForList(
                "SELECT DISTINCT recipe_id FROM v_recipe_crafted_output WHERE crafted_item_id = ? AND game_version_id = ${gameVersion.id}",
                Int::class.java,
                itemId,
            ).filterNotNull()

    fun loadCraftingReagents(
        connectedRealmId: Int,
        commodityConnectedRealmId: Int,
        craftedItemId: Int,
        recipeIds: List<Int>,
        statDate: LocalDate,
        commodityStatDate: LocalDate,
        hourOfDay: Int,
        commodityHourOfDay: Int,
        localeColumnSuffix: String,
        gameVersion: GameVersion,
    ): List<AuctionItemCraftingReagentRow> {
        if (recipeIds.isEmpty()) return emptyList()
        val placeholders = recipeIds.joinToString(",") { "?" }
        val hourSuffix = hourColumnSuffix(hourOfDay)
        val commodityHourSuffix = hourColumnSuffix(commodityHourOfDay)
        val sql =
            """
            WITH pricing_item_ids AS (
                ${RecipeReagentPricingSql.pricingItemIdsForRecipesInClauseSql(placeholders, gameVersion)}
            ),
            ${AuctionItemDetailSql.reagentPriceCtesSql(hourSuffix, commodityHourSuffix)},
            ${RecipeReagentPricingSql.recipeReagentLinesForCraftedItemCte("ro.recipe_id IN ($placeholders)", gameVersion)}
            SELECT
                rl.recipe_id,
                rl.pricing_item_id AS item_id,
                COALESCE(i_l.$localeColumnSuffix, i_l.en_gb, i_l.en_us, CONCAT('Item ', rl.pricing_item_id)) AS name,
                i.media_url AS media_url,
                rl.quantity,
                rp.price AS unit_price,
                CASE WHEN rp.price IS NULL THEN NULL ELSE rp.price * rl.quantity END AS line_total,
                rl.purchase_rank
            FROM recipe_reagent_lines rl
            LEFT JOIN reagent_price rp ON rp.item_id = rl.pricing_item_id
            LEFT JOIN v_item i ON i.id = rl.pricing_item_id AND i.game_version_id = ${gameVersion.id}
            LEFT JOIN locale i_l ON i_l.id = i.name_id
            WHERE rl.recipe_reagent_id IS NOT NULL
            ORDER BY rl.recipe_id, name, rl.pricing_item_id
            """.trimIndent()
        val params =
            arrayOf<Any?>(
                *recipeIds.toTypedArray(),
                *recipeIds.toTypedArray(),
                connectedRealmId,
                Date.valueOf(statDate),
                commodityConnectedRealmId,
                Date.valueOf(commodityStatDate),
                craftedItemId,
                *recipeIds.toTypedArray(),
            )
        return jdbcTemplate.query(sql, AuctionItemDetailRowMappers.craftingReagentRowMapper, *params)
    }

    fun loadCraftingAnalyticsDaily(
        connectedRealmId: Int,
        commodityConnectedRealmId: Int,
        itemId: Int,
        recipeId: Int,
        fromDate: LocalDate,
        toDate: LocalDate,
        hourOfDay: Int,
        commodityHourOfDay: Int,
        variant: Boolean,
        bonusKey: String,
        modifierKey: String,
        petSpeciesId: Int,
        gameVersion: GameVersion,
    ): List<AuctionItemCraftingAnalyticsDailyRow> {
        val hourSuffix = hourColumnSuffix(hourOfDay)
        val commodityHourSuffix = hourColumnSuffix(commodityHourOfDay)
        val outputWhere = if (variant) "AND ash.bonus_key <=> ? AND ash.modifier_key <=> ? AND ash.pet_species_id = ?" else ""
        val sql =
            """
            WITH RECURSIVE date_spine AS (
                SELECT ? AS stat_date
                UNION ALL
                SELECT DATE_ADD(stat_date, INTERVAL 1 DAY) FROM date_spine WHERE stat_date < ?
            ),
            recipe_reagent_ids AS (
                ${RecipeReagentPricingSql.pricingItemIdsForRecipeSql(gameVersion)}
            ),
            reagent_sel_base AS (
                SELECT STRAIGHT_JOIN ds.stat_date, ash.item_id, ash.price$hourSuffix AS price, ash.bonus_key, ash.modifier_key, ash.pet_species_id
                FROM date_spine ds
                CROSS JOIN recipe_reagent_ids ri
                JOIN auction_stats_hourly ash
                  ON ash.connected_realm_id = ?
                 AND ash.date = ds.stat_date
                 AND ash.item_id = ri.item_id
                 AND ash.price$hourSuffix IS NOT NULL
            ),
            reagent_sel_ranked AS (
                SELECT stat_date, item_id, price,
                       ROW_NUMBER() OVER (PARTITION BY stat_date, item_id ORDER BY price ASC, bonus_key, modifier_key, pet_species_id) AS rn
                FROM reagent_sel_base WHERE item_id IS NOT NULL
            ),
            reagent_sel AS (
                SELECT stat_date, item_id, price FROM reagent_sel_ranked WHERE rn = 1
            ),
            reagent_com_base AS (
                SELECT STRAIGHT_JOIN ds.stat_date, ash.item_id, ash.price$commodityHourSuffix AS price, ash.bonus_key, ash.modifier_key, ash.pet_species_id
                FROM date_spine ds
                CROSS JOIN recipe_reagent_ids ri
                JOIN auction_stats_hourly ash
                  ON ash.connected_realm_id = ?
                 AND ash.date = ds.stat_date
                 AND ash.item_id = ri.item_id
                 AND ash.price$commodityHourSuffix IS NOT NULL
            ),
            reagent_com_ranked AS (
                SELECT stat_date, item_id, price,
                       ROW_NUMBER() OVER (PARTITION BY stat_date, item_id ORDER BY price ASC, bonus_key, modifier_key, pet_species_id) AS rn
                FROM reagent_com_base WHERE item_id IS NOT NULL
            ),
            reagent_com AS (
                SELECT stat_date, item_id, price FROM reagent_com_ranked WHERE rn = 1
            ),
            reagent_price AS (
                SELECT ds.stat_date, ri.item_id, COALESCE(rs.price, rc.price) AS price
                FROM date_spine ds
                CROSS JOIN recipe_reagent_ids ri
                LEFT JOIN reagent_sel rs ON rs.stat_date = ds.stat_date AND rs.item_id = ri.item_id
                LEFT JOIN reagent_com rc ON rc.stat_date = ds.stat_date AND rc.item_id = ri.item_id
            ),
            reagent_cost AS (
                SELECT ds.stat_date,
                       SUM(CASE WHEN rp.price IS NULL THEN 1 ELSE 0 END) AS missing_reagents,
                       SUM(COALESCE(rp.price, 0) * rr.quantity) AS partial_cost
                FROM date_spine ds
                JOIN v_recipe r ON r.id = ? AND r.game_version_id = ${gameVersion.id}
                JOIN v_recipe_reagent rr ON rr.recipe_id = r.id AND rr.game_version_id = r.game_version_id
                LEFT JOIN recipe_reagent_rank rrk
                    ON rrk.recipe_reagent_id = rr.internal_id
                   AND rrk.rank = COALESCE(NULLIF(r.rank, 0), 1)
                LEFT JOIN reagent_price rp
                    ON rp.stat_date = ds.stat_date
                   AND rp.item_id = COALESCE(rrk.item_id, rr.item_id)
                GROUP BY ds.stat_date
            ),
            output_sel_base AS (
                SELECT ds.stat_date, ash.price$hourSuffix AS output_unit_price, ash.bonus_key, ash.modifier_key, ash.pet_species_id
                FROM date_spine ds
                LEFT JOIN auction_stats_hourly ash
                  ON ash.connected_realm_id = ?
                 AND ash.date = ds.stat_date
                 AND ash.item_id = ?
                 AND ash.price$hourSuffix IS NOT NULL
                 $outputWhere
            ),
            output_sel_ranked AS (
                SELECT stat_date, output_unit_price,
                       ROW_NUMBER() OVER (PARTITION BY stat_date ORDER BY output_unit_price ASC, bonus_key, modifier_key, pet_species_id) AS rn
                FROM output_sel_base WHERE output_unit_price IS NOT NULL
            ),
            output_sel AS (
                SELECT stat_date, output_unit_price FROM output_sel_ranked WHERE rn = 1
            ),
            output_com_base AS (
                SELECT ds.stat_date, ash.price$commodityHourSuffix AS output_unit_price, ash.bonus_key, ash.modifier_key, ash.pet_species_id
                FROM date_spine ds
                LEFT JOIN auction_stats_hourly ash
                  ON ash.connected_realm_id = ?
                 AND ash.date = ds.stat_date
                 AND ash.item_id = ?
                 AND ash.price$commodityHourSuffix IS NOT NULL
                 $outputWhere
            ),
            output_com_ranked AS (
                SELECT stat_date, output_unit_price,
                       ROW_NUMBER() OVER (PARTITION BY stat_date ORDER BY output_unit_price ASC, bonus_key, modifier_key, pet_species_id) AS rn
                FROM output_com_base WHERE output_unit_price IS NOT NULL
            ),
            output_com AS (
                SELECT stat_date, output_unit_price FROM output_com_ranked WHERE rn = 1
            ),
            output_price AS (
                SELECT ds.stat_date, COALESCE(os.output_unit_price, oc.output_unit_price) AS output_unit_price
                FROM date_spine ds
                LEFT JOIN output_sel os ON os.stat_date = ds.stat_date
                LEFT JOIN output_com oc ON oc.stat_date = ds.stat_date
            ),
            recipe_dim AS (
                SELECT COALESCE(NULLIF(crafted_quantity, 0), 1) AS crafted_quantity FROM v_recipe_crafted_output WHERE recipe_id = ? AND crafted_item_id = ? AND game_version_id = ${gameVersion.id}
            )
            SELECT ds.stat_date,
                   CASE WHEN rc.missing_reagents = 0 THEN rc.partial_cost ELSE NULL END AS reagent_cost,
                   op.output_unit_price,
                   CASE WHEN rc.missing_reagents = 0 AND rc.partial_cost IS NOT NULL AND op.output_unit_price IS NOT NULL
                        THEN op.output_unit_price * rd.crafted_quantity - rc.partial_cost ELSE NULL END AS profit,
                   CASE WHEN rc.missing_reagents = 0 AND rc.partial_cost IS NOT NULL AND rc.partial_cost > 0 AND op.output_unit_price IS NOT NULL
                        THEN 100.0 * (op.output_unit_price * rd.crafted_quantity - rc.partial_cost) / rc.partial_cost ELSE NULL END AS roi_percent
            FROM date_spine ds
            CROSS JOIN recipe_dim rd
            LEFT JOIN reagent_cost rc ON rc.stat_date = ds.stat_date
            LEFT JOIN output_price op ON op.stat_date = ds.stat_date
            ORDER BY ds.stat_date
            """.trimIndent()
        val outputParams: Array<Any?> = if (variant) arrayOf(bonusKey, modifierKey, petSpeciesId) else emptyArray()
        return jdbcTemplate.query(
            sql,
            AuctionItemDetailRowMappers.craftingAnalyticsDailyRowMapper,
            Date.valueOf(fromDate),
            Date.valueOf(toDate),
            recipeId,
            recipeId,
            connectedRealmId,
            commodityConnectedRealmId,
            recipeId,
            connectedRealmId,
            itemId,
            *outputParams,
            commodityConnectedRealmId,
            itemId,
            *outputParams,
            recipeId,
            itemId,
        )
    }

    /**
     * Loads the (day_of_week, hour_of_day) heatmap of average profit and ROI over the given date window.
     *
     * Implemented as a single SQL query that unpivots the 24 `priceNN`/`quantityNN` columns of
     * `auction_stats_hourly` via a `CASE` expression cross-joined against an inline 0..23 hours table.
     * This replaces a previous loop that issued 24 separate JDBC queries (one per hour), each running a
     * complex CTE pipeline. The new shape executes in a single round-trip and lets MariaDB index-scan
     * `auction_stats_hourly` once per CTE branch instead of 24 times.
     *
     * Every `auction_stats_hourly` branch is driven from the date spine (and the reagent id list) with
     * `STRAIGHT_JOIN`, so each day is a primary-key lookup on `(connected_realm_id, date, item_id)`
     * instead of a scan of the realm's whole date window.
     */
    fun loadCraftingAnalyticsHeatmap(
        connectedRealmId: Int,
        commodityConnectedRealmId: Int,
        itemId: Int,
        recipeId: Int,
        fromDate: LocalDate,
        toDate: LocalDate,
        variant: Boolean,
        bonusKey: String,
        modifierKey: String,
        petSpeciesId: Int,
        gameVersion: GameVersion,
    ): List<AuctionItemCraftingHeatmapRow> {
        val variantWhere =
            if (variant) {
                "AND ash.bonus_key <=> ? AND ash.modifier_key <=> ? AND ash.pet_species_id = ?"
            } else {
                ""
            }
        val priceCase = hourlyPriceCaseExpression()
        val sql =
            """
            WITH RECURSIVE date_spine AS (
                SELECT ? AS stat_date
                UNION ALL
                SELECT DATE_ADD(stat_date, INTERVAL 1 DAY) FROM date_spine WHERE stat_date < ?
            ),
            hours_t AS (${hoursCteSql()}),
            recipe_reagent_ids AS (
                ${RecipeReagentPricingSql.pricingItemIdsForRecipeSql(gameVersion)}
            ),
            reagent_sel_priced AS (
                SELECT STRAIGHT_JOIN ds.stat_date, h.hour_of_day, ash.item_id,
                       ash.bonus_key, ash.modifier_key, ash.pet_species_id,
                       $priceCase AS price
                FROM date_spine ds
                CROSS JOIN recipe_reagent_ids ri
                JOIN auction_stats_hourly ash
                  ON ash.connected_realm_id = ?
                 AND ash.date = ds.stat_date
                 AND ash.item_id = ri.item_id
                CROSS JOIN hours_t h
                HAVING price IS NOT NULL
            ),
            reagent_sel_ranked AS (
                SELECT stat_date, hour_of_day, item_id, price,
                       ROW_NUMBER() OVER (
                           PARTITION BY stat_date, hour_of_day, item_id
                           ORDER BY price ASC, bonus_key, modifier_key, pet_species_id
                       ) AS rn
                FROM reagent_sel_priced
            ),
            reagent_sel AS (
                SELECT stat_date, hour_of_day, item_id, price FROM reagent_sel_ranked WHERE rn = 1
            ),
            reagent_com_priced AS (
                SELECT STRAIGHT_JOIN ds.stat_date, h.hour_of_day, ash.item_id,
                       ash.bonus_key, ash.modifier_key, ash.pet_species_id,
                       $priceCase AS price
                FROM date_spine ds
                CROSS JOIN recipe_reagent_ids ri
                JOIN auction_stats_hourly ash
                  ON ash.connected_realm_id = ?
                 AND ash.date = ds.stat_date
                 AND ash.item_id = ri.item_id
                CROSS JOIN hours_t h
                HAVING price IS NOT NULL
            ),
            reagent_com_ranked AS (
                SELECT stat_date, hour_of_day, item_id, price,
                       ROW_NUMBER() OVER (
                           PARTITION BY stat_date, hour_of_day, item_id
                           ORDER BY price ASC, bonus_key, modifier_key, pet_species_id
                       ) AS rn
                FROM reagent_com_priced
            ),
            reagent_com AS (
                SELECT stat_date, hour_of_day, item_id, price FROM reagent_com_ranked WHERE rn = 1
            ),
            reagent_price AS (
                SELECT ds.stat_date, h.hour_of_day, ri.item_id,
                       COALESCE(rs.price, rc.price) AS price
                FROM date_spine ds
                CROSS JOIN hours_t h
                CROSS JOIN recipe_reagent_ids ri
                LEFT JOIN reagent_sel rs
                       ON rs.stat_date = ds.stat_date AND rs.hour_of_day = h.hour_of_day AND rs.item_id = ri.item_id
                LEFT JOIN reagent_com rc
                       ON rc.stat_date = ds.stat_date AND rc.hour_of_day = h.hour_of_day AND rc.item_id = ri.item_id
            ),
            reagent_cost AS (
                SELECT ds.stat_date, h.hour_of_day,
                       SUM(CASE WHEN rp.price IS NULL THEN 1 ELSE 0 END) AS missing_reagents,
                       SUM(COALESCE(rp.price, 0) * rr.quantity) AS partial_cost
                FROM date_spine ds
                CROSS JOIN hours_t h
                JOIN v_recipe r ON r.id = ? AND r.game_version_id = ${gameVersion.id}
                JOIN v_recipe_reagent rr ON rr.recipe_id = r.id AND rr.game_version_id = r.game_version_id
                LEFT JOIN recipe_reagent_rank rrk
                    ON rrk.recipe_reagent_id = rr.internal_id
                   AND rrk.rank = COALESCE(NULLIF(r.rank, 0), 1)
                LEFT JOIN reagent_price rp
                       ON rp.stat_date = ds.stat_date
                      AND rp.hour_of_day = h.hour_of_day
                      AND rp.item_id = COALESCE(rrk.item_id, rr.item_id)
                GROUP BY ds.stat_date, h.hour_of_day
            ),
            output_sel_priced AS (
                SELECT STRAIGHT_JOIN ds.stat_date, h.hour_of_day,
                       ash.bonus_key, ash.modifier_key, ash.pet_species_id,
                       $priceCase AS output_unit_price
                FROM date_spine ds
                JOIN auction_stats_hourly ash
                  ON ash.connected_realm_id = ?
                 AND ash.date = ds.stat_date
                 AND ash.item_id = ?
                 $variantWhere
                CROSS JOIN hours_t h
                HAVING output_unit_price IS NOT NULL
            ),
            output_sel_ranked AS (
                SELECT stat_date, hour_of_day, output_unit_price,
                       ROW_NUMBER() OVER (
                           PARTITION BY stat_date, hour_of_day
                           ORDER BY output_unit_price ASC, bonus_key, modifier_key, pet_species_id
                       ) AS rn
                FROM output_sel_priced
            ),
            output_sel AS (
                SELECT stat_date, hour_of_day, output_unit_price FROM output_sel_ranked WHERE rn = 1
            ),
            output_com_priced AS (
                SELECT STRAIGHT_JOIN ds.stat_date, h.hour_of_day,
                       ash.bonus_key, ash.modifier_key, ash.pet_species_id,
                       $priceCase AS output_unit_price
                FROM date_spine ds
                JOIN auction_stats_hourly ash
                  ON ash.connected_realm_id = ?
                 AND ash.date = ds.stat_date
                 AND ash.item_id = ?
                 $variantWhere
                CROSS JOIN hours_t h
                HAVING output_unit_price IS NOT NULL
            ),
            output_com_ranked AS (
                SELECT stat_date, hour_of_day, output_unit_price,
                       ROW_NUMBER() OVER (
                           PARTITION BY stat_date, hour_of_day
                           ORDER BY output_unit_price ASC, bonus_key, modifier_key, pet_species_id
                       ) AS rn
                FROM output_com_priced
            ),
            output_com AS (
                SELECT stat_date, hour_of_day, output_unit_price FROM output_com_ranked WHERE rn = 1
            ),
            output_price AS (
                SELECT ds.stat_date, h.hour_of_day,
                       COALESCE(os.output_unit_price, oc.output_unit_price) AS output_unit_price
                FROM date_spine ds
                CROSS JOIN hours_t h
                LEFT JOIN output_sel os ON os.stat_date = ds.stat_date AND os.hour_of_day = h.hour_of_day
                LEFT JOIN output_com oc ON oc.stat_date = ds.stat_date AND oc.hour_of_day = h.hour_of_day
            ),
            recipe_dim AS (
                SELECT COALESCE(NULLIF(crafted_quantity, 0), 1) AS crafted_quantity
                FROM v_recipe_crafted_output WHERE recipe_id = ? AND crafted_item_id = ? AND game_version_id = ${gameVersion.id}
            ),
            cells AS (
                SELECT WEEKDAY(ds.stat_date) AS day_of_week,
                       h.hour_of_day,
                       op.output_unit_price,
                       CASE WHEN rc.missing_reagents = 0 AND rc.partial_cost IS NOT NULL AND op.output_unit_price IS NOT NULL
                            THEN op.output_unit_price * rd.crafted_quantity - rc.partial_cost ELSE NULL END AS profit,
                       CASE WHEN rc.missing_reagents = 0 AND rc.partial_cost IS NOT NULL AND rc.partial_cost > 0 AND op.output_unit_price IS NOT NULL
                            THEN 100.0 * (op.output_unit_price * rd.crafted_quantity - rc.partial_cost) / rc.partial_cost ELSE NULL END AS roi_percent
                FROM date_spine ds
                CROSS JOIN hours_t h
                CROSS JOIN recipe_dim rd
                LEFT JOIN reagent_cost rc ON rc.stat_date = ds.stat_date AND rc.hour_of_day = h.hour_of_day
                LEFT JOIN output_price op ON op.stat_date = ds.stat_date AND op.hour_of_day = h.hour_of_day
            )
            SELECT day_of_week,
                   hour_of_day,
                   AVG(profit) AS profit,
                   AVG(output_unit_price) AS output_unit_price,
                   AVG(roi_percent) AS roi_percent,
                   COUNT(profit) AS sample_count
            FROM cells
            WHERE profit IS NOT NULL
            GROUP BY day_of_week, hour_of_day
            ORDER BY day_of_week, hour_of_day
            """.trimIndent()

        val variantParams: Array<Any?> = if (variant) arrayOf(bonusKey, modifierKey, petSpeciesId) else emptyArray()
        return jdbcTemplate.query(
            sql,
            AuctionItemDetailRowMappers.craftingAnalyticsHeatmapRowMapper,
            Date.valueOf(fromDate),
            Date.valueOf(toDate),
            recipeId,
            recipeId,
            connectedRealmId,
            commodityConnectedRealmId,
            recipeId,
            connectedRealmId,
            itemId,
            *variantParams,
            commodityConnectedRealmId,
            itemId,
            *variantParams,
            recipeId,
            itemId,
        )
    }

}
