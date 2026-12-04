package net.jonasmf.auctionengine.gamedata.map

import net.jonasmf.auctionengine.gamedata.contributedGameVersion
import net.jonasmf.auctionengine.gamedata.localeColumn
import net.jonasmf.auctionengine.generated.model.GameMap
import net.jonasmf.auctionengine.generated.model.GameMapInParent
import net.jonasmf.auctionengine.generated.model.MapFloor
import net.jonasmf.auctionengine.generated.model.MapBuildStatus
import net.jonasmf.auctionengine.generated.model.MapPoint
import net.jonasmf.auctionengine.generated.model.MapRect
import net.jonasmf.auctionengine.generated.model.PlaceKindCounts
import net.jonasmf.auctionengine.generated.model.WorldAtlas
import net.jonasmf.auctionengine.generated.model.WorldAtlasMap
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.time.Instant

/** Locales the game ships; `en_GB` and `pt_PT` read as the game's `enUS` and `ptBR`. */
private val GAME_LOCALES = setOf("deDE", "esES", "esMX", "frFR", "itIT", "koKR", "ptBR", "ruRU", "zhCN", "zhTW")

private val NO_PLACES = PlaceKindCounts(0, 0, 0, 0)

/** The game's maps from its own client tables: names, parents and where each sits on its parent. */
@Service
class GameMapService(
    private val catalog: GameMapCatalog,
    private val pictures: MapPictureService,
) {
    /** The maps [ids] and their parent chains; unknown ids are left out. */
    fun maps(
        gameVersion: String,
        ids: List<Int>,
        locale: String?,
    ): List<GameMap> {
        val version = contributedGameVersion(gameVersion)
        val tables = catalog.tables(version) ?: return emptyList()
        val localNames = catalog.localNames(version, tables.build, gameLocale(localeColumn(locale)))
        val chains = ids.flatMap { tables.chain(it) }.distinct()
        val sizes = pictures.sizes(version, tables, chains.filter { tables.hasPicture(it) } intersect pictures.shownMaps(version, tables))
        return chains.map { id ->
            val map = tables.uiMaps.getValue(id)
            GameMap(
                id = id,
                name = localNames[id]?.takeIf { it.isNotBlank() } ?: map.name,
                type = mapType(map),
                hasPicture = tables.hasPicture(id),
                parentId = map.parentId.takeIf { it > 0 },
                inParent = tables.inParent(id)?.let { GameMapInParent(it.x0, it.y0, it.x1, it.y1) },
                picture = sizes[id],
            )
        }
    }

    /**
     * The maps shown for [places] (map id → places on it) on one flat map of the root map: each with its rectangle on
     * the root, or for maps in a space of their own (dungeons) the spot of their entrance; [kinds] (map id → places per
     * kind) are counted the same way.
     */
    fun atlas(
        gameVersion: String,
        places: Map<Int, Int>,
        locale: String?,
        kinds: Map<Int, PlaceKindCounts> = emptyMap(),
    ): WorldAtlas {
        val version = contributedGameVersion(gameVersion)
        val tables = catalog.tables(version) ?: throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Map tables unavailable")
        val localNames = catalog.localNames(version, tables.build, gameLocale(localeColumn(locale)))
        val totals = HashMap<Int, Int>()
        places.forEach { (id, count) -> tables.chain(id).forEach { totals.merge(it, count, Int::plus) } }
        val kindTotals = HashMap<Int, PlaceKindCounts>()
        kinds.forEach { (id, counts) -> tables.chain(id).forEach { kindTotals.merge(it, counts, PlaceKindCounts::plus) } }
        val shown = tables.shown(places.keys).sorted()
        val sizes = pictures.sizes(version, tables, shown.filter { tables.hasPicture(it) })
        val maps =
            shown.map { id ->
                val map = tables.uiMaps.getValue(id)
                val rect = tables.rootRect(id)
                WorldAtlasMap(
                    id = id,
                    name = localNames[id]?.takeIf { it.isNotBlank() } ?: map.name,
                    type = WorldAtlasMap.Type.forValue(mapType(map).value),
                    hasPicture = tables.hasPicture(id),
                    minimapMapId = tables.minimapAssignment(id)?.mapId,
                    places = places[id] ?: 0,
                    totalPlaces = totals[id] ?: 0,
                    placesByKind = kinds[id] ?: NO_PLACES,
                    totalPlacesByKind = kindTotals[id] ?: NO_PLACES,
                    parentId = map.parentId.takeIf { it > 0 },
                    picture = sizes[id],
                    rect = rect?.let { MapRect(it.x0, it.y0, it.x1, it.y1) },
                    entrance = if (rect == null) tables.entrance(id)?.let { MapPoint(it.first, it.second) } else null,
                    floor = tables.floors[id]?.let { MapFloor(it.group, it.index, it.name) },
                    building = pictures.buildStatus(version, tables, id)?.toModel(),
                )
            }
        return WorldAtlas(tables.rootId, maps)
    }
}

private fun MapBuild.toModel() =
    MapBuildStatus(
        state = if (startedAt == null) MapBuildStatus.State.QUEUED else MapBuildStatus.State.BUILDING,
        done = done.coerceAtMost(total),
        total = total,
        etaSeconds = etaSeconds(Instant.now()),
    )

private fun mapType(map: UiMapRow) = GameMap.Type.entries.getOrElse(map.type) { GameMap.Type.ORPHAN }

/** The game's locale for a `locale` table column such as `de_de`; English when the game has no such locale. */
private fun gameLocale(column: String): String {
    val (language, country) = column.split('_').let { it[0] to it.getOrElse(1) { "" }.uppercase() }
    return "$language$country".takeIf { it in GAME_LOCALES } ?: if (language == "pt") "ptBR" else DEFAULT_GAME_LOCALE
}
