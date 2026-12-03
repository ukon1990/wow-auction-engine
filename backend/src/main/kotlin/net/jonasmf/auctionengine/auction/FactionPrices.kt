package net.jonasmf.auctionengine.auction

import net.jonasmf.auctionengine.auction.repository.FactionPriceRow
import net.jonasmf.auctionengine.generated.model.AuctionMarketFactionPrice
import java.time.ZoneOffset

/** One entry per house of the selected WoW Forever ruleset, in the context's order (Alliance, Horde, Blackwater). */
fun AuctionContext.factionPrices(rows: List<FactionPriceRow>): List<AuctionMarketFactionPrice> {
    val rowsById = rows.associateBy { it.connectedRealmId }
    return factionHouses.map { house ->
        val row = rowsById[house.connectedRealmId]
        AuctionMarketFactionPrice(
            faction = AuctionMarketFactionPrice.Faction.forValue(house.faction.slug),
            realmSlug = house.slug,
            selected = house.selected,
            price = row?.price,
            quantity = row?.quantity,
            priceChangePercent = percentChange(row?.price, row?.previousPrice),
            auctionHouseLastModified = row?.lastModified?.atOffset(ZoneOffset.UTC),
        )
    }
}

private fun percentChange(
    current: Long?,
    previous: Long?,
): Double? = if (current == null || previous == null || previous == 0L) null else (current - previous) * 100.0 / previous
