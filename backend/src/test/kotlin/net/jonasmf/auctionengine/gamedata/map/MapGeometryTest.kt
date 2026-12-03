package net.jonasmf.auctionengine.gamedata.map

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test

/** Isle of Dorn (uiMap 2248) and its place on Khaz Algar (2274), from the retail UiMapAssignment table. */
private val isleOfDorn = assignment(2248, uiMin = 0.0 to 0.0, uiMax = 1.0 to 1.0)
private val khazAlgarIsle = assignment(2274, uiMin = 0.5 to 0.01, uiMax = 0.948 to 0.456)

private fun assignment(
    uiMapId: Int,
    uiMin: Pair<Double, Double>,
    uiMax: Pair<Double, Double>,
) = MapAssignment(uiMapId, 2552, 0, 0, uiMin, uiMax, minX = -556.25, minY = -6883.33, maxX = 5141.67, maxY = 1662.5)

class MapGeometryTest {
    private val precision = within(1e-3)

    @Test
    fun `a rectangle on a part of a map is placed within that part`() {
        assertThat(Rect(0.25, 0.25, 0.5, 0.5).within(Rect(0.5, 0.25, 1.0, 0.75))).isEqualTo(Rect(0.625, 0.375, 0.75, 0.5))
    }

    @Test
    fun `the top left of a map is its north west corner`() {
        val corner = isleOfDorn.uiToWorld(0.0, 0.0)

        assertThat(corner.x).isCloseTo(5141.67, precision)
        assertThat(corner.y).isCloseTo(1662.5, precision)
        assertThat(isleOfDorn.worldToUi(isleOfDorn.uiToWorld(0.3, 0.7)).toList().toDoubleArray()).containsExactly(doubleArrayOf(0.3, 0.7), precision)
    }

    @Test
    fun `a map's tile rectangle runs from its west and north edges in minimap tiles`() {
        val rect = isleOfDorn.tileRect()

        assertThat(rect.x0).isCloseTo(32 - 1662.5 / TILE_YARDS, precision)
        assertThat(rect.x1).isCloseTo(32 + 6883.33 / TILE_YARDS, precision)
        assertThat(rect.y0).isCloseTo(32 - 5141.67 / TILE_YARDS, precision)
        assertThat(rect.y1).isCloseTo(32 + 556.25 / TILE_YARDS, precision)
    }

    @Test
    fun `a partial assignment stretches the tile rectangle to the whole map`() {
        val rect = khazAlgarIsle.tileRect()
        val isle = isleOfDorn.tileRect()

        assertThat(rect.width).isCloseTo(isle.width / (0.948 - 0.5), precision)
        assertThat(rect.x0).isCloseTo(isle.x0 - 0.5 * rect.width, precision)
    }

    @Test
    fun `a child map sits on its parent where both place the same world`() {
        val rect = inParent(isleOfDorn, khazAlgarIsle)!!

        assertThat(doubleArrayOf(rect.x0, rect.y0, rect.x1, rect.y1)).containsExactly(doubleArrayOf(0.5, 0.01, 0.948, 0.456), precision)
        assertThat(inParent(isleOfDorn, khazAlgarIsle.copy(mapId = 1))).isNull()
    }

    @Test
    fun `a child's whole map sits on its parent even where its assignment covers only part of it`() {
        val rect = inParent(khazAlgarIsle, isleOfDorn)!!
        val (child, parent) = khazAlgarIsle.tileRect() to isleOfDorn.tileRect()

        assertThat(doubleArrayOf(rect.x0, rect.width, rect.y0, rect.height))
            .containsExactly(doubleArrayOf(-0.5 / 0.448, 1 / 0.448, -0.01 / 0.446, 1 / 0.446), precision)
        assertThat(rect.width / rect.height).isCloseTo(child.width / child.height * parent.height / parent.width, precision)
    }

    @Test
    fun `a rectangle is fitted to its picture's shape around its middle`() {
        // A square on a 3:2 picture is 1.5 times as wide as tall; fitted to 3:2 it keeps its width.
        val tall = Rect(0.2, 0.2, 0.6, 0.8).fitted(1.5, 1.5)
        val wide = Rect(0.0, 0.4, 1.0, 0.6).fitted(1.0, 2.0)

        assertThat(doubleArrayOf(tall.x0, tall.y0, tall.x1, tall.y1)).containsExactly(doubleArrayOf(0.2, 0.3, 0.6, 0.7), precision)
        assertThat(doubleArrayOf(wide.x0, wide.y0, wide.x1, wide.y1)).containsExactly(doubleArrayOf(0.3, 0.4, 0.7, 0.6), precision)
    }

    @Test
    fun `a minimap plan places the tiles under the map relative to its corner`() {
        val zone = MapAssignment(1, 0, 0, 0, 0.0 to 0.0, 1.0 to 1.0, minX = 0.0, minY = -TILE_YARDS / 2, maxX = TILE_YARDS, maxY = TILE_YARDS / 2)
        val tiles = mapOf(31 * 64 + 31 to 7, 31 * 64 + 32 to 8)

        val plan = minimapPlan(zone, tiles)!!

        assertThat(plan.width).isCloseTo(1.0, precision)
        assertThat(plan.tiles.map { it.fileId to it.left }).containsExactly(7 to -0.5, 8 to 0.5)
        assertThat(plan.tiles.map { it.top }).containsOnly(0.0)
        assertThat(minimapPlan(zone, emptyMap())).isNull()
    }
}
