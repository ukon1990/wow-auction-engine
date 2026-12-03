package net.jonasmf.auctionengine.gamedata.map

import org.slf4j.LoggerFactory
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.TreeMap
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

const val TILE_SIZE = 256
private const val HALF_TILE = TILE_SIZE / 2
private const val TILE_QUALITY = 0.82f
private val log = LoggerFactory.getLogger(TiledPicture::class.java)

/** Longest side of the level kept as [TiledPicture.preview]. */
private const val PREVIEW_SIDE = 2048

/** A rendered pyramid: the most detailed level's size and zoom, the tiles emitted and the first level within 2048 px. */
class TiledPicture(
    val width: Int,
    val height: Int,
    val maxZoom: Int,
    val tiles: Int,
    val preview: BufferedImage,
)

data class TileKey(
    val zoom: Int,
    val column: Int,
    val row: Int,
)

/** Tiles an interrupted build already stored, and how to read one back (JPEG). */
class StoredTiles(
    val keys: Set<TileKey> = emptySet(),
    val read: (TileKey) -> ByteArray? = { null },
)

/**
 * Renders [plan] as a tile pyramid without holding the whole picture, at the textures' own resolution or at most
 * [maxSide] px on the longer side. The most detailed level is drawn row by row from the BLP textures [fetch] loads for
 * that row (file id → bytes; missing ones are left out), keeping only textures the row touches; each lower level is
 * halved from 2 × 2 tiles of the one above as their rows complete, keeping one row of tiles per level. Tiles no texture
 * covers are left out; tiles only partly covered (coasts, edges) are PNG, transparent where nothing is, the rest JPEG. [emit] gets every new tile, lower levels after their sources.
 * Tiles in [stored] are not drawn again (nor their textures fetched); they are read back where a missing tile of the
 * level below, or the preview, needs them. [planned] gets the number of tiles some texture of [plan] reaches, on all
 * levels: those emitted and stored, unless textures are missing.
 */
fun renderPyramid(
    plan: PicturePlan,
    maxSide: Double?,
    fetch: (Collection<Int>) -> Map<Int, ByteArray>,
    stored: StoredTiles = StoredTiles(),
    planned: (Int) -> Unit = {},
    emit: (MapTile) -> Unit,
): TiledPicture {
    val first =
        requireNotNull(plan.tiles.firstNotNullOfOrNull { tile -> fetch(listOf(tile.fileId))[tile.fileId]?.let { tile to decodeBlp(it) } }) {
            "None of the picture's textures exist"
        }
    val nativeScale = first.second.width / first.first.width
    val scale = maxSide?.let { min(nativeScale, it / max(plan.width, plan.height)) } ?: nativeScale
    val levels = pyramidLevels(ceil(plan.width * scale).toInt(), ceil(plan.height * scale).toInt())
    val top = levels.first()
    val placed = plan.tiles.map { it.inPixels(scale) }
    val reached =
        placed.flatMapTo(HashSet()) { tile ->
            val columns = Math.floorDiv(max(tile.left, 0), TILE_SIZE)..Math.floorDiv(min(tile.right, top.width) - 1, TILE_SIZE)
            columns.flatMap { column -> (Math.floorDiv(max(tile.top, 0), TILE_SIZE)..Math.floorDiv(min(tile.bottom, top.height) - 1, TILE_SIZE)).map { column to it } }
        }
    planned(generateSequence(reached) { level -> level.mapTo(HashSet()) { (column, row) -> column / 2 to row / 2 } }.take(levels.size).sumOf { it.size })
    val previewLevel = levels.first { max(it.width, it.height) <= PREVIEW_SIDE }
    val preview = BufferedImage(previewLevel.width, previewLevel.height, BufferedImage.TYPE_INT_RGB)
    var tiles = 0
    val pyramid =
        Pyramid(levels, previewLevel.zoom, stored) { key, image, fresh ->
            if (key.zoom == previewLevel.zoom) preview.draw(image, key.column * TILE_SIZE, key.row * TILE_SIZE, TILE_SIZE)
            if (fresh) {
                val png = !image.isOpaque()
                emit(MapTile(key.zoom, key.column, key.row, if (png) image.toPng() else image.toJpeg(TILE_QUALITY), png))
                tiles++
            }
        }
    val textures = HashMap<Int, ByteArray>()
    for (row in 0 until top.rows) {
        val y0 = row * TILE_SIZE
        val missing = (0 until top.columns).filter { TileKey(top.zoom, it, row) !in stored.keys }
        val band = placed.filter { tile -> tile.top < y0 + TILE_SIZE && tile.bottom > y0 && missing.any { tile.covers(it * TILE_SIZE) } }
        textures.keys.retainAll(band.mapTo(HashSet()) { it.fileId })
        textures += fetch(band.map { it.fileId }.filterNot { it in textures }.distinct())
        val drawn =
            missing.mapNotNull { column ->
                val x0 = column * TILE_SIZE
                val covering = band.filter { it.fileId in textures && it.covers(x0) }
                if (covering.isEmpty()) return@mapNotNull null
                val tile = BufferedImage(TILE_SIZE, TILE_SIZE, BufferedImage.TYPE_INT_ARGB)
                // Decoded per tile it touches, so no more than one texture is held decoded.
                covering.forEach { tile.draw(decodeBlp(textures.getValue(it.fileId)), it.left - x0, it.top - y0, it.right - it.left, it.bottom - it.top) }
                column to tile
            }
        pyramid.completeRow(top.zoom, row, drawn.toMap())
    }
    return TiledPicture(top.width, top.height, top.zoom, tiles, preview)
}

/** A texture's pixels on the picture; edges are rounded from the same positions as the neighbours', so tiles meet without seams. */
private class PixelTile(
    val fileId: Int,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    /** Whether it reaches into the tile column starting at [x0]. */
    fun covers(x0: Int) = left < x0 + TILE_SIZE && right > x0
}

private fun PlacedTile.inPixels(scale: Double) =
    PixelTile(
        fileId,
        (left * scale).roundToInt(),
        (top * scale).roundToInt(),
        ((left + width) * scale).roundToInt(),
        ((top + height) * scale).roundToInt(),
    )

/**
 * Builds each lower level from 2 × 2 tiles of the level above once their rows are done; holds one row of tiles per
 * level. [emit] gets each tile and whether it is new (else read back from [stored]).
 */
private class Pyramid(
    levels: List<PyramidLevel>,
    private val previewZoom: Int,
    private val stored: StoredTiles,
    private val emit: (TileKey, BufferedImage, Boolean) -> Unit,
) {
    private val rows = levels.associate { it.zoom to it.rows }
    private val storedRows = stored.keys.groupBy({ it.zoom to it.row }, { it.column })
    private val parents = HashMap<Int, TreeMap<Int, BufferedImage>>()

    /**
     * Completes [row] of level [zoom] with the new tiles [drawn] (column → image) and the stored ones a missing parent
     * or the preview needs; its second (or the level's last) row completes a row of the level below.
     */
    fun completeRow(
        zoom: Int,
        row: Int,
        drawn: Map<Int, BufferedImage>,
    ) {
        drawn.forEach { (column, image) -> add(TileKey(zoom, column, row), image, fresh = true) }
        storedRows[zoom to row].orEmpty().map { TileKey(zoom, it, row) }.filter { zoom == previewZoom || needsParent(it) }.forEach { key ->
            val image = stored.read(key)?.let { runCatching { ImageIO.read(ByteArrayInputStream(it)) }.getOrNull() }
            if (image != null) add(key, image, fresh = false) else log.warn("Stored map tile {} is unreadable; the level below is drawn without it", key)
        }
        if (zoom > 0 && (row % 2 == 1 || row == rows.getValue(zoom) - 1)) completeRow(zoom - 1, row / 2, parents.remove(zoom - 1).orEmpty())
    }

    /** Whether the tile's parent is not stored yet, so it is drawn from this tile. */
    private fun needsParent(key: TileKey) = key.zoom > 0 && TileKey(key.zoom - 1, key.column / 2, key.row / 2) !in stored.keys

    private fun add(
        key: TileKey,
        image: BufferedImage,
        fresh: Boolean,
    ) {
        emit(key, image, fresh)
        if (!needsParent(key)) return
        val parent = parents.getOrPut(key.zoom - 1, ::TreeMap).getOrPut(key.column / 2) { BufferedImage(TILE_SIZE, TILE_SIZE, BufferedImage.TYPE_INT_ARGB) }
        parent.draw(image, key.column % 2 * HALF_TILE, key.row % 2 * HALF_TILE, HALF_TILE)
    }
}

private fun BufferedImage.draw(
    image: BufferedImage,
    left: Int,
    top: Int,
    width: Int,
    height: Int = width,
) {
    val graphics = createGraphics()
    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    graphics.drawImage(image, left, top, width, height, null)
    graphics.dispose()
}

/** One zoom level of a tiled picture: [zoom] 0 fits one tile, each level above doubles the size. */
data class PyramidLevel(
    val zoom: Int,
    val width: Int,
    val height: Int,
) {
    val columns get() = Math.ceilDiv(width, TILE_SIZE)
    val rows get() = Math.ceilDiv(height, TILE_SIZE)
}

/** The levels of a [width] × [height] picture, most detailed (the picture itself) first. */
fun pyramidLevels(
    width: Int,
    height: Int,
): List<PyramidLevel> {
    val maxZoom = generateSequence(0) { it + 1 }.first { max(width, height) <= TILE_SIZE shl it }
    return (maxZoom downTo 0).map { zoom ->
        val divisor = 1 shl (maxZoom - zoom)
        PyramidLevel(zoom, Math.ceilDiv(width, divisor), Math.ceilDiv(height, divisor))
    }
}

/** One tile: JPEG, or PNG ([png]) when parts of it are transparent. */
class MapTile(
    val zoom: Int,
    val x: Int,
    val y: Int,
    val bytes: ByteArray,
    val png: Boolean = false,
)

/** Whether every pixel is opaque; tiles start transparent and only textures (or opaque children) fill them. */
private fun BufferedImage.isOpaque() = getRGB(0, 0, width, height, null, 0, width).all { it ushr 24 == 0xFF }

private fun BufferedImage.toPng(): ByteArray = ByteArrayOutputStream().use { out -> ImageIO.write(this, "png", out).let { out.toByteArray() } }

/** JPEG of this image; alpha (none left in opaque tiles) is dropped. */
fun BufferedImage.toJpeg(quality: Float): ByteArray {
    val rgb = if (colorModel.hasAlpha()) BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).also { it.draw(this, 0, 0, width, height) } else this
    val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
    val params =
        writer.defaultWriteParam.apply {
            compressionMode = ImageWriteParam.MODE_EXPLICIT
            compressionQuality = quality
        }
    return ByteArrayOutputStream().use { out ->
        ImageIO.createImageOutputStream(out).use { stream ->
            writer.output = stream
            writer.write(null, IIOImage(rgb, null, null), params)
        }
        writer.dispose()
        out.toByteArray()
    }
}
