package net.jonasmf.auctionengine.auction.repository

import net.jonasmf.auctionengine.constant.GameVersion
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.LocalDate

/** A cheapest output listing that stayed the cheapest for this many hours of snapshots has not been selling. */
internal const val OUTPUT_NOT_SELLING_HOURS = 24

@Repository
class CraftingSearchRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    private val logger = LoggerFactory.getLogger(CraftingSearchRepository::class.java)

    private val sortColumns =
        mapOf(
            "itemName" to "item_name",
            "recipeName" to "recipe_name",
            "professionName" to "profession_name",
            "reagentCost" to "reagent_cost",
            "outputPrice" to "output_unit_price",
            "profit" to "profit_copper",
            "roiPercent" to "roi_percent",
            "outputPriceChangePercent" to "output_price_change_percent",
            "profitChangePercent" to "profit_change_percent",
            "listingQuantity" to "listing_quantity",
            "saleRate" to "sale_rate",
            "soldPerDay" to "sold_per_day",
            "destroyMargin" to "destroy_margin",
        )

    /** One statement returns the page and the total; a page past the last row has no row to carry it. */
    fun search(request: CraftingSearchRequest): CraftingSearchResult {
        val (sql, params) = buildCraftingSearchPagedSqlForExplain(request)
        val rows = jdbcTemplate.query(sql, craftingSearchRowMapper, *params)
        val totalItems = rows.firstOrNull()?.totalItems ?: if (request.page == 0) 0L else count(request)
        return CraftingSearchResult(rows = rows, totalItems = totalItems)
    }

    private fun count(request: CraftingSearchRequest): Long {
        val params = ArrayList<Any?>()
        val withSql = buildWithSql(request, params)
        val sql = "$withSql SELECT COUNT(*) FROM computed c ${buildWhereSql(request, params)}"
        return jdbcTemplate.queryForObject(sql, Long::class.java, *params.toTypedArray()) ?: 0L
    }

    fun professionOptions(
        localeColumnSuffix: String,
        gameVersion: GameVersion,
    ): List<AuctionFilterOptionRow> =
        jdbcTemplate.query(
            """
            SELECT
                CAST(p.id AS CHAR) AS id,
                COALESCE(l.${localeColumnSuffix}, l.en_gb, l.en_us, CAST(p.id AS CHAR)) AS label,
                NULL AS parent_id
            FROM profession p
                LEFT JOIN locale l ON l.id = p.name_id
            WHERE p.game_version_id = ${gameVersion.id}
            ORDER BY label
            """.trimIndent(),
            craftingOptionRowMapper,
        )

    private fun buildWithSql(
        request: CraftingSearchRequest,
        params: MutableList<Any?>,
    ): String {
        val hourSel = hourColumnSuffix(request.selectedHour)
        val hourCom = hourColumnSuffix(request.commodityHour)
        val priceSel = "price$hourSel"
        val priceCom = "price$hourCom"
        val quantitySel = "quantity$hourSel"
        val quantityCom = "quantity$hourCom"
        val previousDate = java.sql.Date.valueOf(request.previousDate)
        val commodityPreviousDate = java.sql.Date.valueOf(request.commodityPreviousDate)
        val loc = request.localeColumnSuffix
        val gv = request.gameVersion.id

        val sel = request.selectedConnectedRealmId
        val com = request.commodityConnectedRealmId
        val latestHistoryId = "SELECT MAX(id) FROM connected_realm_update_history WHERE connected_realm_id ="
        val targetRank = { recipe: String ->
            "CASE WHEN ro.output_count > 1 THEN ro.sort_order + 1 ELSE ${RecipeReagentPricingSql.targetRankExpr(recipe)} END"
        }
        val destroy = DestroyValueSql(request.gameVersion, request.ownSaleSubject)
        params.addAll(destroy.params)
        params.add(previousDate)
        params.add(commodityPreviousDate)
        params.add(request.tsmRegion)
        params.addAll(ownSaleParams(request.ownSaleSubject))

        return """
            WITH
            ${if (destroy.enabled) destroy.ctes(sel, com) + "," else ""}
            pricing_item_ids AS (
                ${RecipeReagentPricingSql.allPricingItemIdsSql(request.gameVersion)}
            ),
            latest_history AS (
                SELECT $sel AS connected_realm_id, ($latestHistoryId $sel) AS update_history_id
                UNION ALL
                SELECT $com, ($latestHistoryId $com)
            ),
            reagent_unit AS (
                ${RecipeReagentPricingSql.priceChainSql(currentUnitPriceSql("pi.item_id", "$sel", "$com"), "$sel, $com", request.gameVersion)}
            ),
            recipe_outputs AS (
                SELECT
                    ro.recipe_id,
                    ro.crafted_item_id,
                    ro.game_version_id,
                    ro.sort_order,
                    COALESCE(NULLIF(ro.crafted_quantity, 0), 1) AS crafted_qty,
                    COUNT(*) OVER (PARTITION BY ro.recipe_id) AS output_count
                FROM v_recipe_crafted_output ro
                WHERE ro.game_version_id = $gv
            ),
            ${RecipeReagentPricingSql.recipeReagentLinesCte(rankExpr = targetRank("r"), priceCte = "reagent_unit")},
            ${RecipeReagentPricingSql.recipeReagentCostCte()},
            recipe_dim AS (
                SELECT
                    ro.recipe_id,
                    ro.crafted_item_id,
                    ro.crafted_qty AS crafted_quantity,
                    reci.media_url AS recipe_media_url,
                    ${targetRank("reci")} AS recipe_rank,
                    COALESCE(reci_l.$loc, reci_l.en_gb, reci_l.en_us) AS recipe_name,
                    p.id AS profession_id,
                    COALESCE(p_l.$loc, p_l.en_gb, p_l.en_us) AS profession_name,
                    COALESCE(st_l.$loc, st_l.en_gb, st_l.en_us) AS skill_tier_name,
                    COALESCE(pc_l.$loc, pc_l.en_gb, pc_l.en_us) AS profession_category_name
                FROM recipe_outputs ro
                    INNER JOIN v_recipe reci ON reci.id = ro.recipe_id AND reci.game_version_id = ro.game_version_id
                    LEFT JOIN profession_category pc ON pc.internal_id = reci.profession_category_id
                    LEFT JOIN locale pc_l ON pc_l.id = pc.name_id
                    LEFT JOIN skill_tier st ON st.id = pc.skill_tier_id AND st.game_version_id = pc.game_version_id
                    LEFT JOIN locale st_l ON st_l.id = st.name_id
                    LEFT JOIN profession p ON p.id = st.profession_id AND p.game_version_id = st.game_version_id
                    LEFT JOIN locale p_l ON p_l.id = p.name_id
                    LEFT JOIN locale reci_l ON reci_l.id = reci.name_id
            ),
            crafted_current AS (
                SELECT listed.*, ${depositPerUnitSql(request.gameVersion, "listed.crafted_item_id")} AS deposit_per_unit
                FROM (
                    SELECT
                        rd.*,
                        COALESCE(a.bonus_key, '') AS bonus_key,
                        COALESCE(a.modifier_key, '') AS modifier_key,
                        CASE WHEN a.id IS NULL THEN 0 ELSE COALESCE(a.pet_species_id, -1) END AS pet_species_id,
                        -- Capped like reagent prices: an output listed at many times its usual price is a joke listing.
                        ${RecipeReagentPricingSql.cappedSql("a.buyout", RecipeReagentPricingSql.usualPriceSql("$sel, $com", request.gameVersion, "rd.crafted_item_id"))} AS output_unit_price,
                        a.p25 AS output_p25_price,
                        a.p75 AS output_p75_price,
                        a.quantity AS listing_quantity,
                        a.id AS output_auction_id,
                        TIMESTAMPDIFF(HOUR, a.cheapest_since, a.last_seen) AS output_listing_age_hours,
                        CASE lh.connected_realm_id WHEN $sel THEN ash.$priceSel ELSE ash.$priceCom END AS prev_unit_price,
                        CASE lh.connected_realm_id WHEN $sel THEN ash.$quantitySel ELSE ash.$quantityCom END AS prev_quantity,
                        lh.connected_realm_id = $sel AS selected_realm,
                        SUM(a.id IS NOT NULL) OVER (PARTITION BY rd.recipe_id) AS recipe_listings
                    FROM recipe_dim rd
                        CROSS JOIN latest_history lh
                        LEFT JOIN auction a
                            ON a.update_history_id = lh.update_history_id
                            AND a.connected_realm_id = lh.connected_realm_id
                            AND a.item_id = rd.crafted_item_id
                            AND a.buyout IS NOT NULL
                            -- The realm listing of a variant wins over a commodity listing of the same variant.
                            AND (
                                lh.connected_realm_id = $sel
                                OR NOT EXISTS (
                                    SELECT 1
                                    FROM auction realm
                                    WHERE realm.update_history_id = ($latestHistoryId $sel)
                                      AND realm.connected_realm_id = $sel
                                      AND realm.item_id = a.item_id
                                      AND realm.buyout IS NOT NULL
                                      AND realm.bonus_key = a.bonus_key
                                      AND realm.modifier_key = a.modifier_key
                                      AND COALESCE(realm.pet_species_id, -1) = COALESCE(a.pet_species_id, -1)
                                )
                            )
                        LEFT JOIN auction_stats_hourly ash
                            ON ash.connected_realm_id = a.connected_realm_id
                            AND ash.date = CASE a.connected_realm_id WHEN $sel THEN ? ELSE ? END
                            AND ash.item_id = a.item_id
                            AND ash.pet_species_id = COALESCE(a.pet_species_id, -1)
                            AND ash.modifier_key = a.modifier_key
                            AND ash.bonus_key = a.bonus_key
                ) listed
                -- A recipe with no listing on either house keeps one row without a price.
                WHERE listed.output_unit_price IS NOT NULL OR (listed.recipe_listings = 0 AND listed.selected_realm)
            ),
            base AS (
                SELECT
                    cc.recipe_id,
                    cc.crafted_item_id,
                    cc.bonus_key,
                    cc.modifier_key,
                    cc.pet_species_id,
                    cc.crafted_quantity,
                    cc.listing_quantity,
                    cc.output_unit_price,
                    cc.output_p25_price,
                    cc.output_p75_price,
                    cc.output_listing_age_hours,
                    CASE
                        WHEN cc.prev_quantity IS NULL OR cc.prev_quantity = 0 THEN NULL
                        ELSE ((cc.listing_quantity - cc.prev_quantity) / cc.prev_quantity) * 100.0
                    END AS listing_quantity_change_percent,
                    CASE WHEN cc.output_listing_age_hours >= $OUTPUT_NOT_SELLING_HOURS THEN 1 ELSE 0 END AS output_not_selling,
                    rrc.reagent_cost,
                    rrc.reagents_fully_priced,
                    rrc.ah_reagents,
                    rrc.scan_reagents,
                    rrc.vendor_reagents,
                    cc.deposit_per_unit,
                    (cc.output_unit_price * cc.crafted_quantity - rrc.reagent_cost) AS gross_profit,
                    CASE
                        WHEN cc.output_unit_price IS NULL
                            OR cc.prev_unit_price IS NULL
                            OR cc.prev_unit_price = 0 THEN NULL
                        ELSE ((cc.output_unit_price - cc.prev_unit_price) / cc.prev_unit_price) * 100.0
                    END AS output_price_change_percent,
                    CASE
                        WHEN cc.prev_unit_price IS NULL
                            OR rrc.reagent_cost IS NULL THEN NULL
                        ELSE (cc.prev_unit_price * cc.crafted_quantity - rrc.reagent_cost)
                    END AS prev_gross_profit,
                    cc.recipe_name,
                    cc.recipe_media_url,
                    cc.recipe_rank,
                    cc.profession_id,
                    cc.profession_name,
                    cc.skill_tier_name,
                    cc.profession_category_name,
                    ${localizedItemNameSql({ "d.item_name_$it" }, loc, "cc.crafted_item_id")} AS item_name,
                    d.item_media_url,
                    d.quality_id,
                    d.quality_type,
                    COALESCE(d.quality_name_$loc, d.quality_name_en_gb, d.quality_name_en_us) AS quality_name,
                    d.item_class_id,
                    COALESCE(d.item_class_name_$loc, d.item_class_name_en_gb, d.item_class_name_en_us) AS item_class_name,
                    d.item_subclass_id,
                    COALESCE(d.item_subclass_name_$loc, d.item_subclass_name_en_gb, d.item_subclass_name_en_us) AS item_subclass_name,
                    d.expansion_id,
                    ${saleRateSql("s.auction_id = cc.output_auction_id")} AS sale_rate,
                    $SALE_RATE_SOURCE AS sale_rate_source,
                    ${SaleMetricSql.soldPerDay("s.auction_id = cc.output_auction_id")} AS sold_per_day,
                    ${destroy.columns("dv.value * cc.crafted_quantity - rrc.reagent_cost")}
                FROM crafted_current cc
                    LEFT JOIN recipe_reagent_cost rrc
                        ON rrc.recipe_id = cc.recipe_id
                        AND rrc.target_rank = cc.recipe_rank
                    LEFT JOIN v_auction_market_item_details d
                        ON d.item_id = cc.crafted_item_id
                        AND d.game_version_id = $gv
                    LEFT JOIN tsm_region_metric tsm
                        ON tsm.region = ?
                        AND tsm.subject_type = 'ITEM'
                        AND tsm.subject_id = cc.crafted_item_id
                    ${saleStatJoin(request.gameVersion, "cc.crafted_item_id", request.ownSaleSubject)}
                    ${destroy.join("cc.crafted_item_id")}
            ),
            -- Profit after the expected deposit loss at the row's sale rate (DepositLossSql.kt).
            net AS (
                SELECT b.*, ${depositLossSql("b.deposit_per_unit * b.crafted_quantity", "b.sale_rate")} AS deposit_loss FROM base b
            ),
            profits AS (
                SELECT n.*, n.gross_profit - n.deposit_loss AS profit_copper, n.prev_gross_profit - n.deposit_loss AS prev_profit_copper,
                    IF(n.reagent_cost > 0, (n.gross_profit - n.deposit_loss) / n.reagent_cost * 100.0, NULL) AS roi_percent
                FROM net n
            ),
            computed AS (
                SELECT
                    b.*,
                    CASE
                        WHEN b.prev_profit_copper IS NULL OR b.profit_copper IS NULL OR b.prev_profit_copper = 0 THEN NULL
                        ELSE ((b.profit_copper - b.prev_profit_copper) / b.prev_profit_copper) * 100.0
                    END AS profit_change_percent
                FROM profits b
            )
            """.trimIndent()
    }

    private fun buildOrderBySql(request: CraftingSearchRequest): String {
        val dir = if (request.sortDirection.equals("desc", ignoreCase = true)) "DESC" else "ASC"
        val primary =
            request.ruleFilter?.sort?.let { "(($it) IS NULL) ASC, $it $dir" } ?: when (request.sortBy) {
                // Outputs whose cheapest listing has not sold for a day are joke prices: rank them after the rest.
                "profit", "roiPercent" -> {
                    val col = sortColumns.getValue(request.sortBy)
                    "((wrapped.$col) IS NULL) ASC, wrapped.output_not_selling ASC, wrapped.$col $dir"
                }
                "reagentCost", "outputPrice", "listingQuantity",
                "outputPriceChangePercent", "profitChangePercent", "saleRate", "soldPerDay", "destroyMargin",
                -> {
                    val col = sortColumns.getValue(request.sortBy)
                    "((wrapped.$col) IS NULL) ASC, wrapped.$col $dir"
                }
                else -> {
                    val col = sortColumns[request.sortBy] ?: sortColumns.getValue("itemName")
                    "wrapped.$col $dir"
                }
            }
        return "ORDER BY $primary, wrapped.item_name ASC, wrapped.recipe_id ASC, wrapped.bonus_key ASC, wrapped.modifier_key ASC, wrapped.pet_species_id ASC"
    }

    private fun buildWhereSql(
        request: CraftingSearchRequest,
        params: MutableList<Any?>,
    ): String {
        val predicates = mutableListOf<String>()
        appendCraftingQueryPredicate(predicates, params, request.query)
        appendCraftingInPredicate(predicates, params, "c.profession_id", request.professionIds)
        appendCraftingInPredicate(predicates, params, "c.expansion_id", request.expansionIds)
        appendCraftingInPredicate(predicates, params, "c.quality_id", request.qualityIds)
        if (request.requireCompleteReagentPricing) {
            predicates.add("c.reagents_fully_priced = 1")
        }
        if (!request.includeUnlisted) {
            predicates.add("c.output_unit_price IS NOT NULL")
        }
        appendCraftingRangePredicates(predicates, params, request)
        appendCraftingReagentPredicate(predicates, params, request)
        destroyPredicate(request.destroy, "c.destroy_value", "c.destroy_margin")?.let(predicates::add)
        request.ruleFilter?.let { filter ->
            filter.where?.let(predicates::add)
            params.addAll(filter.params)
        }
        return if (predicates.isEmpty()) "" else "WHERE " + predicates.joinToString(" AND ")
    }

    private fun hourColumnSuffix(hour: Int): String {
        require(hour in 0..23) { "Hour must be between 0 and 23: $hour" }
        return hour.toString().padStart(2, '0')
    }

    /** For integration tests: `EXPLAIN` / `ANALYZE` against real MariaDB. */
    internal fun buildCraftingSearchPagedSqlForExplain(request: CraftingSearchRequest): Pair<String, Array<Any?>> {
        val params = ArrayList<Any?>()
        val withSql = buildWithSql(request, params)
        val whereSql = buildWhereSql(request, params)
        val offset = request.page * request.pageSize
        params.add(request.pageSize)
        params.add(offset)
        return Pair(buildCraftingPagedSql(withSql, whereSql, buildOrderBySql(request)), params.toTypedArray())
    }
}
