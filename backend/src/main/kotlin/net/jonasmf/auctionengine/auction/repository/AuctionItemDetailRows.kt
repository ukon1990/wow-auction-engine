package net.jonasmf.auctionengine.auction.repository

import java.time.LocalDate
import java.time.OffsetDateTime

data class AuctionItemDetailDailyRow(
    val statDate: LocalDate,
    val pointTimestamp: OffsetDateTime,
    val minPrice: Long?,
    val avgPrice: Double?,
    val p25Price: Long?,
    val p75Price: Long?,
    val maxPrice: Long?,
    val minQuantity: Long?,
    val avgQuantity: Double?,
    val maxQuantity: Long?,
)

data class AuctionItemDetailHourlyRow(
    val timestamp: OffsetDateTime,
    val hourOfDay: Int,
    val minPrice: Long?,
    val avgPrice: Double?,
    val p25Price: Long?,
    val p75Price: Long?,
    val maxPrice: Long?,
    val totalQuantity: Long?,
)

data class AuctionItemDetailPieRow(
    val hourOfDay: Int,
    val quantity: Long?,
    val fraction: Double,
)

data class AuctionItemHeaderRow(
    val itemId: Int,
    val itemName: String,
    val itemMediaUrl: String? = null,
    val qualityId: Int? = null,
    val qualityType: String? = null,
    val qualityName: String? = null,
    val itemClassId: Int? = null,
    val itemClassName: String? = null,
    val itemSubclassId: Int? = null,
    val itemSubclassName: String? = null,
    val expansionId: Int? = null,
    val expansionName: String? = null,
    val recipeId: Int? = null,
    val recipeRank: Int? = null,
    val recipeName: String? = null,
    val recipeMediaUrl: String? = null,
    val saleRate: Double? = null,
    val soldPerDay: Double? = null,
    val craftedByRecipeCount: Int = 0,
    val reagentInRecipeCount: Int = 0,
)

/** Hourly price and quantity at the snapshot hour plus the current p25/p75 of the cheapest matching variant. */
data class AuctionItemSnapshotRow(
    val price: Long? = null,
    val quantity: Long? = null,
    val p25Price: Long? = null,
    val p75Price: Long? = null,
)

data class AuctionItemCurrentListingRow(
    val price: Long,
    val quantity: Int,
)

data class AuctionItemCraftingRow(
    val recipeId: Int,
    val recipeRank: Int?,
    val recipeName: String,
    val recipeMediaUrl: String?,
    val craftedQuantity: Int,
    val reagentCost: Long?,
    val reagentsFullyPriced: Boolean,
    val outputUnitPrice: Long?,
    val profit: Long?,
    val roiPercent: Double?,
    /** Set once the expected deposit loss at [saleRate] is in [profit]. */
    val depositLoss: Long? = null,
    val depositPerUnit: Double? = null,
    val saleRate: Double? = null,
    val saleRateSource: String? = null,
)

data class AuctionItemCraftingReagentRow(
    val recipeId: Int,
    val itemId: Int,
    val name: String,
    val mediaUrl: String?,
    val quality: String? = null,
    val quantity: Int,
    val unitPrice: Long?,
    val lineTotal: Long?,
    val purchaseRank: Int?,
    val priceSource: String? = null,
    val priceCapped: Boolean = false,
)

data class AuctionItemCraftingAnalyticsDailyRow(
    val statDate: LocalDate,
    val profit: Long?,
    val roiPercent: Double?,
    val reagentCost: Long?,
    val outputUnitPrice: Long?,
)

data class AuctionItemCraftingHeatmapRow(
    val dayOfWeek: Int,
    val hourOfDay: Int,
    val profit: Double?,
    val outputUnitPrice: Double?,
    val roiPercent: Double?,
    val sampleCount: Int,
)
