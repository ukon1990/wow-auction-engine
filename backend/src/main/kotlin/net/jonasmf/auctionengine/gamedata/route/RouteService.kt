package net.jonasmf.auctionengine.gamedata.route

import net.jonasmf.auctionengine.addon.MIN_CURRENT_SAMPLE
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
private const val MAX_ROUTES = 10

/** A route at least this share of the best route's per hour (with enough loots) is good, as in the addon. */
private const val GOOD_SHARE = 0.75

private val GATHERING = setOf(WorldProfession.SKINNING, WorldProfession.HERBALISM, WorldProfession.MINING)
private val NODE_PROFESSIONS = setOf(WorldProfession.HERBALISM, WorldProfession.MINING)
private val RATING_ORDER = listOf(Rating.GOOD, Rating.OK, Rating.FEW_LOOTS)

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

/** A map's best loop with what the response needs about its targets. */
private class MapRoute(
    val mapId: Int,
    val loop: RouteLoop<SourceKey>,
    val rows: Map<SourceKey, List<ZonePlaceRow>>,
) {
    val targets = loop.stops.flatMap { it.kills.keys }.map { it.key }.toSet()
    val loots = targets.sumOf { rows.getValue(it).first().kills }
}

/**
 * Farming routes (issue #151): per map, the mobs and nodes whose counted loot gives the goal, their contributed spots
 * clustered into stops and ordered into a loop, ranked by per hour. Cached per house, goal and options.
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
        val best = routes.filter { it.loots >= MIN_CURRENT_SAMPLE }.maxOfOrNull { it.loop.perHour } ?: 0.0
        val rated = routes.map { it to rating(it, best) }.sortedWith(compareBy({ RATING_ORDER.indexOf(it.second) }, { -it.first.loop.perHour })).take(MAX_ROUTES)
        val names = maps.maps(gameVersion, rated.map { it.first.mapId }, key.locale).associate { it.id to it.name }
        val npcIds = rated.flatMap { (route) -> route.targets.filter { it.first == WorldSourceKind.NPC }.map { it.second } }
        val portraitUrls = portraits.urls(key.gameVersionId, npcIds)
        return WorldRoutes(
            goal = if (key.itemId == null) WorldRoutes.Goal.GOLD else WorldRoutes.Goal.ITEM,
            professions = key.professions,
            assumptions = WorldRoutesAssumptions(PACE.respawnSeconds, PACE.speedYardsPerSecond, SECONDS_PER_KILL, SECONDS_PER_GATHER),
            routes = rated.map { (route, rating) -> route.toModel(rating, names[route.mapId] ?: route.mapId.toString(), portraitUrls) },
            itemId = key.itemId,
        )
    }

    /** Maps with places of the sources that dropped the item. */
    private fun itemMaps(key: RouteKey): List<Int> {
        val sources = itemSources.droppedBy(ItemSourceQuery(key.itemId!!, key.gameVersionId, key.locale))
        val (objects, npcs) = sources.partition { it.sourceKind == SourceKind.OBJECT }
        return itemSources.places(key.gameVersionId, npcs.map { it.sourceId }.toSet(), objects.map { it.sourceId }.toSet()).map { it.mapId }.distinct()
    }

    /** The best loop on [mapId] ([yards]: the map's width and height), null without targets or when most are out of level range. */
    private fun mapRoute(
        key: RouteKey,
        mapId: Int,
        yards: Pair<Double, Double>,
    ): MapRoute? {
        val rows = repository.zonePlaces(key.gameVersionId, mapId).filter { it.kills > 0 }.groupBy { it.kind to it.refId }
        if (rows.isEmpty()) return null
        val loot = repository.zoneLoot(key.gameVersionId, mapId, key.house).groupBy { it.kind to it.refId }
        val facts = npcFacts.facts(key.gameVersionId, rows.keys.filter { it.first == WorldSourceKind.NPC }.map { it.second })
        val targets = rows.mapNotNull { (source, spots) -> target(key, source, spots.first(), loot[source].orEmpty(), facts[source.second]) }
        val (inRange, outOfRange) = targets.partition { key.level == null || facts[it.key.second].inRange(key.level) }
        if (inRange.isEmpty() || outOfRange.size > inRange.size) return null
        val spots = inRange.flatMap { target -> rows.getValue(target.key).map { RouteSpot(target, it.x * yards.first, it.y * yards.second) } }
        val loop = PACE.bestLoop(clusterStops(spots, STOP_RADIUS_YARDS))
        return MapRoute(mapId, loop.copy(stops = loop.stops.map { it.copy(x = it.x / yards.first, y = it.y / yards.second) }), rows)
    }

    /** The source as a target when its counted loot gives the goal; a herb or ore node needs its profession. */
    private fun target(
        key: RouteKey,
        source: SourceKey,
        row: ZonePlaceRow,
        loot: List<ZoneLootRow>,
        facts: NpcFacts?,
    ): RouteTarget<SourceKey>? {
        val main = loot.filter { it.sourceKind == source.first.lootKinds.first() }
        val needs = main.mapNotNull { it.item.profession }.filter { it in NODE_PROFESSIONS }
        if (source.first == WorldSourceKind.OBJECT && needs.isNotEmpty() && needs.none { it in key.professions }) return null
        val (perKill, gathered) =
            if (key.itemId == null) {
                val split = row.sourceLoot(loot).worthByProfession()
                split.with(key.professions).toDouble() to (split.with(key.professions intersect GATHERING) > split.base)
            } else {
                itemPerKill(key, row, loot)
            }
        if (perKill <= 0) return null
        return RouteTarget(source, perKill, SECONDS_PER_KILL + if (gathered) SECONDS_PER_GATHER else 0, facts?.seenAtOnce)
    }

    /** The item's amount per kill, plus per gatherer's kill of an applied profession and per pickpocket; whether gathering adds any. */
    private fun itemPerKill(
        key: RouteKey,
        row: ZonePlaceRow,
        loot: List<ZoneLootRow>,
    ): Pair<Double, Boolean> {
        val amount = { kind: String, opened: Int, counts: (ZoneLootRow) -> Boolean ->
            if (opened <= 0) 0.0 else loot.filter { it.sourceKind == kind && it.itemId == key.itemId && counts(it) }.sumOf { it.item.amount }.toDouble() / opened
        }
        val gather = amount("gather", row.gatherKills) { it.item.profession in key.professions }
        val pickpocket = if (WorldProfession.PICKPOCKET in key.professions) amount("pickpocket", row.pickpockets) { true } else 0.0
        return amount(row.kind.lootKinds.first(), row.kills) { true } + gather + pickpocket to (gather > 0)
    }

    private fun rating(
        route: MapRoute,
        best: Double,
    ) = when {
        route.loots < MIN_CURRENT_SAMPLE -> Rating.FEW_LOOTS
        route.loop.perHour >= best * GOOD_SHARE -> Rating.GOOD
        else -> Rating.OK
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
): WorldRoutesRoutesInner {
    val places = targets.flatMap { rows.getValue(it) }
    return WorldRoutesRoutesInner(
        mapId = mapId,
        mapName = mapName,
        perHour = loop.perHour,
        perLap = loop.perLap,
        lapSeconds = loop.lapSeconds.roundToInt(),
        kills = loop.stops.sumOf { stop -> stop.kills.values.sum() },
        loots = loots,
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
                            val (kind, refId) = target.key
                            WorldRoutesRoutesInnerStopsInnerTargetsInner(
                                kind = WorldRoutesRoutesInnerStopsInnerTargetsInner.Kind.forValue(kind.place),
                                refId = refId,
                                kills = kills,
                                perKill = target.perKill,
                                name = rows.getValue(target.key).first().name,
                                portraitUrl = portraitUrls[refId].takeIf { kind == WorldSourceKind.NPC },
                            )
                        },
                )
            },
        dataBuild = targets.mapNotNull { rows.getValue(it).first().dataBuild }.maxByOrNull { it.scope.ordinal },
    )
}
