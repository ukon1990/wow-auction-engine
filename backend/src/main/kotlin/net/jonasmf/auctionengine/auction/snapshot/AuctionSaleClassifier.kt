package net.jonasmf.auctionengine.auction.snapshot

import net.jonasmf.auctionengine.constant.AuctionTimeLeft

/** A listing as the previous snapshot stored it. */
class PreviousListing(
    val id: Long,
    val buyout: Long?,
    val quantity: Int,
    val timeLeft: AuctionTimeLeft?,
)

/** What happened to the listings of one variant between two snapshots, in units. */
data class SaleCounts(
    var sold: Int = 0,
    var expired: Int = 0,
    var cancelled: Int = 0,
    var soldValue: Long = 0,
) {
    val isEmpty get() = sold == 0 && expired == 0 && cancelled == 0
}

/**
 * Estimates why the listings of one variant changed or left between two snapshots. Blizzard does not say, so:
 * - fewer units on the same listing were bought (a cancel removes the whole listing);
 * - a listing gone with under two hours left expired: with hourly snapshots it can run out before it is seen
 *   with under 30 minutes left, and the cheapest listings would otherwise count as sold;
 * - a listing gone while a cheaper one of the previous snapshot is still there was not bought, so it was cancelled;
 * - where buyers pick a listing themselves ([cheapestFirst] false), a new listing with the same quantity at the
 *   same or a lower price is the seller reposting, so the old one was cancelled;
 * - everything else was sold.
 *
 * Listings without a buyout or without a stored [PreviousListing.timeLeft] are left out. A listing posted and
 * bought between the two snapshots is never seen, so the sold counts are a lower bound.
 */
fun classifyEndedListings(
    previous: List<PreviousListing>,
    current: List<FlatAuction>,
    cheapestFirst: Boolean,
): SaleCounts {
    val currentById = current.associateBy(FlatAuction::auctionId)
    val cheapestSurvivor = previous.filter { it.id in currentById }.mapNotNull { it.buyout }.minOrNull()
    val previousIds = previous.mapTo(HashSet()) { it.id }
    val newListings =
        if (cheapestFirst) mutableListOf() else current.filterTo(mutableListOf()) { it.auctionId !in previousIds }
    val counts = SaleCounts()

    fun sold(
        units: Int,
        price: Long,
    ) {
        counts.sold += units
        // Commodities are priced per unit, other listings as a whole.
        counts.soldValue += if (cheapestFirst) price * units else price
    }

    for (listing in previous) {
        val price = listing.buyout ?: continue
        val unitsLeft = currentById[listing.id]?.quantity
        if (unitsLeft != null) {
            if (unitsLeft < listing.quantity) sold(listing.quantity - unitsLeft, price)
            continue
        }
        when (fateOf(listing, price, cheapestSurvivor, newListings)) {
            Fate.SOLD -> sold(listing.quantity, price)
            Fate.EXPIRED -> counts.expired += listing.quantity
            Fate.CANCELLED -> counts.cancelled += listing.quantity
            null -> Unit
        }
    }
    return counts
}

private enum class Fate { SOLD, EXPIRED, CANCELLED }

/** Why a listing that is no longer there left; null when its time left was not stored. */
private fun fateOf(
    gone: PreviousListing,
    price: Long,
    cheapestSurvivor: Long?,
    newListings: MutableList<FlatAuction>,
): Fate? {
    val timeLeft = gone.timeLeft ?: return null
    val notBought = cheapestSurvivor != null && price > cheapestSurvivor
    return when {
        timeLeft == AuctionTimeLeft.SHORT || timeLeft == AuctionTimeLeft.MEDIUM -> Fate.EXPIRED
        notBought || newListings.removeRepostOf(gone, price) -> Fate.CANCELLED
        else -> Fate.SOLD
    }
}

private fun MutableList<FlatAuction>.removeRepostOf(
    listing: PreviousListing,
    price: Long,
): Boolean {
    val index = indexOfFirst { it.quantity == listing.quantity && (it.buyout ?: Long.MAX_VALUE) <= price }
    if (index >= 0) removeAt(index)
    return index >= 0
}
