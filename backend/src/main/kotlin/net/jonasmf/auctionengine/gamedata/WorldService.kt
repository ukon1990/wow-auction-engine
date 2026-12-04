package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.addon.AddonImportRepository
import net.jonasmf.auctionengine.addon.SaleStatsService
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.gamedata.map.GameMapService
import net.jonasmf.auctionengine.gamedata.map.MapPlaceRepository
import net.jonasmf.auctionengine.gamedata.map.total
import net.jonasmf.auctionengine.generated.model.PlaceKindCounts
import net.jonasmf.auctionengine.generated.model.WorldAtlas
import net.jonasmf.auctionengine.generated.model.WorldPlace
import net.jonasmf.auctionengine.generated.model.WorldProfession
import net.jonasmf.auctionengine.generated.model.WorldSearch
import net.jonasmf.auctionengine.generated.model.WorldSearchNpcsInner
import net.jonasmf.auctionengine.generated.model.WorldSearchObjectsInner
import net.jonasmf.auctionengine.generated.model.WorldSource
import net.jonasmf.auctionengine.generated.model.WorldSourceDropsInner
import net.jonasmf.auctionengine.generated.model.WorldSourceDropsInnerItemsInner
import net.jonasmf.auctionengine.generated.model.WorldZone
import net.jonasmf.auctionengine.generated.model.WorldZonePlaces
import net.jonasmf.auctionengine.media.repository.NpcPortraitRepository
import net.jonasmf.auctionengine.profile.repository.ProfileRepository
import net.jonasmf.auctionengine.realm.repository.RealmCatalogJdbcRepository
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

private const val MIN_SEARCH_LENGTH = 2

/**
 * Skill line ids (Blizzard profession ids of retail profiles, and the addon's profession keys on retail and Forever) of
 * the World professions; pickpocketing is a rogue's, not a profession.
 */
private val PROFESSION_SKILL_LINES =
    mapOf(393 to WorldProfession.SKINNING, 182 to WorldProfession.HERBALISM, 186 to WorldProfession.MINING, 333 to WorldProfession.ENCHANTING)

/** The world as players' Tradewright data shows it: zones, the NPCs and objects on them, and what they drop. Public. */
@Service
class WorldService(
    private val repository: WorldRepository,
    private val npcFacts: NpcFactsRepository,
    private val portraits: NpcPortraitRepository,
    private val maps: GameMapService,
    private val realms: RealmCatalogJdbcRepository,
    private val saleStats: SaleStatsService,
    private val profiles: ProfileRepository,
    private val imports: AddonImportRepository,
    private val dungeons: DungeonRepository,
    private val mapPlaces: MapPlaceRepository,
    private val itemSources: ItemSourceService,
    private val clock: Clock,
    @param:Value("\${wae.world.zones-cache:PT5M}") private val zonesCache: Duration,
) {
    /**
     * Places per map and kind per game version, and per item (and locale, which its trainers are matched in), kept for
     * [zonesCache]: zones, the atlas and every search keystroke read them.
     */
    private val placeCounts = ConcurrentHashMap<Triple<Int, Int?, String?>, Pair<Instant, Map<Int, PlaceKindCounts>>>()

    /** Of only the places of the item's NPCs and objects (as its sources' places) when [itemId] is given. */
    private fun placesByKind(
        version: GameVersion,
        itemId: Int? = null,
        locale: String? = null,
    ): Map<Int, PlaceKindCounts> {
        val now = clock.instant()
        val key = Triple(version.id, itemId, itemId?.let { localeColumn(locale) })
        placeCounts[key]?.takeIf { it.first.plus(zonesCache).isAfter(now) }?.let { return it.second }
        placeCounts.values.removeIf { !it.first.plus(zonesCache).isAfter(now) }
        val refs = itemId?.let { itemSources.placeRefs(it, version, locale) }
        return mapPlaces.placesByKind(version.id, refs).also { placeCounts[key] = now to it }
    }

    private fun placesPerMap(version: GameVersion) = placesByKind(version).mapValues { it.value.total() }

    /** Maps with places and their parents; a map the game's tables do not know keeps its id as name. */
    fun zones(
        gameVersion: String,
        locale: String?,
    ): List<WorldZone> {
        val places = placesPerMap(contributedGameVersion(gameVersion))
        val known =
            maps.maps(gameVersion, places.keys.toList(), locale).map {
                WorldZone(it.id, it.name, WorldZone.Type.forValue(it.type.value), places[it.id] ?: 0, it.hasPicture, it.parentId)
            }
        val unknown = places.keys - known.map { it.mapId }.toSet()
        return known + unknown.map { WorldZone(it, it.toString(), WorldZone.Type.ORPHAN, places.getValue(it), false) }
    }

    /** The maps of the World page's flat map, see [GameMapService.atlas]; places per kind of only [itemId]'s sources when given. */
    fun atlas(
        gameVersion: String,
        locale: String?,
        itemId: Int? = null,
    ): WorldAtlas {
        val version = contributedGameVersion(gameVersion)
        return maps.atlas(gameVersion, placesPerMap(version), locale, placesByKind(version, itemId, locale))
    }

    /**
     * Every place on the map; valued on [region]/[realmSlug] when given. `worth` counts the main loot (kills for NPCs,
     * opening for objects); `worthByProfession` adds gathering, pickpocketing and disenchanting, see [professions].
     */
    fun zonePlaces(
        gameVersion: String,
        mapId: Int,
        region: String?,
        realmSlug: String?,
        requested: List<WorldProfession>?,
        subject: String?,
    ): WorldZonePlaces {
        val version = contributedGameVersion(gameVersion)
        val applied = professions(version, requested, subject)
        val totals = repository.zoneTotals(version.id, mapId)
        val rows = repository.zonePlaces(version.id, mapId)
        val loot = priceHouse(version, region, realmSlug)?.let { house -> repository.zoneLoot(version.id, mapId, house).groupBy { it.kind to it.refId } }
        val loots = loot?.let { rows.filter { it.kills > 0 }.associate { (it.kind to it.refId) to it.sourceLoot(loot[it.kind to it.refId].orEmpty()) } }
        val worth = loots?.mapValues { lootWorth(it.value.opened, it.value.coin, it.value.main) }
        val split = loots?.mapValues { it.value.worthByProfession() }
        val mobs = rows.filter { it.kind == WorldSourceKind.NPC && it.kills > 0 }.distinctBy { it.refId }
        val valuePerKill =
            worth?.takeIf { mobs.isNotEmpty() }?.let { values ->
                round(mobs.sumOf { values.getValue(it.kind to it.refId).total.toDouble() * it.kills } / mobs.sumOf { it.kills })
            }
        val npcIds = rows.filter { it.kind == WorldSourceKind.NPC }.map { it.refId }
        val facts = npcFacts.facts(version.id, npcIds)
        val portraitUrls = portraits.urls(version.id, npcIds)
        val places =
            rows.map {
                WorldPlace(
                    kind = WorldPlace.Kind.forValue(it.kind.place),
                    refId = it.refId,
                    role = WorldPlace.Role.forValue(if (it.kind == WorldSourceKind.OBJECT) "node" else role(it.itemsSold, it.trains)),
                    x = it.x,
                    y = it.y,
                    name = it.name,
                    portraitUrl = if (it.kind == WorldSourceKind.NPC) portraitUrls[it.refId] else null,
                    itemsSold = it.itemsSold,
                    kills = it.kills,
                    itemsDropped = it.itemsDropped,
                    players = it.players,
                    valuePerLoot = worth?.get(it.kind to it.refId)?.total,
                    worth = worth?.get(it.kind to it.refId),
                    worthByProfession = split?.get(it.kind to it.refId),
                    worthWithProfessions = split?.get(it.kind to it.refId)?.with(applied),
                    facts = if (it.kind == WorldSourceKind.NPC) facts[it.refId] else null,
                    dataBuild = it.dataBuild,
                    seen = it.seen,
                )
            }
        return WorldZonePlaces(
            mapId = mapId,
            players = totals.players,
            kills = totals.kills,
            nodeLoots = totals.nodeLoots,
            professions = applied,
            places = places,
            valuePerKill = valuePerKill,
        )
    }

    /**
     * The [requested] professions; without them a signed-in caller's saved choice, else the professions of their
     * characters in their latest addon import of [version], else of their profile characters (retail only), else none.
     */
    internal fun professions(
        version: GameVersion,
        requested: List<WorldProfession>?,
        subject: String?,
    ): List<WorldProfession> {
        val applied = requested ?: subject?.let { saleStats.worldProfessions(it) ?: defaultProfessions(version, it) }.orEmpty()
        return applied.distinct().sorted()
    }

    private fun defaultProfessions(
        version: GameVersion,
        subject: String,
    ): List<WorldProfession> =
        imports.skillLineIds(subject, version.id).mapNotNull(PROFESSION_SKILL_LINES::get).ifEmpty {
            if (version == GameVersion.RETAIL) profiles.professionIds(subject).mapNotNull(PROFESSION_SKILL_LINES::get) else emptyList()
        }

    fun search(
        gameVersion: String,
        query: String,
        locale: String?,
    ): WorldSearch {
        val term = query.trim()
        if (term.length < MIN_SEARCH_LENGTH) throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Search term too short")
        val gameVersionId = contributedGameVersion(gameVersion).id
        val npcs = repository.search(gameVersionId, WorldSourceKind.NPC, term)
        val objects = repository.search(gameVersionId, WorldSourceKind.OBJECT, term)
        val portraitUrls = portraits.urls(gameVersionId, npcs.map { it.id })
        val zones = zones(gameVersion, locale)
        val mapNames = zones.associate { it.mapId to it.name }
        return WorldSearch(
            npcs =
                npcs.map {
                    WorldSearchNpcsInner(
                        npcId = it.id,
                        name = it.name,
                        role = WorldSearchNpcsInner.Role.forValue(role(it.itemsSold, it.trains)),
                        portraitUrl = portraitUrls[it.id],
                        mapId = it.mapId,
                        mapName = mapNames[it.mapId],
                    )
                },
            objects = objects.map { WorldSearchObjectsInner(it.id, it.name, it.mapId, mapNames[it.mapId]) },
            zones = zones.filter { it.places > 0 && it.name.contains(term, ignoreCase = true) }.take(SEARCH_LIMIT),
            items = repository.searchItems(gameVersionId, term, localeColumn(locale)),
            dungeons = dungeons.search(gameVersionId, term),
        )
    }

    /** An NPC or object with its loot, wares, training and places; items priced on [region]/[realmSlug] when given. */
    fun source(
        kind: WorldSourceKind,
        id: Int,
        gameVersion: String,
        locale: String?,
        region: String?,
        realmSlug: String?,
        requested: List<WorldProfession>?,
        subject: String?,
    ): WorldSource {
        val version = contributedGameVersion(gameVersion)
        val applied = professions(version, requested, subject)
        val query = WorldSourceQuery(kind, id, version.id, localeColumn(locale), priceHouse(version, region, realmSlug))
        val header = repository.header(query)
        if (header.players == 0) throw ResponseStatusException(HttpStatus.NOT_FOUND, "Nothing contributed")
        val items = repository.lootItems(query).groupBy { it.sourceKind }
        val looted = { sourceKind: String -> items[sourceKind].orEmpty().map { LootedItem(it.amount, it.price, it.profession) } }
        val totals = repository.lootTotals(query).sortedBy { kind.lootKinds.indexOf(it.sourceKind) }
        val drops =
            totals.map { total ->
                WorldSourceDropsInner(
                    sourceKind = WorldSourceDropsInner.SourceKind.forValue(total.sourceKind),
                    opened = total.opened,
                    items = items[total.sourceKind].orEmpty().map { it.toDropItem(priced = query.house != null) },
                    coin = total.coin,
                    valuePerLoot = query.house?.let { lootWorth(total.opened, total.coin, looted(total.sourceKind)) },
                    dataBuild = total.dataBuild,
                )
            }
        val pickpocket = totals.find { it.sourceKind == "pickpocket" && it.opened > 0 }?.let { lootWorth(it.opened, it.coin, looted(it.sourceKind)) }
        val split =
            totals
                .find { it.sourceKind == kind.lootKinds.first() && it.opened > 0 && query.house != null }
                ?.let { SourceLoot(it.opened, it.coin, looted(it.sourceKind), pickpocket, looted("gather"), it.gatherKills).worthByProfession() }
        val npc = kind == WorldSourceKind.NPC
        return WorldSource(
            kind = WorldSource.Kind.forValue(kind.place),
            id = id,
            players = header.players,
            drops = drops,
            sells = if (npc) repository.sells(query) else emptyList(),
            trains = if (npc) repository.trains(query) else emptyList(),
            places = repository.places(query),
            name = header.name,
            portraitUrl = if (npc) portraits.urls(version.id, listOf(id))[id] else null,
            faction = header.faction,
            facts = if (npc) npcFacts.facts(version.id, listOf(id))[id] else null,
            lastSeen = header.lastSeen,
            worthByProfession = split,
            worthWithProfessions = split?.with(applied),
            professions = applied,
            dataBuild = drops.find { it.sourceKind.value == kind.lootKinds.first() }?.dataBuild,
            dungeons = if (npc) dungeons.npcDungeons(version.id, id) else null,
        )
    }

    /** The house of [realmSlug] when it exists and belongs to [version]; prices are left out otherwise. */
    internal fun priceHouse(
        version: GameVersion,
        region: String?,
        realmSlug: String?,
    ): PriceHouse? {
        if (region == null || realmSlug == null) return null
        val parsed = runCatching { Region.fromString(region) }.getOrNull() ?: return null
        return realms
            .findRealmDetailRow(parsed, realmSlug)
            ?.takeIf { it.gameVersionId == version.id }
            ?.let { PriceHouse(it.connectedRealmId, it.commodityConnectedRealmId, parsed.name.takeIf { version == GameVersion.RETAIL }) }
    }
}

/** The place's loots per way of looting from [items]: kills (or opening), pickpocketing and gathering. */
internal fun ZonePlaceRow.sourceLoot(items: List<ZoneLootRow>): SourceLoot {
    val byKind = items.groupBy({ it.sourceKind }, { it.item })
    return SourceLoot(
        opened = kills,
        coin = coin,
        main = byKind[kind.lootKinds.first()].orEmpty(),
        pickpocket = if (pickpockets > 0) lootWorth(pickpockets, pickpocketCoin, byKind["pickpocket"].orEmpty()) else null,
        gather = byKind["gather"].orEmpty(),
        gatherKills = gatherKills,
    )
}

private fun LootItemRow.toDropItem(priced: Boolean): WorldSourceDropsInnerItemsInner {
    val value = if (priced) price.value() else null
    return WorldSourceDropsInnerItemsInner(
        itemId = itemId,
        held = held,
        amount = amount,
        name = name,
        quality = quality,
        mediaUrl = mediaUrl,
        itemClass = itemClass,
        itemSubclass = itemSubclass,
        unitPrice = if (priced) price.usual else null,
        `value` = value?.let { round(it.copper) },
        valueKind = value?.kind,
    )
}

/** Vendor if it sells anything, else trainer if it trains, else mob. */
private fun role(
    itemsSold: Int,
    trains: Boolean,
): String =
    when {
        itemsSold > 0 -> "vendor"
        trains -> "trainer"
        else -> "mob"
    }
