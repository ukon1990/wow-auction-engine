package net.jonasmf.auctionengine.gamedata.route

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test

private val PACE = RoutePace(speedYardsPerSecond = 10.0, respawnSeconds = 300)

class RoutePlannerTest {
    private val imp = RouteTarget("imp", perKill = 100.0, killSeconds = 10, seenAtOnce = 2)
    private val vein = RouteTarget("vein", perKill = 50.0, killSeconds = 5)

    private fun stop(
        east: Double,
        south: Double,
        perKill: Double = 100.0,
    ) = RouteStop(east, south, mapOf(RouteTarget("$east,$south", perKill, killSeconds = 0) to 1))

    @Test
    fun `spots close together are one stop, kills capped by how many show at once`() {
        val spots = listOf(RouteSpot(imp, 0.0, 0.0), RouteSpot(imp, 10.0, 0.0), RouteSpot(imp, 0.0, 10.0), RouteSpot(vein, 5.0, 5.0), RouteSpot(vein, 500.0, 0.0))

        val stops = clusterStops(spots, radius = 30.0)

        assertThat(stops).hasSize(2)
        assertThat(stops[0].kills).isEqualTo(mapOf(imp to 2, vein to 1))
        assertThat(stops[0].x).isEqualTo(3.75)
        assertThat(stops[1].kills).isEqualTo(mapOf(vein to 1))
        assertThat(stops[0].perLap).isEqualTo(250.0)
        assertThat(stops[0].killSeconds).isEqualTo(25)
    }

    @Test
    fun `the loop is reordered into the shortest way round`() {
        // Corners of a 100-yard square in crossing order, with a stop between two of them.
        val crossing = listOf(stop(0.0, 0.0), stop(100.0, 100.0), stop(100.0, 0.0), stop(0.0, 100.0), stop(50.0, 0.0))

        val loop = orderLoop(crossing)

        assertThat(loopLength(crossing)).isGreaterThan(400.0)
        assertThat(loopLength(loop)).isCloseTo(400.0, within(1e-9))
        assertThat(loop).containsExactlyInAnyOrderElementsOf(crossing)
    }

    @Test
    fun `a lap shorter than the respawn is capped by it`() {
        val short = PACE.lap(listOf(stop(0.0, 0.0), stop(100.0, 0.0)))
        val long = PACE.lap(listOf(stop(0.0, 0.0), stop(3000.0, 0.0)))

        assertThat(short.lapSeconds).isEqualTo(20.0)
        assertThat(short.perHour).isEqualTo(200.0 * 3600 / 300)
        assertThat(long.lapSeconds).isEqualTo(600.0)
        assertThat(long.perHour).isEqualTo(200.0 * 3600 / 600)
    }

    @Test
    fun `the best loop drops a far stop that costs more time than it gives`() {
        val near = listOf(stop(0.0, 0.0), stop(100.0, 0.0), stop(0.0, 100.0))

        assertThat(PACE.bestLoop(near + stop(5000.0, 0.0, perKill = 10.0)).stops).containsExactlyInAnyOrderElementsOf(near)
        assertThat(PACE.bestLoop(near + stop(200.0, 0.0, perKill = 10.0)).stops).hasSize(4)
    }
}
