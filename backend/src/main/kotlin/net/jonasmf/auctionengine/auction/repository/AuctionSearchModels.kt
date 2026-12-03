package net.jonasmf.auctionengine.auction.repository

import net.jonasmf.auctionengine.constant.GameVersion
import java.time.LocalDate

data class AuctionSearchRequest(
    val gameVersion: GameVersion,
    val tsmRegion: String?,
    val selectedConnectedRealmId: Int,
    val selectedDate: LocalDate,
    val selectedHour: Int,
    val commodityConnectedRealmId: Int,
    val commodityDate: LocalDate,
    val commodityHour: Int,
    val localeColumnSuffix: String,
    val page: Int,
    val pageSize: Int,
    val sortBy: String,
    val sortDirection: String,
    val query: String?,
    val qualityIds: List<Int>,
    val itemClassIds: List<Int>,
    val itemSubclassIds: List<Int>,
    val expansionIds: List<Int>,
    val recipeOnly: Boolean?,
    val minPrice: Long?,
    val maxPrice: Long?,
    val minQuantity: Long?,
    val maxQuantity: Long?,
    val minSaleRatePercent: Double?,
    val maxSaleRatePercent: Double?,
    val minSoldPerDay: Double?,
    val maxSoldPerDay: Double?,
    val ruleFilter: RuleFilter? = null,
    /** The other houses of the selected WoW Forever ruleset; empty for other game versions. */
    val factionHouseIds: List<Int> = emptyList(),
    /** `buy`, `sell` or null; see the `factionDeal` search parameter. */
    val factionDeal: String? = null,
    val minFactionGapPercent: Double = 10.0,
    /** Signed-in caller who prefers their own data (sale rates and destroy yields). */
    val ownSaleSubject: String? = null,
    /** `destroyable`, `profitable` or null; see the `destroy` search parameter. */
    val destroy: String? = null,
)

/**
 * A dashboard's rules for the market or crafting search, built only from the dashboard field registry: [where]
 * (null: every row) with `?` placeholders bound to [params], and [sort], an expression that replaces the sort key.
 */
data class RuleFilter(
    val where: String?,
    val params: List<Any?>,
    val sort: String?,
)

data class AuctionSearchResult(
    val rows: List<AuctionRow>,
    val totalItems: Long,
)

data class AuctionRow(
    val itemId: Int,
    val itemName: String,
    val itemMediaUrl: String?,
    val itemRank: Int?,
    val qualityId: Int?,
    val qualityType: String?,
    val qualityName: String?,
    val itemClassId: Int?,
    val itemClassName: String?,
    val itemSubclassId: Int?,
    val itemSubclassName: String?,
    val recipeId: Int?,
    val recipeRank: Int?,
    val recipeName: String?,
    val recipeMediaUrl: String?,
    /** True when the listing is on the region's commodity house rather than the selected realm. */
    val commodity: Boolean,
    val bonusKey: String,
    val modifierKey: String,
    val petSpeciesId: Int,
    val price: Long,
    val p25Price: Long?,
    val p75Price: Long?,
    val quantity: Long,
    /** Price and quantity of the same variant at the snapshot hour one day earlier; null when not recorded. */
    val previousPrice: Long?,
    val previousQuantity: Long?,
    val saleRate: Double?,
    val saleRateSource: String?,
    val soldPerDay: Double?,
    val tsmMarketValue: Long?,
    val tsmHistorical: Long?,
    val usualPrice: Long? = null,
    val vendorSellPrice: Long?,
    /** Lowest buyout on each other house of the WoW Forever ruleset, in `factionHouseIds` order; empty otherwise. */
    val factionPrices: List<Long?> = emptyList(),
    /** See [AuctionFactionSql.GAP]; null when no other house lists the variant. */
    val factionGapPercent: Double? = null,
    /** Null when the item has no destroy group with yields. */
    val destroy: DestroyValue? = null,
    /** Rows matching the search across all pages. */
    val totalItems: Long,
)

data class AuctionFilterOptionRow(
    val id: String,
    val label: String,
    val parentId: String? = null,
    val qualityType: String? = null,
)
