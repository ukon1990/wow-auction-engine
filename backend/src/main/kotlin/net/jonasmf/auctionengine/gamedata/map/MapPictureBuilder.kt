package net.jonasmf.auctionengine.gamedata.map

import net.jonasmf.auctionengine.constant.GameVersion
import org.springframework.stereotype.Component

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
    fun build(
        version: GameVersion,
        tables: GameMapTables,
        uiMapId: Int,
        stored: StoredTiles = StoredTiles(),
        planned: (Int) -> Unit = {},
        emit: (MapTile) -> Unit,
    ): TiledPicture? {
        val minimap = tables.minimapAssignment(uiMapId)?.let { minimapPlan(it, catalog.minimapTiles(version, tables, it.mapId)) }
        val plan = minimap ?: tables.mapArt[uiMapId]?.plan() ?: return null
        val maxSide = if (tables.isLarge(uiMapId)) null else CAPPED_SIDE
        return renderPyramid(plan, maxSide, { files.files(tables.build, it) }, stored, planned, emit)
    }
}
