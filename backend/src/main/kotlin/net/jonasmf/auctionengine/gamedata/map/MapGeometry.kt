package net.jonasmf.auctionengine.gamedata.map

import kotlin.math.ceil
import kotlin.math.floor

/** A continent is a grid of 64 × 64 minimap tiles of 533⅓ yards, world position 0 at its middle. */
internal const val TILES_PER_SIDE = 64
internal const val TILE_YARDS = 1600.0 / 3
private const val HALF_GRID = TILES_PER_SIDE / 2

/** A rectangle from (x0, y0) top left to (x1, y1) bottom right. */
data class Rect(
    val x0: Double,
    val y0: Double,
    val x1: Double,
    val y1: Double,
) {
    val width get() = x1 - x0
    val height get() = y1 - y0

    /** The spot [left], [top] (0..1 of this rectangle) in the rectangle's own coordinates. */
    fun at(
        left: Double,
        top: Double,
    ) = x0 + left * width to y0 + top * height

    /** This rectangle (0..1 of [outer]) in [outer]'s coordinates. */
    fun within(outer: Rect): Rect {
        val (left, top) = outer.at(x0, y0)
        val (right, bottom) = outer.at(x1, y1)
        return Rect(left, top, right, bottom)
    }

    /**
     * This rectangle (0..1 of a picture shaped [outer] width / height) shrunk around its middle to the [shape] of the
     * picture drawn in it: map links and some assignments do not keep the child's shape.
     */
    fun fitted(
        outer: Double,
        shape: Double,
    ): Rect {
        val (x, y) = at(0.5, 0.5)
        val halfWidth = minOf(width, height * shape / outer) / 2
        val halfHeight = halfWidth * outer / shape
        return Rect(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight)
    }
}

/** World position in yards: x grows to the north, y to the west. */
data class WorldPoint(
    val x: Double,
    val y: Double,
)

/**
 * One UiMapAssignment row: the part [uiMin]..[uiMax] (0..1, x right, y down) of a uiMap shows the world rectangle
 * [minX]..[maxX] × [minY]..[maxY] (yards) of map [mapId]. [wmoGroupId] is 0 for open-world terrain.
 */
data class MapAssignment(
    val uiMapId: Int,
    val mapId: Int,
    val orderIndex: Int,
    val wmoGroupId: Int,
    val uiMin: Pair<Double, Double>,
    val uiMax: Pair<Double, Double>,
    val minX: Double,
    val minY: Double,
    val maxX: Double,
    val maxY: Double,
) {
    val isUsable get() = uiMax.first > uiMin.first && uiMax.second > uiMin.second && maxX > minX && maxY > minY

    /** The world position at [left], [top] (0..1) of the uiMap: left is west (largest y), top is north (largest x). */
    fun uiToWorld(
        left: Double,
        top: Double,
    ) = WorldPoint(
        x = maxX - (top - uiMin.second) / (uiMax.second - uiMin.second) * (maxX - minX),
        y = maxY - (left - uiMin.first) / (uiMax.first - uiMin.first) * (maxY - minY),
    )

    fun worldToUi(point: WorldPoint) =
        uiMin.first + (maxY - point.y) / (maxY - minY) * (uiMax.first - uiMin.first) to
            uiMin.second + (maxX - point.x) / (maxX - minX) * (uiMax.second - uiMin.second)

    fun contains(point: WorldPoint) = point.x in minX..maxX && point.y in minY..maxY

    /** The whole uiMap (0..1) in minimap tile units of its continent's grid. */
    fun tileRect(): Rect {
        val topLeft = uiToWorld(0.0, 0.0)
        val bottomRight = uiToWorld(1.0, 1.0)
        return Rect(topLeft.tileX(), topLeft.tileY(), bottomRight.tileX(), bottomRight.tileY())
    }
}

private fun WorldPoint.tileX() = HALF_GRID - y / TILE_YARDS

private fun WorldPoint.tileY() = HALF_GRID - x / TILE_YARDS

/** Where [child]'s whole uiMap sits on the uiMap of [parent] (0..1); both must be on the same map. */
fun inParent(
    child: MapAssignment,
    parent: MapAssignment,
): Rect? {
    if (child.mapId != parent.mapId) return null
    val (x0, y0) = parent.worldToUi(child.uiToWorld(0.0, 0.0))
    val (x1, y1) = parent.worldToUi(child.uiToWorld(1.0, 1.0))
    return Rect(x0, y0, x1, y1)
}

/** A texture placed on a picture of [width] × [height] units; tiles may stick out and are clipped. */
data class PlacedTile(
    val fileId: Int,
    val left: Double,
    val top: Double,
    val width: Double,
    val height: Double,
)

data class PicturePlan(
    val tiles: List<PlacedTile>,
    val width: Double,
    val height: Double,
)

/** The continent minimap tiles ([tiles]: `y * 64 + x` → file id) under [assignment]'s uiMap, in tile units; null when none exist there. */
fun minimapPlan(
    assignment: MapAssignment,
    tiles: Map<Int, Int>,
): PicturePlan? {
    val rect = assignment.tileRect()
    val placed =
        gridRange(rect.y0, rect.y1).flatMap { row ->
            gridRange(rect.x0, rect.x1).mapNotNull { column ->
                tiles[row * TILES_PER_SIDE + column]?.let { PlacedTile(it, column - rect.x0, row - rect.y0, 1.0, 1.0) }
            }
        }
    return placed.takeIf { it.isNotEmpty() }?.let { PicturePlan(it, rect.width, rect.height) }
}

private fun gridRange(
    from: Double,
    to: Double,
) = maxOf(0, floor(from).toInt())..minOf(TILES_PER_SIDE - 1, ceil(to).toInt() - 1)
