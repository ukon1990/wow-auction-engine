package net.jonasmf.auctionengine.auction.snapshot

import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses.Faction
import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses.Ruleset
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ForeverHousesTest {
    @Test
    fun `synthetic ids round trip to the house for house and commodity ids`() {
        val house = ForeverHouses.byAhId(111)!!

        assertEquals(2_000_111, ForeverHouses.connectedId(regionDbId = 2, ahId = 111))
        assertEquals(-2_000_111, ForeverHouses.commodityId(regionDbId = 2, ahId = 111))
        assertEquals(house, ForeverHouses.byConnectedId(2_000_111))
        assertEquals(house, ForeverHouses.byConnectedId(-2_000_111))
        assertEquals(Ruleset.NORMAL, house.ruleset)
        assertEquals(Faction.ALLIANCE, house.faction)
        assertEquals("forever-normal-alliance", house.slug)
        assertEquals("Normal – Alliance", house.name)
    }

    @Test
    fun `retail ids and unknown houses have no forever house`() {
        assertNull(ForeverHouses.byConnectedId(1305))
        assertNull(ForeverHouses.byConnectedId(-2))
        assertNull(ForeverHouses.byConnectedId(2_000_122))
        assertEquals("rp-pvp", ForeverHouses.byAhId(125)?.ruleset?.slug)
        assertEquals(Faction.BLACKWATER, ForeverHouses.byAhId(125)?.faction)
    }

    @Test
    fun `ruleset houses share region and ruleset and keep a fixed faction order`() {
        val houses = ForeverHouses.rulesetHouses(2_000_114)

        assertEquals(listOf(2_000_111, 2_000_114, 2_000_117), houses.map { it.second })
        assertEquals(listOf(Faction.ALLIANCE, Faction.HORDE, Faction.BLACKWATER), houses.map { it.first.faction })
        assertEquals(listOf(1_000_123, 1_000_124, 1_000_125), ForeverHouses.rulesetHouses(1_000_125).map { it.second })
        assertEquals(emptyList<Any>(), ForeverHouses.rulesetHouses(1305))
    }

}
