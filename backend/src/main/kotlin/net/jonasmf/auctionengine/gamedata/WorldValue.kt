package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.generated.model.WorldSourceDropsInnerItemsInner.ValueKind
import net.jonasmf.auctionengine.generated.model.WorldSourceDropsInnerValuePerLoot
import kotlin.math.floor

/** Tradewright's defaults (`FarmLogic`): the AH cut, and the turnover an item needs to count at its AH price. */
private const val AUCTION_CUT = 0.05
private const val MIN_SOLD_PER_DAY = 1.0

/** An item's prices on the requested house; any of them unknown. */
data class ItemPrice(
    /** Blizzard's vendor sell price. */
    val vendor: Long?,
    /** The current unit price on the house. */
    val usual: Long?,
    val soldPerDay: Double?,
)

data class ItemValue(
    val copper: Double,
    val kind: ValueKind,
)

/**
 * What one item counts for (`FarmLogic.ItemValue`): an item that sells at least once a day counts at the better of its
 * vendor price and its usual price after the cut ("auction"), anything else at its vendor price; null when neither
 * is known.
 */
fun ItemPrice.value(): ItemValue? {
    val net = usual?.takeIf { (soldPerDay ?: 0.0) >= MIN_SOLD_PER_DAY }?.let { it * (1 - AUCTION_CUT) }
    return when {
        net != null && net > (vendor ?: 0) -> ItemValue(net, ValueKind.AUCTION)
        vendor != null -> ItemValue(vendor.toDouble(), ValueKind.VENDOR)
        else -> null
    }
}

/** One item a source dropped: [amount] over all its loots. */
data class LootedItem(
    val amount: Int,
    val price: ItemPrice,
)

/**
 * What one loot is worth (`RouteLogic.SourceWorth`): coin per loot plus, per item, amount per loot × its value,
 * each rounded to whole copper and split by value kind.
 */
fun lootWorth(
    opened: Int,
    coin: Long?,
    items: List<LootedItem>,
): WorldSourceDropsInnerValuePerLoot {
    val loots = opened.coerceAtLeast(1)
    val coinPerLoot = round((coin ?: 0).toDouble() / loots)
    val byKind =
        items
            .mapNotNull { item -> item.price.value()?.let { it.kind to round(item.amount.toDouble() / loots * it.copper) } }
            .groupBy({ it.first }, { it.second })
            .mapValues { it.value.sum() }
    val vendor = byKind[ValueKind.VENDOR] ?: 0
    val auction = byKind[ValueKind.AUCTION] ?: 0
    return WorldSourceDropsInnerValuePerLoot(coinPerLoot, vendor, auction, coinPerLoot + vendor + auction)
}

internal fun round(copper: Double): Long = floor(copper + 0.5).toLong()
