package net.jonasmf.auctionengine.auction

import net.jonasmf.auctionengine.addon.SaleStatsService
import net.jonasmf.auctionengine.auction.repository.DESTROY_MAX_VALUE
import net.jonasmf.auctionengine.auction.repository.DESTROY_MIN_CASTS
import net.jonasmf.auctionengine.auction.repository.DestroyYieldRow
import net.jonasmf.auctionengine.auction.repository.ItemDestroyRepository
import net.jonasmf.auctionengine.generated.model.ItemDestroy
import net.jonasmf.auctionengine.generated.model.ItemDestroyYieldsInner
import net.jonasmf.auctionengine.generated.model.ItemDestroyYieldsInnerResultsInner
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import kotlin.math.roundToLong

private val QUALITY_BY_NUMBER = mapOf("2" to "UNCOMMON", "3" to "RARE", "4" to "EPIC")
private val ACTIONS = mapOf("d" to "disenchant", "m" to "mill", "p" to "prospect")

/** The "Destroy" section of item detail: an item's destroy group and its yields per source, priced on the house. */
@Service
class ItemDestroyService(
    private val contextService: AuctionContextService,
    private val repository: ItemDestroyRepository,
    private val saleStats: SaleStatsService,
) {
    fun itemDestroy(
        itemId: Int,
        region: String,
        realmSlug: String,
        locale: String?,
        subject: String?,
    ): ItemDestroy {
        val context = contextService.resolve(region, realmSlug, locale)
        val rows =
            if (context.hasDestroyValues) {
                repository.yields(
                    context.gameVersion,
                    saleStats.ownSaleSubject(subject),
                    itemId,
                    context.selectedSnapshot.connectedRealmId,
                    context.commoditySnapshot.connectedRealmId,
                    context.localeColumnSuffix,
                )
            } else {
                emptyList()
            }
        val noYields = ResponseStatusException(HttpStatus.NOT_FOUND, "No destroy yields for the item")
        if (rows.isEmpty()) throw noYields
        val buyPrice = rows.first().buyPrice
        // An item that both mills and prospects (none should) shows the action worth most.
        val (groupKey, yields) =
            rows
                .groupBy { it.groupKey }
                .mapValues { (_, group) -> group.groupBy { it.source }.values.map { it.toYield(buyPrice) } }
                .maxBy { (_, yields) -> yields.first().takeIf { it.trusted }?.valuePerItem ?: Long.MIN_VALUE }
        // Disenchant keys are d:<expansion>:<quality>:<W|A>[:<band>], mill and prospect keys m:<herb> and p:<ore>.
        val parts = groupKey.split(':')
        val band = parts.getOrNull(4)?.toIntOrNull()
        return ItemDestroy(
            action = ItemDestroy.Action.forValue(ACTIONS[parts[0]] ?: throw noYields),
            groupKey = groupKey,
            quality = QUALITY_BY_NUMBER[parts.getOrNull(2)],
            gearType = parts.getOrNull(3)?.let { if (it == "W") ItemDestroy.GearType.WEAPON else ItemDestroy.GearType.ARMOR },
            itemLevelMin = band?.let { it - 4 },
            itemLevelMax = band,
            buyPrice = buyPrice,
            minCasts = DESTROY_MIN_CASTS,
            yields = yields,
        )
    }
}

/** One source's results (rows of one group and source, in pick order). */
private fun List<DestroyYieldRow>.toYield(buyPrice: Long?): ItemDestroyYieldsInner {
    val first = first()
    val inputsPerCast = if (first.inputs != null && first.casts != null) first.inputs.toDouble() / first.casts else null
    val value = mapNotNull { it.value }.takeIf { it.isNotEmpty() }?.sum()?.roundToLong()?.coerceAtMost(DESTROY_MAX_VALUE)
    return ItemDestroyYieldsInner(
        source = ItemDestroyYieldsInner.Source.forValue(first.source),
        trusted = first.pick <= 3,
        casts = first.casts,
        players = first.players,
        dataBuild = first.dataBuild,
        inputsPerCast = inputsPerCast,
        valuePerItem = value,
        margin = if (value != null && buyPrice != null) value - buyPrice else null,
        unpricedShare = filter { it.price == null }.sumOf { it.perInput } / sumOf { it.perInput }.coerceAtLeast(Double.MIN_VALUE),
        results =
            map {
                ItemDestroyYieldsInnerResultsInner(
                    itemId = it.resultItemId,
                    name = it.name,
                    quality = it.quality,
                    mediaUrl = it.mediaUrl,
                    perInput = it.perInput,
                    perCast = inputsPerCast?.times(it.perInput),
                    chance = it.chance,
                    price = it.price,
                    priceSource = it.priceSource?.let(ItemDestroyYieldsInnerResultsInner.PriceSource::forValue),
                    priceCapped = it.priceCapped,
                    value = it.value,
                )
            },
    )
}
