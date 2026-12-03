package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.generated.model.WorldSourceDropsInnerItemsInner.ValueKind
import net.jonasmf.auctionengine.generated.model.LootWorth
import net.jonasmf.auctionengine.generated.model.WorldProfession
import net.jonasmf.auctionengine.generated.model.WorthByProfession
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
    /** Disenchanting one of this gear on the house (docs/destroy-value.md); null for anything else. */
    val disenchant: Long? = null,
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

/** One item a source dropped: [amount] over all its loots; [profession] gathers it (gather loot only). */
data class LootedItem(
    val amount: Int,
    val price: ItemPrice,
    val profession: WorldProfession? = null,
)

/**
 * What one loot is worth (`RouteLogic.SourceWorth`): coin per loot plus, per item, amount per loot × its value,
 * each rounded to whole copper and split by value kind.
 */
fun lootWorth(
    opened: Int,
    coin: Long?,
    items: List<LootedItem>,
): LootWorth {
    val loots = opened.coerceAtLeast(1)
    val coinPerLoot = round((coin ?: 0).toDouble() / loots)
    val byKind =
        items
            .mapNotNull { item -> item.price.value()?.let { it.kind to round(item.amount.toDouble() / loots * it.copper) } }
            .groupBy({ it.first }, { it.second })
            .mapValues { it.value.sum() }
    val vendor = byKind[ValueKind.VENDOR] ?: 0
    val auction = byKind[ValueKind.AUCTION] ?: 0
    return LootWorth(coinPerLoot, vendor, auction, coinPerLoot + vendor + auction)
}

/** What disenchanting the gear among [items] adds per loot: amount per loot × max(0, disenchant value − item value). */
fun disenchantUplift(
    opened: Int,
    items: List<LootedItem>,
): Long =
    round(
        items.sumOf { item ->
            item.price.disenchant?.let { (it - (item.price.value()?.copper ?: 0.0)).coerceAtLeast(0.0) * item.amount } ?: 0.0
        } / opened.coerceAtLeast(1),
    )

/**
 * One source's loots per way of looting: kill (or object) as [main], its [pickpocket] and its [gather] loot, with the
 * [gatherKills] of the collectors and epochs that gathered from the corpse.
 */
data class SourceLoot(
    val opened: Int,
    val coin: Long?,
    val main: List<LootedItem>,
    val pickpocket: LootWorth? = null,
    val gather: List<LootedItem> = emptyList(),
    val gatherKills: Int = 0,
)

/**
 * Worth per kill (per loot for objects) by profession: the main loot, gathering per kill split by the results'
 * profession (gather value ÷ the gatherers' kills, which is gathers per kill × value per gather for a player who
 * gathers), one pickpocket, and what disenchanting the main loot's gear adds.
 */
fun SourceLoot.worthByProfession(): WorthByProfession {
    val gathering = { profession: WorldProfession ->
        if (gatherKills > 0) lootWorth(gatherKills, null, gather.filter { it.profession == profession }).total else 0
    }
    return WorthByProfession(
        base = lootWorth(opened, coin, main).total,
        skinning = gathering(WorldProfession.SKINNING),
        herbalism = gathering(WorldProfession.HERBALISM),
        mining = gathering(WorldProfession.MINING),
        enchanting = disenchantUplift(opened, main),
        pickpocket = pickpocket?.total ?: 0,
    )
}

/** [WorthByProfession.base] plus the parts of [professions]. */
fun WorthByProfession.with(professions: Collection<WorldProfession>): Long =
    base +
        professions.sumOf {
            when (it) {
                WorldProfession.SKINNING -> skinning
                WorldProfession.HERBALISM -> herbalism
                WorldProfession.MINING -> mining
                WorldProfession.ENCHANTING -> enchanting
                WorldProfession.PICKPOCKET -> pickpocket
            }
        }

internal fun round(copper: Double): Long = floor(copper + 0.5).toLong()
