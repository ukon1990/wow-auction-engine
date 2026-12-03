package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.gamedata.map.GameMapService
import net.jonasmf.auctionengine.generated.model.WorldAtlas
import net.jonasmf.auctionengine.generated.model.WorldPlace
import net.jonasmf.auctionengine.generated.model.WorldSearch
import net.jonasmf.auctionengine.generated.model.WorldSearchNpcsInner
import net.jonasmf.auctionengine.generated.model.WorldSearchObjectsInner
import net.jonasmf.auctionengine.generated.model.WorldSource
import net.jonasmf.auctionengine.generated.model.WorldSourceDropsInner
import net.jonasmf.auctionengine.generated.model.WorldSourceDropsInnerItemsInner
import net.jonasmf.auctionengine.generated.model.WorldZone
import net.jonasmf.auctionengine.generated.model.WorldZonePlaces
import net.jonasmf.auctionengine.media.repository.NpcPortraitRepository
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

/** The world as players' Tradewright data shows it: zones, the NPCs and objects on them, and what they drop. Public. */
@Service
class WorldService(
    private val repository: WorldRepository,
    private val npcFacts: NpcFactsRepository,
    private val portraits: NpcPortraitRepository,
    private val maps: GameMapService,
    private val realms: RealmCatalogJdbcRepository,
    private val clock: Clock,
    @param:Value("\${wae.world.zones-cache:PT5M}") private val zonesCache: Duration,
) {
    /** Places per map and game version, kept for [zonesCache]: zones and every search keystroke read them. */
    private val placeCounts = ConcurrentHashMap<Int, Pair<Instant, Map<Int, Int>>>()

    private fun placesPerMap(gameVersionId: Int): Map<Int, Int> {
        val now = clock.instant()
        placeCounts[gameVersionId]?.takeIf { it.first.plus(zonesCache).isAfter(now) }?.let { return it.second }
        return repository.placesPerMap(gameVersionId).also { placeCounts[gameVersionId] = now to it }
    }

    /** Maps with places and their parents; a map the game's tables do not know keeps its id as name. */
    fun zones(
        gameVersion: String,
        locale: String?,
    ): List<WorldZone> {
        val places = placesPerMap(contributedGameVersion(gameVersion).id)
        val known =
            maps.maps(gameVersion, places.keys.toList(), locale).map {
                WorldZone(it.id, it.name, WorldZone.Type.forValue(it.type.value), places[it.id] ?: 0, it.hasPicture, it.parentId)
            }
        val unknown = places.keys - known.map { it.mapId }.toSet()
        return known + unknown.map { WorldZone(it, it.toString(), WorldZone.Type.ORPHAN, places.getValue(it), false) }
    }

    /** The maps of the World page's flat map, see [GameMapService.atlas]. */
    fun atlas(
        gameVersion: String,
        locale: String?,
    ): WorldAtlas = maps.atlas(gameVersion, placesPerMap(contributedGameVersion(gameVersion).id), locale)

    /**
     * Every place on the map; valued on [region]/[realmSlug] when given. Values count the main loot only: kills for
     * NPCs (not pickpocketing or skinning) and opening for objects.
     */
    fun zonePlaces(
        gameVersion: String,
        mapId: Int,
        region: String?,
        realmSlug: String?,
    ): WorldZonePlaces {
        val version = contributedGameVersion(gameVersion)
        val totals = repository.zoneTotals(version.id, mapId)
        val rows = repository.zonePlaces(version.id, mapId)
        val loot =
            priceHouse(version, region, realmSlug)
                ?.let { house -> repository.zoneLoot(version.id, mapId, house).groupBy({ it.kind to it.refId }, { it.item }) }
        val worth =
            loot?.let {
                rows.filter { it.kills > 0 }.associate { (it.kind to it.refId) to lootWorth(it.kills, it.coin, loot[it.kind to it.refId].orEmpty()) }
            }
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
                    facts = if (it.kind == WorldSourceKind.NPC) facts[it.refId] else null,
                )
            }
        return WorldZonePlaces(mapId, totals.players, totals.kills, totals.nodeLoots, places, valuePerKill)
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
    ): WorldSource {
        val version = contributedGameVersion(gameVersion)
        val query = WorldSourceQuery(kind, id, version.id, localeColumn(locale), priceHouse(version, region, realmSlug))
        val header = repository.header(query)
        if (header.players == 0) throw ResponseStatusException(HttpStatus.NOT_FOUND, "Nothing contributed")
        val items = repository.lootItems(query).groupBy { it.sourceKind }
        val drops =
            repository.lootTotals(query).sortedBy { kind.lootKinds.indexOf(it.sourceKind) }.map { total ->
                val looted = items[total.sourceKind].orEmpty()
                WorldSourceDropsInner(
                    sourceKind = WorldSourceDropsInner.SourceKind.forValue(total.sourceKind),
                    opened = total.opened,
                    items = looted.map { it.toDropItem(priced = query.house != null) },
                    coin = total.coin,
                    valuePerLoot = query.house?.let { lootWorth(total.opened, total.coin, looted.map { LootedItem(it.amount, it.price) }) },
                )
            }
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
        )
    }

    /** The house of [realmSlug] when it exists and belongs to [version]; prices are left out otherwise. */
    private fun priceHouse(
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
