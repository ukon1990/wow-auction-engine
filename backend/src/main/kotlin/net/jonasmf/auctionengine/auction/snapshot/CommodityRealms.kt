package net.jonasmf.auctionengine.auction.snapshot

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region

private const val CLASSIC_OFFSET = 1000

/**
 * Single source of truth for the synthetic "commodity" connected realm ids used to model
 * the regional aggregate auction house. Each region owns one commodity connected realm whose
 * id is the negative of the region row id (1..4) so it cannot collide with any real Blizzard
 * connected realm id. MoP Classic has its own regional commodity house at `-(1000 + region row id)`.
 */
object CommodityRealms {
    fun idFor(
        region: Region,
        gameVersion: GameVersion = GameVersion.RETAIL,
    ): Int {
        val retailId =
            when (region) {
                Region.NorthAmerica -> -1
                Region.Europe -> -2
                Region.Korea -> -3
                Region.Taiwan -> -4
            }
        return if (gameVersion == GameVersion.CLASSIC) retailId - CLASSIC_OFFSET else retailId
    }
}
