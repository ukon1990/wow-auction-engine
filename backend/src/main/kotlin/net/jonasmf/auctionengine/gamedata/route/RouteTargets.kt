package net.jonasmf.auctionengine.gamedata.route

import net.jonasmf.auctionengine.gamedata.ZoneLootRow
import net.jonasmf.auctionengine.gamedata.lootWorth
import net.jonasmf.auctionengine.gamedata.round
import net.jonasmf.auctionengine.gamedata.value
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
    val drops = targetDrops(parts)
    return TargetWorth(
        loots = parts.maxOf { it.opened },
        perLoot = parts.sumOf { it.perLoot() },
        wantedPerLoot = itemId?.let { drops[it]?.amountPerLoot } ?: 0.0,
        share = itemId?.let { drops[it]?.chance } ?: 0.0,
        kinds = parts.map { it.sourceKind }.toSet(),
        drops = drops,
    )
}

/**
 * `RouteLogic.TargetDrops` and `WantedPerLoot` per item over the counting [parts]: amount per loot added up, the largest
 * share of loots that held it, `SourceWorth`'s value added up, and `wayOfGetting` from the part with the largest share
 * (a gathered or opened part gives the target's gathering profession, else chest).
 */
private fun targetDrops(parts: List<SourceTally>): Map<Int, TargetDrop> {
    val gathering = parts.filter { it.sourceKind in GATHERED_KINDS }.firstNotNullOfOrNull { gatheringProfession(it.items) }
    return parts
        .flatMap { part -> part.items.map { part to it } }
        .groupBy { (_, row) -> row.itemId }
        .mapValues { (_, rows) ->
            val perLoot = { (part, row): Pair<SourceTally, ZoneLootRow> -> row.item.amount.toDouble() / part.opened }
            val share = { (part, row): Pair<SourceTally, ZoneLootRow> -> row.held.toDouble() / part.opened }
            val way = rows.maxBy(share).first.sourceKind
            TargetDrop(
                amountPerLoot = rows.sumOf(perLoot),
                chance = rows.maxOf(share),
                valuePerLoot = rows.sumOf { round(perLoot(it) * (it.second.item.price.value()?.copper ?: 0.0)) },
                way = if (way in GATHERED_KINDS) gathering?.value ?: "chest" else way,
            )
        }
}
