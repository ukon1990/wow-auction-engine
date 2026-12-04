package net.jonasmf.auctionengine.gamedata.route

import net.jonasmf.auctionengine.gamedata.ItemSourceQuery
import net.jonasmf.auctionengine.gamedata.ItemSourceRepository
import net.jonasmf.auctionengine.gamedata.NpcFactsRepository
import net.jonasmf.auctionengine.gamedata.PriceHouse
import net.jonasmf.auctionengine.gamedata.WorldRepository
import net.jonasmf.auctionengine.gamedata.WorldService
import net.jonasmf.auctionengine.gamedata.WorldSourceKind
import net.jonasmf.auctionengine.gamedata.ZoneLootRow
import net.jonasmf.auctionengine.gamedata.ZonePlaceRow
import net.jonasmf.auctionengine.gamedata.contributedGameVersion
import net.jonasmf.auctionengine.gamedata.localeColumn
import net.jonasmf.auctionengine.gamedata.map.GameMapCatalog
import net.jonasmf.auctionengine.gamedata.map.GameMapService
import net.jonasmf.auctionengine.gamedata.sourceLoot
import net.jonasmf.auctionengine.gamedata.with
import net.jonasmf.auctionengine.gamedata.worthByProfession
import net.jonasmf.auctionengine.generated.model.ItemSourcesDroppedByInner.SourceKind
import net.jonasmf.auctionengine.generated.model.NpcFacts
import net.jonasmf.auctionengine.generated.model.WorldProfession
import net.jonasmf.auctionengine.generated.model.WorldRoutes
import net.jonasmf.auctionengine.generated.model.WorldRoutesAssumptions
import net.jonasmf.auctionengine.generated.model.WorldRoutesRoutesInner
import net.jonasmf.auctionengine.generated.model.WorldRoutesRoutesInner.Rating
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
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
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

private val NODE_PROFESSIONS = setOf(WorldProfession.HERBALISM, WorldProfession.MINING)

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

/** A source whose loot counts for the professions: its worth per loot and, for the loop, what one kill gives. */
private class MapTarget(
    val worth: TargetWorth,
    val target: RouteTarget<SourceKey>,
)

/** A map's route: its [targets] (whose figures rank it), [onTheWay] targets and the loop through the targets. */
private class MapRoute(
    val mapId: Int,
    val loop: RouteLoop<SourceKey>,
    val rows: Map<SourceKey, List<ZonePlaceRow>>,
    val targets: Map<SourceKey, TargetWorth>,
    val onTheWay: Map<SourceKey, TargetWorth>,
) {
    val figures = routeFigures(targets.values)
}

/**
 * Farming routes (issue #151): per map, the mobs and nodes whose counted loot gives the goal, rated and ranked like the
 * addon's `RouteLogic` (RouteRating.kt), with their contributed spots clustered into stops and ordered into a loop for
 * the per-hour estimate. Cached per house, goal and options.
 */
@Service
class RouteService(
    private val world: WorldService,
    private val repository: WorldRepository,
    private val itemSources: ItemSourceRepository,
    private val npcFacts: NpcFactsRepository,
    private val portraits: NpcPortraitRepository,
    private val maps: GameMapService,
    private val catalog: GameMapCatalog,
    private val clock: Clock,
    @param:Value("\${wae.world.routes-cache:PT5M}") private val cacheFor: Duration,
) {
    private val cache = ConcurrentHashMap<RouteKey, Pair<Instant, WorldRoutes>>()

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
        val now = clock.instant()
        cache[key]?.takeIf { it.first.plus(cacheFor).isAfter(now) }?.let { return it.second }
        cache.entries.removeIf { !it.value.first.plus(cacheFor).isAfter(now) }
        return compute(gameVersion, key).also { cache[key] = now to it }
    }

    private fun compute(
        gameVersion: String,
        key: RouteKey,
    ): WorldRoutes {
        val mapIds =
            when {
                key.mapId != null -> listOf(key.mapId)
                key.itemId != null -> itemMaps(key)
                else -> repository.placesPerMap(key.gameVersionId).keys.toList()
            }
        val tables = catalog.tables(contributedGameVersion(gameVersion))
        val routes =
            mapIds.mapNotNull { mapId ->
                val yards = tables?.mainAssignment(mapId)?.let { (it.maxY - it.minY) / (it.uiMax.first - it.uiMin.first) to (it.maxX - it.minX) / (it.uiMax.second - it.uiMin.second) }
                mapRoute(key, mapId, yards ?: (FALLBACK_WIDTH_YARDS to FALLBACK_WIDTH_YARDS / (tables?.shape(mapId) ?: FALLBACK_SHAPE)))
            }
        val rated = rankRoutes(routes) { it.figures }
        val names = maps.maps(gameVersion, rated.map { it.first.mapId }, key.locale).associate { it.id to it.name }
        val npcIds = rated.flatMap { (route) -> (route.targets.keys + route.onTheWay.keys).filter { it.first == WorldSourceKind.NPC }.map { it.second } }
        val portraitUrls = portraits.urls(key.gameVersionId, npcIds)
        return WorldRoutes(
            goal = if (key.itemId == null) WorldRoutes.Goal.GOLD else WorldRoutes.Goal.ITEM,
            professions = key.professions,
            assumptions = WorldRoutesAssumptions(PACE.respawnSeconds, PACE.speedYardsPerSecond, SECONDS_PER_KILL, SECONDS_PER_GATHER),
            routes = rated.map { (route, rating) -> route.toModel(rating, names[route.mapId] ?: route.mapId.toString(), portraitUrls, key.itemId != null) },
            itemId = key.itemId,
        )
    }

    /** Maps with places of the sources that dropped the item. */
    private fun itemMaps(key: RouteKey): List<Int> {
        val sources = itemSources.droppedBy(ItemSourceQuery(key.itemId!!, key.gameVersionId, key.locale))
        val (objects, npcs) = sources.partition { it.sourceKind == SourceKind.OBJECT }
        return itemSources.places(key.gameVersionId, npcs.map { it.sourceId }.toSet(), objects.map { it.sourceId }.toSet()).map { it.mapId }.distinct()
    }

    /**
     * The route on [mapId] ([yards]: the map's width and height): gold takes every counting target, an item the targets
     * that give it, with the map's targets of the other type (mob or node) on the way. Null without targets, when most
     * are out of level range, or when the targets are worth nothing.
     */
    private fun mapRoute(
        key: RouteKey,
        mapId: Int,
        yards: Pair<Double, Double>,
    ): MapRoute? {
        val rows = repository.zonePlaces(key.gameVersionId, mapId).filter { it.kills > 0 }.groupBy { it.kind to it.refId }
        if (rows.isEmpty()) return null
        val loot = repository.zoneLoot(key.gameVersionId, mapId, key.house).groupBy { it.kind to it.refId }
        val facts = npcFacts.facts(key.gameVersionId, rows.keys.filter { it.first == WorldSourceKind.NPC }.map { it.second })
        val counting = rows.mapNotNull { (source, spots) -> target(key, source, spots.first(), loot[source].orEmpty(), facts[source.second]) }
        val inLevel = { it: MapTarget -> key.level == null || facts[it.target.key.second].inRange(key.level) }
        val (inRange, outOfRange) = counting.filter { key.itemId == null || it.worth.wantedPerLoot > 0 }.partition(inLevel)
        if (inRange.isEmpty() || outOfRange.size > inRange.size || (key.itemId == null && inRange.all { it.worth.perLoot <= 0 })) return null
        val types = inRange.map { it.target.key.first }.toSet()
        val onTheWay = if (key.itemId == null) emptyList() else counting.filter { it.target.key.first !in types && inLevel(it) }
        val spots = inRange.map { it.target }.flatMap { target -> rows.getValue(target.key).map { RouteSpot(target, it.x * yards.first, it.y * yards.second) } }
        val loop = PACE.bestLoop(clusterStops(spots, STOP_RADIUS_YARDS))
        val byKey = { targets: List<MapTarget> -> targets.associate { it.target.key to it.worth } }
        return MapRoute(mapId, loop.copy(stops = loop.stops.map { it.copy(x = it.x / yards.first, y = it.y / yards.second) }), rows, byKey(inRange), byKey(onTheWay))
    }

    /**
     * The source as a target when its loot counts for the professions (`RouteLogic.SourceCounts`: a herb or ore node
     * needs its profession). Kill loot always counts, gathering with its profession, pockets with Pickpocket.
     */
    private fun target(
        key: RouteKey,
        source: SourceKey,
        row: ZonePlaceRow,
        loot: List<ZoneLootRow>,
        facts: NpcFacts?,
    ): MapTarget? {
        val needs = loot.filter { it.sourceKind == source.first.lootKinds.first() }.mapNotNull { it.item.profession }.filter { it in NODE_PROFESSIONS }
        if (source.first == WorldSourceKind.OBJECT && needs.isNotEmpty() && needs.none { it in key.professions }) return null
        val gathers = loot.any { it.sourceKind == "gather" && it.item.profession in key.professions }
        val pickpockets = WorldProfession.PICKPOCKET in key.professions
        val parts =
            listOfNotNull(
                source.first.lootKinds.first() to row.kills,
                ("gather" to row.gatherKills).takeIf { gathers },
                ("pickpocket" to row.pickpockets).takeIf { pickpockets },
            ).filter { it.second > 0 }
        val (wanted, share) = key.itemId?.let { wanted(it, key.professions, parts, loot) } ?: (0.0 to 0.0)
        val worth = TargetWorth(parts.maxOf { it.second }, row.sourceLoot(loot).worthByProfession().with(key.professions), wanted, share)
        val perKill = if (key.itemId == null) worth.perLoot.toDouble() else wanted
        return MapTarget(worth, RouteTarget(source, perKill, SECONDS_PER_KILL + if (gathers) SECONDS_PER_GATHER else 0, facts?.seenAtOnce))
    }

    /**
     * `RouteLogic.WantedPerLoot` over the counting [parts] (loot kind and loots): the item's amount per loot added up, and
     * the largest share of loots that held it. Gathering counts only results of an applied profession.
     */
    private fun wanted(
        itemId: Int,
        professions: List<WorldProfession>,
        parts: List<Pair<String, Int>>,
        loot: List<ZoneLootRow>,
    ): Pair<Double, Double> {
        val perPart =
            parts.map { (kind, opened) ->
                val items = loot.filter { it.sourceKind == kind && it.itemId == itemId && (kind != "gather" || it.item.profession in professions) }
                items.sumOf { it.item.amount }.toDouble() / opened to items.sumOf { it.held }.toDouble() / opened
            }
        return perPart.sumOf { it.first } to (perPart.maxOfOrNull { it.second } ?: 0.0)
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
    item: Boolean,
): WorldRoutesRoutesInner {
    val places = targets.keys.flatMap { rows.getValue(it) }
    val name = { source: SourceKey -> rows.getValue(source).first().name }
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
            onTheWay.map { (source, worth) ->
                WorldRoutesRoutesInnerOnTheWayInner(
                    kind = WorldRoutesRoutesInnerOnTheWayInner.Kind.forValue(source.first.place),
                    refId = source.second,
                    perLoot = worth.perLoot,
                    loots = worth.loots,
                    spots = rows.getValue(source).map { WorldRoutesRoutesInnerOnTheWayInnerSpotsInner(it.x, it.y) },
                    name = name(source),
                    portraitUrl = portrait(source),
                )
            }.sortedByDescending { it.perLoot },
        dataBuild = targets.keys.mapNotNull { rows.getValue(it).first().dataBuild }.maxByOrNull { it.scope.ordinal },
    )
}
