package net.jonasmf.auctionengine.auction.snapshot

import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses.Faction.ALLIANCE
import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses.Faction.BLACKWATER
import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses.Faction.HORDE
import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses.Ruleset.HARDCORE
import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses.Ruleset.NORMAL
import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses.Ruleset.PVP
import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses.Ruleset.RP
import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses.Ruleset.RP_PVP
import kotlin.math.abs

/**
 * WoW Forever auction houses. Blizzard lists houses per ruleset without realms, so each house gets a synthetic
 * connected realm id `regionDbId * 1_000_000 + ahId`; its commodity house uses the negative of that id.
 */
object ForeverHouses {
    enum class Ruleset(
        val id: Int,
        val slug: String,
        val displayName: String,
    ) {
        PVP(1, "pvp", "PvP"),
        NORMAL(2, "normal", "Normal"),
        RP(3, "rp", "RP"),
        HARDCORE(4, "hardcore", "Hardcore"),
        RP_PVP(15, "rp-pvp", "RP-PvP"),
    }

    enum class Faction(
        val slug: String,
        val displayName: String,
    ) {
        ALLIANCE("alliance", "Alliance"),
        HORDE("horde", "Horde"),
        BLACKWATER("blackwater", "Blackwater"),
    }

    data class House(
        val ahId: Int,
        val ruleset: Ruleset,
        val faction: Faction,
    ) {
        val slug: String get() = "forever-${ruleset.slug}-${faction.slug}"
        val name: String get() = "${ruleset.displayName} – ${faction.displayName}"
    }

    /** Synthetic house ids are at least this; retail connected realm ids stay below it. */
    const val REGION_FACTOR = 1_000_000

    private val housesByAhId: Map<Int, House> =
        listOf(
            House(110, PVP, ALLIANCE), House(111, NORMAL, ALLIANCE), House(112, HARDCORE, ALLIANCE),
            House(113, PVP, HORDE), House(114, NORMAL, HORDE), House(115, HARDCORE, HORDE),
            House(116, PVP, BLACKWATER), House(117, NORMAL, BLACKWATER), House(118, HARDCORE, BLACKWATER),
            House(119, RP, ALLIANCE), House(120, RP, HORDE), House(121, RP, BLACKWATER),
            House(123, RP_PVP, ALLIANCE), House(124, RP_PVP, HORDE), House(125, RP_PVP, BLACKWATER),
        ).associateBy { it.ahId }

    fun byAhId(ahId: Int): House? = housesByAhId[ahId]

    fun bySlugs(
        rulesetSlug: String,
        factionSlug: String,
    ): House? = housesByAhId.values.firstOrNull { it.ruleset.slug == rulesetSlug && it.faction.slug == factionSlug }

    fun connectedId(
        regionDbId: Int,
        ahId: Int,
    ): Int = regionDbId * REGION_FACTOR + ahId

    fun commodityId(
        regionDbId: Int,
        ahId: Int,
    ): Int = -connectedId(regionDbId, ahId)

    /** House behind a synthetic house or commodity id; null for retail ids. */
    fun byConnectedId(id: Int): House? = housesByAhId[abs(id) % REGION_FACTOR]?.takeIf { abs(id) >= REGION_FACTOR }

    /** Every house of [connectedId]'s ruleset and region (itself included) with its synthetic id; empty for retail. */
    fun rulesetHouses(connectedId: Int): List<Pair<House, Int>> {
        val house = byConnectedId(connectedId) ?: return emptyList()
        val regionDbId = abs(connectedId) / REGION_FACTOR
        return housesByAhId.values
            .filter { it.ruleset == house.ruleset }
            .sortedBy { it.faction }
            .map { it to connectedId(regionDbId, it.ahId) }
    }
}
