package net.jonasmf.auctionengine.gamedata.map

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

private const val TEXTURE_PX = 64
private const val COLUMNS = 20
private const val ROWS = 12

/** A grid of 20 × 12 textures (64 px, one unit each, file id `row * 100 + column`) of which the left half exists. */
private val plan =
    PicturePlan(
        (0 until ROWS).flatMap { row -> (0 until COLUMNS).map { column -> PlacedTile(row * 100 + column, column.toDouble(), row.toDouble(), 1.0, 1.0) } },
        COLUMNS.toDouble(),
        ROWS.toDouble(),
    )
private val red = dxt1Blp(RED, RED, size = TEXTURE_PX)

class MapTilePyramidTest {
    private val fetched = mutableListOf<Collection<Int>>()
    private val tiles = mutableListOf<MapTile>()

    private fun fetch(ids: Collection<Int>): Map<Int, ByteArray> {
        fetched += ids
        return ids.filter(::exists).associateWith { red }
    }

    private fun exists(fileId: Int) = fileId % 100 < COLUMNS / 2

    @Test
    fun `each level halves the one above down to a single tile`() {
        assertThat(pyramidLevels(3000, 2000).map { listOf(it.zoom, it.width, it.height, it.columns, it.rows) })
            .containsExactly(
                listOf(4, 3000, 2000, 12, 8),
                listOf(3, 1500, 1000, 6, 4),
                listOf(2, 750, 500, 3, 2),
                listOf(1, 375, 250, 2, 1),
                listOf(0, 188, 125, 1, 1),
            )
        assertThat(pyramidLevels(256, 100).map { it.zoom }).containsExactly(0)
        assertThat(pyramidLevels(4096, 4096).first().zoom).isEqualTo(4)
    }

    @Test
    fun `an uncapped picture is drawn at the textures' size, and tiles without textures are left out`() {
        val picture = renderPyramid(plan, null, ::fetch) { tiles += it }

        // 1280 × 768 px; the textures cover x 0..640: columns 0-2 of 5 at zoom 3, 0-1 of 3 at zoom 2, 0 below.
        assertThat(listOf(picture.width, picture.height, picture.maxZoom)).containsExactly(1280, 768, 3)
        assertThat(tiles.map { Triple(it.zoom, it.x, it.y) })
            .containsExactlyInAnyOrderElementsOf(
                (0..2).flatMap { column -> (0..2).map { row -> Triple(3, column, row) } } +
                    (0..1).flatMap { column -> (0..1).map { row -> Triple(2, column, row) } } + listOf(Triple(1, 0, 0), Triple(0, 0, 0)),
            )
        assertThat(picture.tiles).isEqualTo(tiles.size)
        assertThat(picture.preview.width to picture.preview.height).isEqualTo(1280 to 768)
    }

    @Test
    fun `partly covered tiles are transparent PNGs, also on lower levels and padded edges, full ones JPEG`() {
        renderPyramid(plan, null, ::fetch) { tiles += it }

        val tile = { zoom: Int, column: Int, row: Int -> tiles.single { it.zoom == zoom && it.x == column && it.y == row } }
        val coast = tile(3, 2, 0)
        assertThat(coast.png).isTrue()
        val image = ImageIO.read(ByteArrayInputStream(coast.bytes))
        assertThat(image.width to image.height).isEqualTo(TILE_SIZE to TILE_SIZE)
        assertThat(image.getRGB(100, 100) ushr 24 to (image.getRGB(100, 100) shr 16 and 0xFF)).isEqualTo(0xFF to 0xFF)
        assertThat(image.getRGB(200, 100) ushr 24).isZero()
        // Opaque: a full tile and the parent of full tiles; transparent: the coast's parent and a padded bottom edge.
        assertThat(listOf(tile(3, 0, 0), tile(2, 0, 0), tile(2, 1, 0), tile(2, 0, 1), tile(1, 0, 0)).map { it.png })
            .containsExactly(false, false, true, true, true)
        assertThat(ImageIO.read(ByteArrayInputStream(tile(2, 0, 0).bytes)).colorModel.hasAlpha()).isFalse()
    }

    @Test
    fun `the planned total counts only tiles that textures reach, so it equals the tiles stored`() {
        val existing = plan.copy(tiles = plan.tiles.filter { exists(it.fileId) })
        var total = 0

        renderPyramid(existing, null, ::fetch, planned = { total = it }) { tiles += it }

        // 9 + 4 + 1 + 1 of the pyramid's 15 + 6 + 2 + 1: the right half is empty.
        assertThat(total).isEqualTo(tiles.size).isEqualTo(15)
    }

    @Test
    fun `lower levels follow their source tiles`() {
        renderPyramid(plan, null, ::fetch) { tiles += it }

        val order = tiles.withIndex().associate { (index, tile) -> Triple(tile.zoom, tile.x, tile.y) to index }
        order.forEach { (tile, index) ->
            val (zoom, x, y) = tile
            val children = (0..1).flatMap { dx -> (0..1).mapNotNull { dy -> order[Triple(zoom + 1, 2 * x + dx, 2 * y + dy)] } }
            assertThat(children).allMatch { it < index }
        }
    }

    @Test
    fun `textures are fetched once each, one band of rows at a time`() {
        renderPyramid(plan, null, ::fetch) {}

        // The first call finds the textures' size; then each 256 px row of tiles needs 4 rows of textures.
        val bands = fetched.drop(1)
        assertThat(bands).hasSize(3).allMatch { it.size == 4 * COLUMNS }
        assertThat(bands.flatten()).doesNotHaveDuplicates().hasSize(COLUMNS * ROWS)
    }

    @Test
    fun `an interrupted build resumes, keeping stored tiles and their textures not fetched again`() {
        renderPyramid(plan, null, ::fetch) { tiles += it }
        val all = tiles.associateBy { TileKey(it.zoom, it.x, it.y) }
        // Interrupted after the first row of the most detailed level.
        val kept = all.keys.filter { it.zoom == 3 && it.row == 0 }.toSet()
        fetched.clear()
        val resumed = mutableListOf<MapTile>()

        val picture = renderPyramid(plan, null, ::fetch, StoredTiles(kept) { all.getValue(it).bytes }) { resumed += it }

        assertThat(resumed.map { TileKey(it.zoom, it.x, it.y) }).containsExactlyInAnyOrderElementsOf(all.keys - kept)
        // Only textures that exist are kept from refetching; empty tiles are never stored, so absent ones are asked for again.
        assertThat(fetched.drop(1).flatten().filter(::exists)).noneMatch { it / 100 < 4 }
        assertThat(picture.preview.getRGB(100, 100) shr 16 and 0xFF).isGreaterThan(200)
        fetched.clear()

        val done = renderPyramid(plan, null, ::fetch, StoredTiles(all.keys) { all.getValue(it).bytes }) {}

        assertThat(done.tiles).isZero()
        assertThat(fetched.drop(1).flatten().filter(::exists)).isEmpty()
    }

    @Test
    fun `a capped picture is scaled down to the longest side`() {
        val picture = renderPyramid(plan, 640.0, ::fetch) { tiles += it }

        assertThat(listOf(picture.width, picture.height, picture.maxZoom)).containsExactly(640, 384, 2)
        assertThat(tiles.filter { it.zoom == 2 }.map { it.x to it.y }).containsExactlyInAnyOrder(0 to 0, 0 to 1, 1 to 0, 1 to 1)
    }

    @Test
    fun `a picture without any texture fails`() {
        assertThatThrownBy { renderPyramid(plan, null, { emptyMap() }) {} }.isInstanceOf(IllegalArgumentException::class.java)
    }
}
