package net.jonasmf.auctionengine.gamedata.map

import net.jonasmf.auctionengine.integration.tsm.parseCsvLine
import org.slf4j.LoggerFactory
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One UiMap row; [type] is the table's number (0 cosmic … 6 orphan). */
data class UiMapRow(
    val id: Int,
    val name: String,
    val parentId: Int,
    val type: Int,
)

/** The map art of a uiMap: layer 0, [width] × [height] px cut from a grid of tiles (`row`, `column`, file id). */
data class MapArt(
    val width: Int,
    val height: Int,
    val tileWidth: Int,
    val tileHeight: Int,
    val tiles: List<Triple<Int, Int, Int>>,
) {
    fun plan() =
        PicturePlan(
            tiles.map { (row, column, fileId) ->
                PlacedTile(fileId, column * tileWidth.toDouble(), row * tileHeight.toDouble(), tileWidth.toDouble(), tileHeight.toDouble())
            },
            width.toDouble(),
            height.toDouble(),
        )
}

/** One floor of a multi-floor map: its floors share [group], [index] orders them. */
data class MapFloorRow(
    val group: Int,
    val index: Int,
    val name: String,
)

/** UiMap types from continents down (zones, dungeons, caves): above them, world and cosmic maps span several continents. */
private const val CONTINENT_TYPE = 2

/** Map art is 1002 × 668 px. */
private const val MAP_ART_SHAPE = 1.5

private val log = LoggerFactory.getLogger(GameMapTables::class.java)

/** The client tables maps are built from, for one [build]. */
class GameMapTables(
    val build: String,
    val uiMaps: Map<Int, UiMapRow>,
    private val assignments: Map<Int, List<MapAssignment>>,
    /** Map id → its WDT file, which lists the continent's minimap tiles. */
    val wdtFileIds: Map<Int, Int>,
    val mapArt: Map<Int, MapArt>,
    /** UiMap id → its floor when it is one of several (none in WoW Forever). */
    val floors: Map<Int, MapFloorRow> = emptyMap(),
    /** (parent, child) uiMap ids → where the child sits on the parent, for maps of other continents (UiMapLink). */
    private val links: Map<Pair<Int, Int>, Rect> = emptyMap(),
    /** Instance map id → its entrances (map id, world position), from the dungeon journal. */
    private val entrances: Map<Int, List<Pair<Int, WorldPoint>>> = emptyMap(),
) {
    /** The top-most map without a parent: the cosmic map, else the world (WoW Forever's Azeroth). */
    val rootId: Int = uiMaps.values.filter { it.parentId == 0 }.minWith(compareBy({ it.type }, { it.id })).id

    /** The assignment that places the whole uiMap: the first in order, the largest of equals. */
    fun mainAssignment(uiMapId: Int): MapAssignment? =
        assignments[uiMapId]
            .orEmpty()
            .filter { it.isUsable }
            .minWithOrNull(compareBy<MapAssignment> { it.orderIndex }.thenByDescending { it.uiArea() })

    /** [uiMapId] and its parents, nearest first; unknown ids give an empty list. */
    fun chain(uiMapId: Int): List<Int> {
        val chain = linkedSetOf<Int>()
        var current = uiMaps[uiMapId]
        while (current != null && chain.add(current.id)) current = uiMaps[current.parentId]
        return chain.toList()
    }

    /** The maps shown for places on [placed]: those, their parents, the other floors of their maps and the root. */
    fun shown(placed: Collection<Int>): Set<Int> {
        val groups = placed.mapNotNullTo(HashSet()) { floors[it]?.group }
        return placed.flatMapTo(mutableSetOf(rootId)) { chain(it) } + floors.filterValues { it.group in groups }.keys
    }

    /** The assignment whose continent minimap tiles make the picture: open-world terrain with a WDT, continents and smaller. */
    fun minimapAssignment(uiMapId: Int): MapAssignment? =
        mainAssignment(uiMapId)?.takeIf {
            it.wmoGroupId == 0 && it.mapId in wdtFileIds && (uiMaps[uiMapId]?.type ?: 0) >= CONTINENT_TYPE
        }

    /** Whether a picture can be built, without fetching tiles: map art, or open-world terrain with a WDT. */
    fun hasPicture(uiMapId: Int): Boolean = uiMapId in mapArt || minimapAssignment(uiMapId) != null

    /** Whether the picture is a continent's minimap: drawn at full resolution, so its zones need no tiles of their own. */
    fun isLarge(uiMapId: Int): Boolean = uiMaps[uiMapId]?.type == CONTINENT_TYPE && minimapAssignment(uiMapId) != null

    /**
     * Where [uiMapId] sits on its parent's picture: through the parent's assignment on the same map that holds its
     * middle, else the parent's first on that map (Azeroth places all of Khaz Algar through the Isle of Dorn's).
     */
    fun inParent(uiMapId: Int): Rect? {
        val child = mainAssignment(uiMapId) ?: return null
        val parentId = uiMaps[uiMapId]?.parentId ?: return null
        val middle = child.uiToWorld(0.5, 0.5)
        val sameMap = assignments[parentId].orEmpty().filter { it.isUsable && it.mapId == child.mapId }.sortedBy { it.orderIndex }
        return (sameMap.firstOrNull { it.contains(middle) } ?: sameMap.firstOrNull())?.let { inParent(child, it) }
    }

    /** The shape (width / height) of [uiMapId]'s picture: its minimap's, else its art's, else 3:2 like map art. */
    fun shape(uiMapId: Int): Double =
        minimapAssignment(uiMapId)?.tileRect()?.let { it.width / it.height }
            ?: mapArt[uiMapId]?.let { it.width.toDouble() / it.height }
            ?: MAP_ART_SHAPE

    /**
     * Where [uiMapId] lies on the root map (0..1), through each map's place on its parent fitted to its picture's
     * shape; null where that is unknown (dungeons).
     */
    fun rootRect(uiMapId: Int): Rect? {
        val chain = chain(uiMapId)
        val root = chain.indexOf(rootId).takeIf { it >= 0 } ?: return null
        return chain.take(root).foldRight(Rect(0.0, 0.0, 1.0, 1.0)) { id, outer ->
            val parentId = uiMaps.getValue(id).parentId
            val inner = inParent(id) ?: links[parentId to id] ?: return null
            inner.fitted(shape(parentId), shape(id)).within(outer)
        }
    }

    /** Where the entrance of instance map [uiMapId] is on the root map (0..1): its first journal entrance on a parent. */
    fun entrance(uiMapId: Int): Pair<Double, Double>? {
        val instance = mainAssignment(uiMapId)?.mapId ?: return null
        val parents = chain(uiMapId).drop(1)
        return entrances[instance].orEmpty().firstNotNullOfOrNull { (mapId, point) ->
            parents.firstNotNullOfOrNull { parent ->
                val on = assignments[parent].orEmpty().filter { it.isUsable && it.mapId == mapId && it.contains(point) }.minByOrNull { it.orderIndex }
                on?.let { rootRect(parent) }?.let { rect -> on.worldToUi(point).let { (left, top) -> rect.at(left, top) } }
            }
        }
    }
}

private fun MapAssignment.uiArea() = (uiMax.first - uiMin.first) * (uiMax.second - uiMin.second)

fun loadGameMapTables(
    files: GameFiles,
    build: String,
): GameMapTables {
    val table = { name: String -> Csv(files.table(name, build)) }
    val uiMaps =
        table("UiMap").select("ID", "Name_lang", "ParentUiMapID", "Type").associate { (id, name, parent, type) ->
            id.toInt() to UiMapRow(id.toInt(), name, parent.toInt(), type.toInt())
        }
    val assignments =
        table("UiMapAssignment")
            .select("UiMapID", "MapID", "OrderIndex", "WMOGroupID", "UiMin_0", "UiMin_1", "UiMax_0", "UiMax_1", "Region_0", "Region_1", "Region_3", "Region_4")
            .map { cells ->
                val n = cells.map { it.toDouble() }
                MapAssignment(n[0].toInt(), n[1].toInt(), n[2].toInt(), n[3].toInt(), n[4] to n[5], n[6] to n[7], n[8], n[9], n[10], n[11])
            }.groupBy { it.uiMapId }
    val wdtFileIds =
        table("Map").select("ID", "WdtFileDataID").associate { (id, wdt) -> id.toInt() to wdt.toInt() }.filterValues { it > 0 }
    // WoW Forever has no floors, map links or dungeon journal; a table whose columns changed turns off only its feature.
    fun optional(
        name: String,
        vararg columns: String,
    ): List<List<String>>? {
        val csv =
            try {
                table(name)
            } catch (_: NoSuchElementException) {
                return null
            }
        return runCatching { csv.select(*columns) }.onFailure { log.warn("Client table {} left out: {}", name, it.message) }.getOrNull()
    }
    val floors =
        optional("UiMapGroupMember", "UiMapID", "UiMapGroupID", "FloorIndex", "Name_lang")?.associate { (id, group, floor, name) ->
            id.toInt() to MapFloorRow(group.toInt(), floor.toInt(), name)
        }
    // The first link of each pair wins: later ones are alternatives for other phases.
    val links =
        optional("UiMapLink", "ParentUiMapID", "ChildUiMapID", "OrderIndex", "UiMin_0", "UiMin_1", "UiMax_0", "UiMax_1")
            ?.sortedByDescending { it[2].toInt() }
            ?.associate { cells -> (cells[0].toInt() to cells[1].toInt()) to cells.drop(3).map { it.toDouble() }.let { Rect(it[0], it[1], it[2], it[3]) } }
    val instanceMaps = optional("JournalInstance", "ID", "MapID")?.associate { (id, map) -> id to map.toInt() }.orEmpty()
    val entrances =
        optional("JournalInstanceEntrance", "JournalInstanceID", "MapID", "Position_0", "Position_1")
            ?.mapNotNull { (instance, map, north, west) -> instanceMaps[instance]?.let { it to (map.toInt() to WorldPoint(north.toDouble(), west.toDouble())) } }
            ?.groupBy({ it.first }, { it.second })
    return GameMapTables(build, uiMaps, assignments, wdtFileIds, mapArt(table), floors.orEmpty(), links.orEmpty(), entrances.orEmpty())
}

/** Map id → names in another locale. */
fun loadUiMapNames(
    files: GameFiles,
    build: String,
    locale: String,
): Map<Int, String> = Csv(files.table("UiMap", build, locale)).select("ID", "Name_lang").associate { (id, name) -> id.toInt() to name }

private fun mapArt(table: (String) -> Csv): Map<Int, MapArt> {
    val styleOfArt = table("UiMapArt").select("ID", "UiMapArtStyleID").associate { (id, style) -> id.toInt() to style.toInt() }
    val layers =
        table("UiMapArtStyleLayer")
            .select("UiMapArtStyleID", "LayerIndex", "LayerWidth", "LayerHeight", "TileWidth", "TileHeight")
            .filter { it[1] == "0" }
            .associate { cells -> cells[0].toInt() to cells.drop(2).map { it.toInt() } }
    val tilesOfArt =
        table("UiMapArtTile")
            .select("UiMapArtID", "LayerIndex", "RowIndex", "ColIndex", "FileDataID")
            .filter { it[1] == "0" }
            .groupBy({ it[0].toInt() }, { Triple(it[2].toInt(), it[3].toInt(), it[4].toInt()) })
    // A uiMap's art without a phase, else its first.
    return table("UiMapXMapArt")
        .select("UiMapID", "UiMapArtID", "PhaseID")
        .sortedBy { it[2].toInt() }
        .groupBy({ it[0].toInt() }, { it[1].toInt() })
        .mapNotNull { (uiMapId, arts) ->
            val art = arts.first()
            val layer = styleOfArt[art]?.let { layers[it] } ?: return@mapNotNull null
            val tiles = tilesOfArt[art] ?: return@mapNotNull null
            uiMapId to MapArt(layer[0], layer[1], layer[2], layer[3], tiles)
        }.toMap()
}

private const val MAID_ENTRY_BYTES = 32
private const val MINIMAP_ENTRY_OFFSET = 28

/** The minimap tile file ids (`y * 64 + x` → file id) a WDT's MAID chunk lists; chunk ids are stored reversed. */
fun minimapTiles(wdt: ByteArray): Map<Int, Int> {
    val buffer = ByteBuffer.wrap(wdt).order(ByteOrder.LITTLE_ENDIAN)
    var offset = 0
    while (offset + 8 <= wdt.size) {
        val size = buffer.getInt(offset + 4)
        if (size < 0 || size > wdt.size - offset - 8) return emptyMap()
        if (String(wdt, offset, 4, Charsets.US_ASCII) == "DIAM") {
            if (size < TILES_PER_SIDE * TILES_PER_SIDE * MAID_ENTRY_BYTES) return emptyMap()
            return (0 until TILES_PER_SIDE * TILES_PER_SIDE)
                .associateWith { buffer.getInt(offset + 8 + it * MAID_ENTRY_BYTES + MINIMAP_ENTRY_OFFSET) }
                .filterValues { it > 0 }
        }
        offset += 8 + size
    }
    return emptyMap()
}

private class Csv(
    text: String,
) {
    private val lines = records(text).map(::parseCsvLine)
    private val header = lines.first()

    /** The [columns] of every row, in that order. */
    fun select(vararg columns: String): List<List<String>> {
        val indices = columns.map { name -> header.indexOf(name).also { require(it >= 0) { "No column $name" } } }
        return lines.drop(1).map { row -> indices.map { row[it] } }
    }
}

/** The text's records: lines, except that a quoted cell (a description) may hold line breaks. */
private fun records(text: String): List<String> {
    val records = mutableListOf<String>()
    var start = 0
    var quoted = false
    text.forEachIndexed { index, char ->
        if (char == '"') quoted = !quoted
        if (char == '\n' && !quoted) {
            records += text.substring(start, index).trimEnd('\r')
            start = index + 1
        }
    }
    records += text.substring(start)
    return records.filter { it.isNotEmpty() }
}
