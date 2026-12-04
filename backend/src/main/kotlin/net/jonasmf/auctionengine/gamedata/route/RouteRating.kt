package net.jonasmf.auctionengine.gamedata.route

import net.jonasmf.auctionengine.gamedata.round
import net.jonasmf.auctionengine.generated.model.WorldRoutesRoutesInner.Rating

// Rating and ranking as the Tradewright addon's `RouteLogic` (docs/game-maps.md "Farming routes").

/** Under this many loots seen, a route's worth can still move a lot: it reads "Few loots". */
internal const val FEW_LOOTS = 20

/** A route worth at least this share of the best route that is not "few loots" is good. */
internal const val GOOD_SHARE = 0.75

/** Routes a response keeps, the best first. */
internal const val MAX_ROUTES = 10

/** Expected-loot items a route keeps, the most valuable first. */
internal const val MAX_DROPS = 30

private val RATING_ORDER = listOf(Rating.GOOD, Rating.OK, Rating.FEW_LOOTS)

/**
 * What one loot of a target gives over its counting sources (`RouteLogic.Targets`): [perLoot] copper (their worth
 * added up), [loots] the most opened of any of them, and of the wanted item (`RouteLogic.WantedPerLoot`) the amount per
 * loot added up and the largest share of loots that held it; [kinds] are the counting loot kinds.
 */
data class TargetWorth(
    val loots: Int,
    val perLoot: Long,
    val wantedPerLoot: Double = 0.0,
    val share: Double = 0.0,
    val kinds: Set<String> = emptySet(),
    val drops: Map<Int, TargetDrop> = emptyMap(),
)

/** What one loot of a target gives of an item: [way] is `kill`, `pickpocket`, a gathering profession or `chest`. */
data class TargetDrop(
    val amountPerLoot: Double,
    val chance: Double,
    val valuePerLoot: Long,
    val way: String,
)

/** A route's figures (`RouteLogic` addUp): its targets' loots added up, the rest weighted by each target's loots. */
data class RouteFigures(
    val loots: Int,
    val perLoot: Long,
    val wantedPerLoot: Double,
    val share: Double,
)

fun routeFigures(targets: Collection<TargetWorth>): RouteFigures {
    val loots = targets.sumOf { it.loots }
    val weighted = { value: (TargetWorth) -> Double -> if (loots > 0) targets.sumOf { value(it) * it.loots } / loots else 0.0 }
    return RouteFigures(loots, round(weighted { it.perLoot.toDouble() }), weighted { it.wantedPerLoot }, weighted { it.share })
}

/**
 * A route's expected loot: each item's [TargetDrop] weighted by its targets' loots like [routeFigures] (way from the
 * target with the best chance), most valuable first, then by item id, at most [MAX_DROPS].
 */
fun routeDrops(targets: Collection<TargetWorth>): List<Pair<Int, TargetDrop>> {
    val loots = targets.sumOf { it.loots }.coerceAtLeast(1)
    return targets
        .flatMap { target -> target.drops.map { (itemId, drop) -> Triple(itemId, drop, target.loots) } }
        .groupBy { it.first }
        .map { (itemId, rows) ->
            val weighted = { value: (TargetDrop) -> Double -> rows.sumOf { value(it.second) * it.third } / loots }
            itemId to TargetDrop(weighted { it.amountPerLoot }, weighted { it.chance }, round(weighted { it.valuePerLoot.toDouble() }), rows.maxBy { it.second.chance }.second.way)
        }.sortedWith(compareByDescending<Pair<Int, TargetDrop>> { it.second.valuePerLoot }.thenBy { it.first })
        .take(MAX_DROPS)
}

/**
 * `RouteLogic.RateRoutes` and the order of `ItemRoutes`: few loots under [FEW_LOOTS], else good at [GOOD_SHARE] of the
 * best per loot among the others, else ok; sorted by rating, then per loot, then [mapId] (the addon leaves ties to
 * Lua's table order), at most [MAX_ROUTES].
 */
fun <R> rankRoutes(
    routes: List<R>,
    mapId: (R) -> Int,
    figures: (R) -> RouteFigures,
): List<Pair<R, Rating>> {
    val best = routes.map(figures).filter { it.loots >= FEW_LOOTS }.maxOfOrNull { it.perLoot } ?: 0
    return routes
        .map { route ->
            val figured = figures(route)
            route to
                when {
                    figured.loots < FEW_LOOTS -> Rating.FEW_LOOTS
                    figured.perLoot >= best * GOOD_SHARE -> Rating.GOOD
                    else -> Rating.OK
                }
        }.sortedWith(compareBy({ RATING_ORDER.indexOf(it.second) }, { -figures(it.first).perLoot }, { mapId(it.first) }))
        .take(MAX_ROUTES)
}
