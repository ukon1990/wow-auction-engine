package net.jonasmf.auctionengine.auction.repository

import net.jonasmf.auctionengine.constant.GameVersion
import java.sql.Date
import java.time.LocalDate

/** [variantKeys] (bonus key, modifier key, pet species id) narrows the sale estimate of [connectedRealmId] to one variant. */
internal fun AuctionItemDetailRepository.loadItemHeader(
    itemId: Int, localeColumnSuffix: String, gameVersion: GameVersion, tsmRegion: String?,
    connectedRealmId: Int, variantKeys: List<Any?>,
): AuctionItemHeaderRow? {
    val variantWhere =
        if (variantKeys.isEmpty()) "" else "AND sa.bonus_key <=> ? AND sa.modifier_key <=> ? AND COALESCE(sa.pet_species_id, -1) = ?"
    val saleScope =
        "s.auction_id IN (SELECT sa.id FROM auction sa WHERE sa.connected_realm_id = $connectedRealmId AND sa.item_id = d.item_id $variantWhere)"
    return jdbcTemplate.query(
        """
        SELECT d.item_id,
               COALESCE(d.item_name_$localeColumnSuffix, d.item_name_en_gb, d.item_name_en_us) AS item_name,
               d.item_media_url, d.quality_id, d.quality_type,
               COALESCE(d.quality_name_$localeColumnSuffix, d.quality_name_en_gb, d.quality_name_en_us) AS quality_name,
               d.item_class_id,
               COALESCE(d.item_class_name_$localeColumnSuffix, d.item_class_name_en_gb, d.item_class_name_en_us) AS item_class_name,
               d.item_subclass_id,
               COALESCE(d.item_subclass_name_$localeColumnSuffix, d.item_subclass_name_en_gb, d.item_subclass_name_en_us) AS item_subclass_name,
               d.expansion_id, COALESCE(e_l.$localeColumnSuffix, e_l.en_gb, e_l.en_us, e.slug) AS expansion_name,
               d.recipe_id, d.recipe_rank,
               COALESCE(d.recipe_name_$localeColumnSuffix, d.recipe_name_en_gb, d.recipe_name_en_us) AS recipe_name,
               d.recipe_media_url,
               ${SaleMetricSql.saleRate(saleScope)} AS sale_rate,
               ${SaleMetricSql.soldPerDay(saleScope)} AS sold_per_day,
               (SELECT COUNT(DISTINCT output.recipe_id) FROM v_recipe_crafted_output output
                WHERE output.crafted_item_id = d.item_id AND output.game_version_id = d.game_version_id) AS crafted_by_recipe_count,
               (SELECT COUNT(DISTINCT rr.recipe_id) FROM v_recipe_reagent rr
                    LEFT JOIN recipe_reagent_rank rrk ON rrk.recipe_reagent_id = rr.internal_id
                WHERE rr.game_version_id = d.game_version_id AND (rr.item_id = d.item_id OR rrk.item_id = d.item_id)) AS reagent_in_recipe_count
        FROM v_auction_market_item_details d
        LEFT JOIN expansion e ON e.id = d.expansion_id
        LEFT JOIN locale e_l ON e_l.id = e.name_id
        LEFT JOIN tsm_region_metric tsm ON tsm.region = ? AND tsm.subject_type = 'ITEM' AND tsm.subject_id = d.item_id
        WHERE d.item_id = ? AND d.game_version_id = ${gameVersion.id}
        LIMIT 1
        """.trimIndent(),
        AuctionItemDetailRowMappers.headerRowMapper,
        *(variantKeys + variantKeys + listOf(tsmRegion, itemId)).toTypedArray(),
    ).firstOrNull()
}

/**
 * Price and quantity come from the hourly stats of the snapshot hour. The percentiles come from the latest auction
 * snapshot, from the cheapest matching variant, like the market list (`AuctionSearchRepository`).
 */
internal fun AuctionItemDetailRepository.loadSnapshotMetrics(
    connectedRealmId: Int, itemId: Int, statDate: LocalDate, hourOfDay: Int, variant: Boolean,
    bonusKey: String, modifierKey: String, petSpeciesId: Int,
): AuctionItemSnapshotRow {
    val hourlyVariantWhere = if (variant) "AND bonus_key <=> ? AND modifier_key <=> ? AND pet_species_id = ?" else ""
    val auctionVariantWhere =
        if (variant) "AND a.bonus_key <=> ? AND a.modifier_key <=> ? AND COALESCE(a.pet_species_id, -1) = ?" else ""
    val sql = """
        SELECT hourly.price, hourly.qty, current_auction.p25, current_auction.p75
        FROM (
            SELECT MIN(price) AS price, SUM(quantity) AS qty
            FROM v_auction_house_prices
            WHERE connected_realm_id = ? AND item_id = ? AND date = ? AND hour_of_day = ?
            $hourlyVariantWhere
        ) hourly
        LEFT JOIN (
            SELECT a.p25, a.p75
            FROM auction a
            WHERE a.connected_realm_id = ? AND a.item_id = ? AND a.buyout IS NOT NULL
              AND a.update_history_id = (
                  SELECT MAX(id) FROM connected_realm_update_history WHERE connected_realm_id = ?
              )
              $auctionVariantWhere
            ORDER BY a.buyout ASC, a.bonus_key, a.modifier_key, a.pet_species_id
            LIMIT 1
        ) current_auction ON 1 = 1
    """.trimIndent()
    val variantParams = if (variant) listOf(bonusKey, modifierKey, petSpeciesId) else emptyList()
    val params =
        listOf<Any?>(connectedRealmId, itemId, Date.valueOf(statDate), hourOfDay) + variantParams +
            listOf(connectedRealmId, itemId, connectedRealmId) + variantParams
    return jdbcTemplate.query(sql, AuctionItemDetailRowMappers.snapshotRowMapper, *params.toTypedArray()).firstOrNull()
        ?: AuctionItemSnapshotRow()
}

internal fun AuctionItemDetailRepository.recipeProducesItem(recipeId: Int, itemId: Int, gameVersion: GameVersion): Boolean =
    jdbcTemplate.queryForObject(
        "SELECT EXISTS (SELECT 1 FROM v_recipe_crafted_output WHERE recipe_id = ? AND crafted_item_id = ? AND game_version_id = ${gameVersion.id})",
        Boolean::class.java,
        recipeId,
        itemId,
    ) == true

/** True when the house has hourly stats for the item on or after [fromDate]. */
internal fun AuctionItemDetailRepository.itemTradedInHouse(connectedRealmId: Int, itemId: Int, fromDate: LocalDate): Boolean =
    jdbcTemplate.queryForObject(
        "SELECT EXISTS (SELECT 1 FROM v_auction_house_prices WHERE connected_realm_id = ? AND item_id = ? AND date >= ?)",
        Boolean::class.java,
        connectedRealmId,
        itemId,
        Date.valueOf(fromDate),
    ) == true
