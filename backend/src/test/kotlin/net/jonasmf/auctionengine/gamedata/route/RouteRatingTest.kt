package net.jonasmf.auctionengine.gamedata.route

import net.jonasmf.auctionengine.generated.model.WorldRoutesRoutesInner.Rating
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test

class RouteRatingTest {
    private fun route(
        loots: Int,
        perLoot: Long,
    ) = RouteFigures(loots, perLoot, wantedPerLoot = 0.0, share = 0.0)

    @Test
    fun `route figures add up the loots and weight the rest by each target's loots`() {
        val figures = routeFigures(listOf(TargetWorth(30, 100, wantedPerLoot = 0.5, share = 0.4), TargetWorth(10, 300, wantedPerLoot = 0.1, share = 0.2)))

        assertThat(figures.loots).isEqualTo(40)
        assertThat(figures.perLoot).isEqualTo(150)
        assertThat(figures.wantedPerLoot).isCloseTo(0.4, within(1e-9))
        assertThat(figures.share).isCloseTo(0.35, within(1e-9))
        assertThat(routeFigures(emptyList())).isEqualTo(RouteFigures(0, 0, 0.0, 0.0))
    }

    @Test
    fun `routes rate against the best per loot with enough loots and sort by rating, then per loot`() {
        val best = route(FEW_LOOTS, 400)
        val good = route(100, 300)
        val ok = route(100, 299)
        val few = route(FEW_LOOTS - 1, 10_000)

        val ranked = rankRoutes(listOf(few, ok, good, best), { 0 }) { it }

        assertThat(ranked).containsExactly(best to Rating.GOOD, good to Rating.GOOD, ok to Rating.OK, few to Rating.FEW_LOOTS)
    }

    @Test
    fun `only few-loot routes are all few loots, and at most ten routes are kept`() {
        assertThat(rankRoutes(listOf(route(1, 5), route(2, 9)), { 0 }) { it }.map { it.second }).containsOnly(Rating.FEW_LOOTS)
        assertThat(rankRoutes((1..12).map { route(FEW_LOOTS, it.toLong()) }, { 0 }) { it }.map { it.first.perLoot }).containsExactlyElementsOf((12L downTo 3L).toList())
    }

    @Test
    fun `routes worth the same keep the map order`() {
        val ranked = rankRoutes(listOf(12 to route(30, 100), 3 to route(30, 100), 7 to route(30, 100)), { it.first }) { it.second }

        assertThat(ranked.map { it.first.first }).containsExactly(3, 7, 12)
    }
}
