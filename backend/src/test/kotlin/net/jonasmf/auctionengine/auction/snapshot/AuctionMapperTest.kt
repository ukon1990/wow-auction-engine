package net.jonasmf.auctionengine.auction.snapshot

import net.jonasmf.auctionengine.constant.AuctionTimeLeft
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.dbo.rds.realm.AuctionHouse
import net.jonasmf.auctionengine.dbo.rds.realm.ConnectedRealm
import net.jonasmf.auctionengine.dbo.rds.realm.ConnectedRealmUpdateHistory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AuctionMapperTest {
    @Test
    fun `auction ids of the longest synthetic Forever house id fit the 70 character column and stay stable`() {
        val id = -4_000_125
        val realm = ConnectedRealm(id = id, auctionHouse = AuctionHouse(connectedId = id, region = Region.Taiwan))
        val history = ConnectedRealmUpdateHistory(auctionCount = 1, connectedRealm = realm)
        val hash = AuctionVariantKeyUtility.variantHash(id, 19019, "", "", null, null, null, null, null)

        val auctionId = FlatAuction(hash, 1L, 19019, buyout = 100, bid = null, quantity = 1, timeLeft = AuctionTimeLeft.LONG).toDBO(realm, history).id

        assertEquals("-4000125-${hash.take(61)}", auctionId)
        assertEquals(70, auctionId?.length)
    }
}
