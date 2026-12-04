package net.jonasmf.auctionengine.auction.snapshot

import net.jonasmf.auctionengine.constant.AuctionTimeLeft
import net.jonasmf.auctionengine.constant.AuctionTimeLeft.LONG
import net.jonasmf.auctionengine.constant.AuctionTimeLeft.MEDIUM
import net.jonasmf.auctionengine.constant.AuctionTimeLeft.SHORT
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AuctionSaleClassifierTest {
    @Test
    fun `units missing from a listing that is still there were bought`() {
        val counts = classifyEndedListings(listOf(previous(1, price = 100, quantity = 50)), listOf(current(1, 100, 30)), true)

        assertEquals(SaleCounts(sold = 20, soldValue = 2_000), counts)
    }

    @Test
    fun `a listing gone with under two hours left expired, even when it was the cheapest`() {
        val previous = listOf(previous(1, price = 100, quantity = 5, timeLeft = SHORT), previous(2, price = 100, timeLeft = MEDIUM))

        val counts = classifyEndedListings(previous, emptyList(), true)

        assertEquals(SaleCounts(expired = 6), counts)
    }

    @Test
    fun `a listing gone while a cheaper one is still there was not bought`() {
        val previous =
            listOf(
                previous(1, price = 100),
                previous(2, price = 150, quantity = 3, timeLeft = LONG),
                previous(3, price = 160, quantity = 4, timeLeft = MEDIUM),
            )

        val counts = classifyEndedListings(previous, listOf(current(1, 100)), true)

        assertEquals(SaleCounts(expired = 4, cancelled = 3), counts)
    }

    @Test
    fun `a listing gone at or below the cheapest remaining price was sold`() {
        val previous = listOf(previous(1, price = 90, quantity = 10), previous(2, price = 100), previous(3, price = 100))

        // The cheaper new listing 4 was posted after the purchase and, with another quantity, is no repost.
        val commodity = classifyEndedListings(previous, listOf(current(3, 100), current(4, 80, 7)), cheapestFirst = true)
        val realm = classifyEndedListings(previous, listOf(current(3, 100)), cheapestFirst = false)

        assertEquals(SaleCounts(sold = 11, soldValue = 1_000), commodity)
        assertEquals(SaleCounts(sold = 11, soldValue = 190), realm)
    }

    @Test
    fun `a listing reposted at the same or a lower price was cancelled`() {
        val previous = listOf(previous(1, price = 100), previous(2, price = 100))

        // Listing 3 undercuts one of the two; listing 4 is priced higher, so it is no repost of the other.
        for (cheapestFirst in listOf(true, false)) {
            val counts = classifyEndedListings(previous, listOf(current(3, 95), current(4, 120)), cheapestFirst)

            assertEquals(SaleCounts(sold = 1, cancelled = 1, soldValue = 100), counts)
        }
    }

    @Test
    fun `listings without a buyout or a stored time left are left out`() {
        val previous = listOf(previous(1, price = null), previous(2, price = 100, timeLeft = null))

        assertEquals(SaleCounts(), classifyEndedListings(previous, emptyList(), cheapestFirst = false))
    }

    private fun previous(
        id: Long,
        price: Long?,
        quantity: Int = 1,
        timeLeft: AuctionTimeLeft? = LONG,
    ) = PreviousListing(id, price, quantity, timeLeft)

    private fun current(
        id: Long,
        price: Long,
        quantity: Int = 1,
    ) = FlatAuction("variant", id, 19019, buyout = price, bid = null, quantity = quantity, timeLeft = LONG)
}
