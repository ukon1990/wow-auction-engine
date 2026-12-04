package net.jonasmf.auctionengine.gamedata.route

import net.jonasmf.auctionengine.gamedata.NpcFactsRepository
import net.jonasmf.auctionengine.gamedata.PriceHouse
import net.jonasmf.auctionengine.gamedata.WorldRepository
import net.jonasmf.auctionengine.gamedata.WorldService
import net.jonasmf.auctionengine.gamedata.WorldSourceKind
import net.jonasmf.auctionengine.gamedata.contributedGameVersion
import net.jonasmf.auctionengine.gamedata.localeColumn
import net.jonasmf.auctionengine.gamedata.map.GameMapCatalog
import net.jonasmf.auctionengine.gamedata.map.GameMapService
import net.jonasmf.auctionengine.generated.model.DataBuild
import net.jonasmf.auctionengine.generated.model.NpcFacts
import net.jonasmf.auctionengine.generated.model.WorldProfession
import net.jonasmf.auctionengine.generated.model.WorldRoutes
import net.jonasmf.auctionengine.generated.model.WorldRoutesAssumptions
import net.jonasmf.auctionengine.generated.model.WorldRoutesRoutesInner
import net.jonasmf.auctionengine.generated.model.WorldRoutesRoutesInner.Rating
import net.jonasmf.auctionengine.generated.model.WorldRoutesRoutesInnerDropsInner
import net.jonasmf.auctionengine.generated.model.WorldRoutesRoutesInnerOnTheWayInner
import net.jonasmf.auctionengine.generated.model.WorldRoutesRoutesInnerOnTheWayInnerSpotsInner
import net.jonasmf.auctionengine.generated.model.WorldRoutesRoutesInnerStopsInner
import net.jonasmf.auctionengine.generated.model.WorldRoutesRoutesInnerStopsInnerTargetsInner
import net.jonasmf.auctionengine.media.repository.NpcPortraitRepository
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.time.Clock
import java.time.Duration
import kotlin.math.roundToInt

/** Assumptions of the estimates (docs/game-maps.md "Farming routes"): running speed, a typical open-world respawn. */
private val PACE = RoutePace(speedYardsPerSecond = 7.0, respawnSeconds = 300)
private const val SECONDS_PER_KILL = 8
private const val SECONDS_PER_GATHER = 3

/** Spots within this many yards are one stop. */
private const val STOP_RADIUS_YARDS = 60.0

/** A zone's width when the game's tables do not place the map (about Elwynn Forest's), and map art's shape. */
private const val FALLBACK_WIDTH_YARDS = 3000.0
private const val FALLBACK_SHAPE = 1.5

/** Mobs more than this many levels above the character are left out. */
private const val LEVEL_GAP = 3

/** Routes and maps' raw inputs kept at most; a map's inputs are its places, tallies, priced loot and NPC facts. */
private const val MAX_CACHED_ROUTES = 500
private const val MAX_CACHED_MAPS = 1000

private typealias SourceKey = Pair<WorldSourceKind, Int>

private data class RouteKey(
    val gameVersionId: Int,
    val house: PriceHouse,
    val itemId: Int?,
    val mapId: Int?,
    val professions: List<WorldProfession>,
    val level: Int?,
    val locale: String,
)

private data class MapKey(
    val gameVersionId: Int,
    val house: PriceHouse,
    val mapId: Int,
)

/** An NPC or object with places on a map: its spots, its tallies and the patch rule of its main loot. */
private class MapSource(
    val spots: List<RoutePlaceRow>,
    val tallies: List<SourceTally>,
    val dataBuild: DataBuild?,
) {
    val name get() = spots.first().name
}

/** What a map's routes are computed from, for any professions, level and goal. */
private class MapInputs(
    val sources: Map<SourceKey, MapSource>,
    val facts: Map<Int, NpcFacts>,
)

/** A map's route: its [targets] (whose figures rank it), [onTheWay] targets and the loop through the targets. */
private class MapRoute(
    val mapId: Int,
    val loop: RouteLoop<SourceKey>,
    val sources: Map<SourceKey, MapSource>,
    val targets: Map<SourceKey, TargetWorth>,
    val onTheWay: Map<SourceKey, TargetWorth>,
) {
    val figures = routeFigures(targets.values)
    val drops = routeDrops(targets.values)
}

/** The addon's target key (`npc:12`), its tie-break after worth. */
private val SourceKey.addonKey get() = "${first.place}:$second"

/**
 * Farming routes (issue #151): per map, the mobs and nodes whose counting loot gives the goal, rated and ranked like the
 * addon's `RouteLogic` (RouteTargets.kt, RouteRating.kt), with their contributed spots clustered into stops and ordered
 * into a loop for the per-hour estimate. Each map's raw inputs are cached per house, the routes per goal and options.
 */
@Service
class RouteService(
    private val world: WorldService,
    private val worldRepository: WorldRepository,
    private val repository: RouteRepository,
    private val npcFacts: NpcFactsRepository,
    private val portraits: NpcPortraitRepository,
    private val maps: GameMapService,
    private val catalog: GameMapCatalog,
    clock: Clock,
    @param:Value("\${wae.world.routes-cache:PT5M}") cacheFor: Duration,
) {
    private val results = RouteCache<RouteKey, WorldRoutes>(cacheFor, MAX_CACHED_ROUTES, clock)
    private val inputs = RouteCache<MapKey, MapInputs>(cacheFor, MAX_CACHED_MAPS, clock)

    @Suppress("LongParameterList")
    fun routes(
        gameVersion: String,
        locale: String?,
        region: String,
        realmSlug: String,
        goal: String,
        itemId: Int?,
        mapId: Int?,
        requested: List<WorldProfession>?,
        level: Int?,
        subject: String?,
    ): WorldRoutes {
        val version = contributedGameVersion(gameVersion)
        val wanted =
            when (goal) {
                WorldRoutes.Goal.GOLD.value -> null
                WorldRoutes.Goal.ITEM.value -> itemId ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "The item goal needs an itemId")
                else -> throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown goal")
            }
        val house = world.priceHouse(version, region, realmSlug) ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown realm")
        val key = RouteKey(version.id, house, wanted, mapId, world.professions(version, requested, subject), level, localeColumn(locale))
        // Map names take the request's locale; the key's column only tells cached results apart.
        return results.get(key) { compute(gameVersion, locale, key) }
    }

    private fun compute(
        gameVersion: String,
        locale: String?,
        key: RouteKey,
    ): WorldRoutes {
        val mapIds =
            when {
                key.mapId != null -> listOf(key.mapId)
                key.itemId != null -> repository.itemMaps(key.gameVersionId, key.itemId)
                else -> worldRepository.placesPerMap(key.gameVersionId).keys.sorted()
            }
        val tables = catalog.tables(contributedGameVersion(gameVersion))
        val routes =
            mapIds.mapNotNull { mapId ->
                val yards = tables?.mainAssignment(mapId)?.let { (it.maxY - it.minY) / (it.uiMax.first - it.uiMin.first) to (it.maxX - it.minX) / (it.uiMax.second - it.uiMin.second) }
                val mapKey = MapKey(key.gameVersionId, key.house, mapId)
                mapRoute(key, mapId, inputs.get(mapKey) { load(mapKey) }, yards ?: (FALLBACK_WIDTH_YARDS to FALLBACK_WIDTH_YARDS / (tables?.shape(mapId) ?: FALLBACK_SHAPE)))
            }
        val rated = rankRoutes(routes, { it.mapId }) { it.figures }
        val names = maps.maps(gameVersion, rated.map { it.first.mapId }, locale).associate { it.id to it.name }
        val npcIds = rated.flatMap { (route) -> (route.targets.keys + route.onTheWay.keys).filter { it.first == WorldSourceKind.NPC }.map { it.second } }
        val portraitUrls = portraits.urls(key.gameVersionId, npcIds)
        val items = repository.items(key.gameVersionId, rated.flatMap { (route) -> route.drops.map { it.first } }.distinct(), key.locale)
        return WorldRoutes(
            goal = if (key.itemId == null) WorldRoutes.Goal.GOLD else WorldRoutes.Goal.ITEM,
            professions = key.professions,
            assumptions = WorldRoutesAssumptions(PACE.respawnSeconds, PACE.speedYardsPerSecond, SECONDS_PER_KILL, SECONDS_PER_GATHER),
            routes = rated.map { (route, rating) -> route.toModel(rating, names[route.mapId] ?: route.mapId.toString(), portraitUrls, items, key.itemId != null) },
            itemId = key.itemId,
        )
    }

    /** The map's sources with their spots, tallies and priced loot, and its NPCs' facts. */
    private fun load(map: MapKey): MapInputs {
        val places = repository.places(map.gameVersionId, map.mapId).groupBy { row -> row.kind to row.refId }
        if (places.isEmpty()) return MapInputs(emptyMap(), emptyMap())
        val tallies = repository.tallies(map.gameVersionId, map.mapId).groupBy { row -> row.kind to row.refId }
        val loot = repository.loot(map.gameVersionId, map.mapId, map.house).groupBy { row -> Triple(row.kind, row.refId, row.sourceKind) }
        val sources =
            places.mapValues { (source, spots) ->
                val rows = tallies[source].orEmpty().sortedBy { row -> row.sourceKind != source.first.lootKinds.first() }
                MapSource(
                    spots,
                    rows.map { row -> SourceTally(row.sourceKind, row.opened, row.coin, loot[Triple(source.first, source.second, row.sourceKind)].orEmpty()) },
                    rows.firstNotNullOfOrNull { row -> row.dataBuild },
                )
            }
        return MapInputs(sources, npcFacts.facts(map.gameVersionId, places.keys.filter { source -> source.first == WorldSourceKind.NPC }.map { source -> source.second }))
    }

    /**
     * The route on [mapId] ([yards]: the map's width and height): gold takes every counting target, an item the targets
     * that give it, with the map's targets of the other type (mob or node) on the way. Null without targets, when most
     * are out of level range, or when the targets are worth nothing.
     */
    private fun mapRoute(
        key: RouteKey,
        mapId: Int,
        inputs: MapInputs,
        yards: Pair<Double, Double>,
    ): MapRoute? {
        val counting = inputs.sources.mapNotNull { (source, input) -> targetWorth(input.tallies, key.professions, key.itemId)?.let { source to it } }
        val inLevel = { source: SourceKey -> key.level == null || source.first != WorldSourceKind.NPC || inputs.facts[source.second].inRange(key.level) }
        val (inRange, outOfRange) = counting.filter { key.itemId == null || it.second.wantedPerLoot > 0 }.partition { inLevel(it.first) }
        if (inRange.isEmpty() || outOfRange.size > inRange.size || (key.itemId == null && inRange.all { it.second.perLoot <= 0 })) return null
        val types = inRange.map { it.first.first }.toSet()
        val onTheWay = if (key.itemId == null) emptyList() else counting.filter { it.first.first !in types && inLevel(it.first) }
        val spots =
            inRange.flatMap { (source, worth) ->
                val perKill = if (key.itemId == null) worth.perLoot.toDouble() else worth.wantedPerLoot
                val seconds = SECONDS_PER_KILL + if ("gather" in worth.kinds) SECONDS_PER_GATHER else 0
                val target = RouteTarget(source, perKill, seconds, inputs.facts[source.second]?.seenAtOnce.takeIf { source.first == WorldSourceKind.NPC })
                inputs.sources.getValue(source).spots.map { RouteSpot(target, it.x * yards.first, it.y * yards.second) }
            }
        val loop = PACE.bestLoop(clusterStops(spots, STOP_RADIUS_YARDS))
        return MapRoute(mapId, loop.copy(stops = loop.stops.map { it.copy(x = it.x / yards.first, y = it.y / yards.second) }), inputs.sources, inRange.toMap(), onTheWay.toMap())
    }
}

/** Whether a mob is at most [LEVEL_GAP] above [level]; unknown levels count, "??" bosses (-1) do not. */
private fun NpcFacts?.inRange(level: Int): Boolean {
    val min = this?.levelMin ?: return true
    return min >= 0 && min <= level + LEVEL_GAP
}

private fun MapRoute.toModel(
    rating: Rating,
    mapName: String,
    portraitUrls: Map<Int, String>,
    items: Map<Int, RouteItemRow>,
    item: Boolean,
): WorldRoutesRoutesInner {
    val places = targets.keys.flatMap { sources.getValue(it).spots }
    val name = { source: SourceKey -> sources.getValue(source).name }
    val portrait = { (kind, refId): SourceKey -> portraitUrls[refId].takeIf { kind == WorldSourceKind.NPC } }
    return WorldRoutesRoutesInner(
        mapId = mapId,
        mapName = mapName,
        perLoot = figures.perLoot,
        wantedPerLoot = figures.wantedPerLoot.takeIf { item },
        share = figures.share.takeIf { item },
        perHour = loop.perHour,
        perLap = loop.perLap,
        lapSeconds = loop.lapSeconds.roundToInt(),
        kills = loop.stops.sumOf { stop -> stop.kills.values.sum() },
        loots = figures.loots,
        players = places.maxOf { it.players },
        rating = rating,
        stops =
            loop.stops.map { stop ->
                WorldRoutesRoutesInnerStopsInner(
                    x = stop.x,
                    y = stop.y,
                    perLap = stop.perLap,
                    targets =
                        stop.kills.map { (target, kills) ->
                            val worth = targets.getValue(target.key)
                            WorldRoutesRoutesInnerStopsInnerTargetsInner(
                                kind = WorldRoutesRoutesInnerStopsInnerTargetsInner.Kind.forValue(target.key.first.place),
                                refId = target.key.second,
                                kills = kills,
                                perKill = target.perKill,
                                perLoot = worth.perLoot,
                                loots = worth.loots,
                                name = name(target.key),
                                portraitUrl = portrait(target.key),
                            )
                        },
                )
            },
        onTheWay =
            onTheWay.entries.sortedWith(compareByDescending<Map.Entry<SourceKey, TargetWorth>> { it.value.perLoot }.thenBy { it.key.addonKey }).map { (source, worth) ->
                WorldRoutesRoutesInnerOnTheWayInner(
                    kind = WorldRoutesRoutesInnerOnTheWayInner.Kind.forValue(source.first.place),
                    refId = source.second,
                    perLoot = worth.perLoot,
                    loots = worth.loots,
                    spots = sources.getValue(source).spots.map { WorldRoutesRoutesInnerOnTheWayInnerSpotsInner(it.x, it.y) },
                    name = name(source),
                    portraitUrl = portrait(source),
                )
            },
        drops =
            drops.map { (itemId, drop) ->
                WorldRoutesRoutesInnerDropsInner(
                    itemId = itemId,
                    amountPerLoot = drop.amountPerLoot,
                    chance = drop.chance,
                    valuePerLoot = drop.valuePerLoot,
                    way = WorldRoutesRoutesInnerDropsInner.Way.forValue(drop.way),
                    name = items[itemId]?.name,
                    quality = items[itemId]?.quality,
                    mediaUrl = items[itemId]?.mediaUrl,
                )
            },
        dataBuild = targets.keys.mapNotNull { sources.getValue(it).dataBuild }.maxByOrNull { it.scope.ordinal },
    )
}
