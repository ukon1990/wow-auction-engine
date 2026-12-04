package net.jonasmf.auctionengine.gamedata.route

import kotlin.math.hypot

/** Most stops a loop keeps (the most valuable ones); 2-opt is quadratic per round. */
internal const val MAX_STOPS = 60
private const val MAX_TWO_OPT_ROUNDS = 50
private const val SECONDS_PER_HOUR = 3600.0

/** A mob or node a route kills or loots: what one kill gives (copper or items), how long it takes, how many show at once. */
data class RouteTarget<K>(
    val key: K,
    val perKill: Double,
    val killSeconds: Int,
    val seenAtOnce: Int? = null,
)

/** One contributed spot of [target], in yards on the map. */
data class RouteSpot<K>(
    val target: RouteTarget<K>,
    val x: Double,
    val y: Double,
)

/** Spots close together, killed in one go: kills per lap per target. */
data class RouteStop<K>(
    val x: Double,
    val y: Double,
    val kills: Map<RouteTarget<K>, Int>,
) {
    val perLap get() = kills.entries.sumOf { it.key.perKill * it.value }
    val killSeconds get() = kills.entries.sumOf { it.key.killSeconds * it.value }
}

/** A loop through [stops] in walking order, back to the first after the last. */
data class RouteLoop<K>(
    val stops: List<RouteStop<K>>,
    val lapSeconds: Double,
    val perLap: Double,
    val perHour: Double,
)

/** Travel speed and the respawn time a lap waits for when it is shorter. */
data class RoutePace(
    val speedYardsPerSecond: Double,
    val respawnSeconds: Int,
)

private fun distance(
    from: RouteStop<*>,
    to: RouteStop<*>,
) = hypot(from.x - to.x, from.y - to.y)

/**
 * Groups spots into stops, greedily: each spot joins the first stop whose middle is within [radius] yards, else starts
 * one. A target's kills at a stop are its spots there, at most its [RouteTarget.seenAtOnce].
 */
fun <K> clusterStops(
    spots: List<RouteSpot<K>>,
    radius: Double,
): List<RouteStop<K>> {
    val groups = mutableListOf<MutableList<RouteSpot<K>>>()
    spots.sortedWith(compareBy({ it.x }, { it.y })).forEach { spot ->
        groups.firstOrNull { group -> hypot(group.sumOf { it.x } / group.size - spot.x, group.sumOf { it.y } / group.size - spot.y) <= radius }
            ?.add(spot) ?: groups.add(mutableListOf(spot))
    }
    return groups.map { group ->
        val kills = group.groupingBy { it.target }.eachCount().mapValues { (target, spotCount) -> target.seenAtOnce?.coerceAtMost(spotCount) ?: spotCount }
        RouteStop(group.sumOf { it.x } / group.size, group.sumOf { it.y } / group.size, kills)
    }
}

/** The length of the closed loop through [stops] in order. */
fun loopLength(stops: List<RouteStop<*>>): Double =
    if (stops.size < 2) 0.0 else stops.zipWithNext(::distance).sum() + distance(stops.last(), stops.first())

/** [stops] as a short loop: nearest neighbour from the first stop, then 2-opt (reverse a stretch while that shortens it). */
fun <K> orderLoop(stops: List<RouteStop<K>>): List<RouteStop<K>> {
    if (stops.size < 4) return stops
    val left = stops.toMutableList()
    val order = mutableListOf(left.removeAt(0))
    while (left.isNotEmpty()) order.add(left.removeAt(left.indices.minBy { distance(order.last(), left[it]) }))
    repeat(MAX_TWO_OPT_ROUNDS) { if (!twoOpt(order)) return order }
    return order
}

/** One 2-opt pass over [order] in place: reverses each stretch whose ends swapped shorten the loop; whether any did. */
private fun twoOpt(order: MutableList<out RouteStop<*>>): Boolean {
    var improved = false
    for (i in 0 until order.size - 2) {
        // With i = 0, the last edge (back to the first stop) shares the stop.
        val lastJ = if (i == 0) order.size - 2 else order.size - 1
        for (j in i + 2..lastJ) {
            val (a, b, c, d) = listOf(order[i], order[i + 1], order[j], order[(j + 1) % order.size])
            if (distance(a, c) + distance(b, d) < distance(a, b) + distance(c, d) - 1e-9) {
                order.subList(i + 1, j + 1).reverse()
                improved = true
            }
        }
    }
    return improved
}

/** Lap time (travel plus kills), per lap and per hour: per lap × 3600 ÷ max(lap, respawn). */
fun <K> RoutePace.lap(stops: List<RouteStop<K>>): RouteLoop<K> {
    val seconds = loopLength(stops) / speedYardsPerSecond + stops.sumOf { it.killSeconds }
    val perLap = stops.sumOf { it.perLap }
    return RouteLoop(stops, seconds, perLap, perLap * SECONDS_PER_HOUR / maxOf(seconds, respawnSeconds.toDouble()))
}

/**
 * The best loop through [stops]: the [MAX_STOPS] most valuable, ordered, then dropping one stop at a time while that
 * raises per hour (a far stop that costs more time than it gives).
 */
fun <K> RoutePace.bestLoop(stops: List<RouteStop<K>>): RouteLoop<K> {
    var best = lap(orderLoop(stops.sortedByDescending { it.perLap }.take(MAX_STOPS)))
    while (best.stops.size > 1) {
        val next = best.stops.indices.map { dropped -> lap(best.stops.filterIndexed { index, _ -> index != dropped }) }.maxBy { it.perHour }
        if (next.perHour <= best.perHour) break
        best = next
    }
    return best
}
