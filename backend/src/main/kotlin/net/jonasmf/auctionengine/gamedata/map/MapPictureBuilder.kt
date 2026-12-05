package net.jonasmf.auctionengine.gamedata.map

import net.jonasmf.auctionengine.constant.GameVersion
import org.springframework.stereotype.Component
import java.security.MessageDigest

/** Longest side of a picture that is not large (see [GameMapTables.isLarge]): a zone's 4096² level takes 64 MB at most. */
private const val CAPPED_SIDE = 4096.0

/**
 * Builds a map's tile pyramid: open-world maps (no WMO) from their continent's minimap tiles cropped to the map's world
 * rectangle, others (caves, buildings, dungeons, floors, worlds) from their map art. Large maps (continents) are drawn
 * at the textures' full resolution, others at most 4096 px on the longer side. Tiles in `stored` (an interrupted build's)
 * are kept; [planned] gets the number of tiles it will store up front. Null when neither source exists.
 */
@Component
class MapPictureBuilder(
    private val catalog: GameMapCatalog,
    private val files: GameFiles,
) {
    /** What the picture of [uiMapId] is drawn from in this build; null when neither source exists. Reads the continent's WDT, not the textures. */
    fun plan(
        version: GameVersion,
        tables: GameMapTables,
        uiMapId: Int,
    ): PictureJob? {
        val minimap = tables.minimapAssignment(uiMapId)?.let { minimapPlan(it, catalog.minimapTiles(version, tables, it.mapId)) }
        val plan = minimap ?: tables.mapArt[uiMapId]?.plan() ?: return null
        return PictureJob(plan, if (tables.isLarge(uiMapId)) null else CAPPED_SIDE)
    }

    fun render(
        job: PictureJob,
        tables: GameMapTables,
        stored: StoredTiles = StoredTiles(),
        planned: (Int) -> Unit = {},
        emit: (MapTile) -> Unit,
    ): TiledPicture? = renderPyramid(job.plan, job.maxSide, { files.files(tables.build, it) }, stored, planned, emit)
}

/** A picture's texture layout and size cap: the same job in another game build draws the same picture (textures kept). */
data class PictureJob(
    val plan: PicturePlan,
    val maxSide: Double?,
) {
    /** Stable across game builds while the textures' file ids, places and the size cap stay the same. */
    fun fingerprint(format: Int): String {
        val tiles = plan.tiles.joinToString("|") { "${it.fileId},${it.left},${it.top},${it.width},${it.height}" }
        val text = "v$format|$maxSide|${plan.width}x${plan.height}|$tiles"
        return MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(FINGERPRINT_LENGTH)
    }
}

/** Hex digits of a fingerprint (96 bits). */
internal const val FINGERPRINT_LENGTH = 24
