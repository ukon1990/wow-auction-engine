package net.jonasmf.auctionengine.gamedata.route

import net.jonasmf.auctionengine.gamedata.ZoneLootRow
import net.jonasmf.auctionengine.gamedata.lootWorth
import net.jonasmf.auctionengine.generated.model.WorldProfession

// Which loot of a target counts and what it is worth, as the Tradewright addon's `RouteLogic` (Targets, SourceCounts,
// GatheringProfession, SourceWorth, WantedPerLoot); docs/game-maps.md "Farming routes".

/** Loot kinds whose items tell the gathering profession: gathering from a corpse, and opening a node or chest. */
private val GATHERED_KINDS = setOf("gather", "object")

/** One way of looting a source (the addon's tally): [opened] loots, their [coin] and counted [items]. */
data class SourceTally(
    val sourceKind: String,
    val opened: Int,
    val coin: Long?,
    val items: List<ZoneLootRow>,
)

/**
 * `RouteLogic.GatheringProfession`: the profession whose materials (Trade Goods 6 Leather, 7 Metal & Stone, 9 Herb)
 * most loots held, or null (a chest, or nothing gathered). Ties keep the first item's profession.
 */
fun gatheringProfession(items: List<ZoneLootRow>): WorldProfession? =
    items
        .mapNotNull { row -> row.item.profession?.let { it to row.held } }
        .groupBy({ it.first }, { it.second })
        .mapValues { it.value.sum() }
        .filterValues { it > 0 }
        .maxByOrNull { it.value }
        ?.key

/**
 * `RouteLogic.SourceCounts`: kill loot always counts, pockets with Pickpocket, gathering only with the source's
 * gathering profession, a node with its profession and a chest (no gathering profession) for everyone.
 */
fun sourceCounts(
    sourceKind: String,
    gathering: WorldProfession?,
    professions: Collection<WorldProfession>,
): Boolean =
    when (sourceKind) {
        "kill" -> true
        "pickpocket" -> WorldProfession.PICKPOCKET in professions
        "gather" -> gathering != null && gathering in professions
        "object" -> gathering == null || gathering in professions
        else -> false
    }

/** `RouteLogic.SourceWorth`: coin and every item per loot at the site's item value; no disenchanting term. */
fun SourceTally.perLoot(): Long = lootWorth(opened, coin, items.map { it.item }).total

/**
 * `RouteLogic.Targets` for one mob or node: its tallies with loots that count for [professions], their worth per loot
 * added up and the most loots opened of any; with [itemId], `RouteLogic.WantedPerLoot` over them. Null when none counts.
 */
fun targetWorth(
    tallies: Collection<SourceTally>,
    professions: Collection<WorldProfession>,
    itemId: Int?,
): TargetWorth? {
    val parts =
        tallies.filter { tally ->
            tally.opened > 0 && sourceCounts(tally.sourceKind, if (tally.sourceKind in GATHERED_KINDS) gatheringProfession(tally.items) else null, professions)
        }
    if (parts.isEmpty()) return null
    val wanted =
        itemId?.let { id ->
            parts.mapNotNull { part ->
                part.items.filter { it.itemId == id }.takeIf { it.isNotEmpty() }?.let { rows ->
                    rows.sumOf { it.item.amount }.toDouble() / part.opened to rows.sumOf { it.held }.toDouble() / part.opened
                }
            }
        }.orEmpty()
    return TargetWorth(
        loots = parts.maxOf { it.opened },
        perLoot = parts.sumOf { it.perLoot() },
        wantedPerLoot = wanted.sumOf { it.first },
        share = wanted.maxOfOrNull { it.second } ?: 0.0,
        kinds = parts.map { it.sourceKind }.toSet(),
    )
}
