package net.jonasmf.auctionengine.integration.blizzard

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import org.springframework.stereotype.Component

/** WoW Forever rulesets and their auction houses (`dynamic-forever` namespace). */
@Component
class BlizzardRulesetApiClient(
    private val blizzardApiSupport: BlizzardApiSupport,
) {
    private data class IdRef(
        val id: Int,
    )

    /** `ruleset/index` answers with `rulesets`, `ruleset/{id}/auctions/index` with `auctions`. */
    private data class IdIndex(
        val rulesets: List<IdRef>? = null,
        val auctions: List<IdRef>? = null,
    )

    fun getRulesetIds(region: Region): List<Int> = get(region, "ruleset/index").rulesets.orEmpty().map { it.id }

    fun getAuctionHouseIds(
        region: Region,
        rulesetId: Int,
    ): List<Int> = get(region, "ruleset/$rulesetId/auctions/index").auctions.orEmpty().map { it.id }

    private fun get(
        region: Region,
        path: String,
    ): IdIndex =
        blizzardApiSupport
            .webClient()
            .get()
            .uri(blizzardApiSupport.buildRegionalUri(region, path, blizzardApiSupport.dynamicNamespace(region, GameVersion.FOREVER)))
            .retrieve()
            .bodyToMono(IdIndex::class.java)
            .block() ?: error("Empty Blizzard response for $path in $region")
}
