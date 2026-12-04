package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.gamedata.route.RouteRepository
import net.jonasmf.auctionengine.generated.model.NpcFacts
import net.jonasmf.auctionengine.generated.model.WorldDungeon
import net.jonasmf.auctionengine.generated.model.WorldDungeonDetail
import net.jonasmf.auctionengine.generated.model.WorldDungeonDetailDropsInner
import net.jonasmf.auctionengine.generated.model.WorldDungeonDetailMobsInner
import net.jonasmf.auctionengine.generated.model.WorldDungeons
import net.jonasmf.auctionengine.generated.model.WorldProfession
import net.jonasmf.auctionengine.media.repository.NpcPortraitRepository
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException

private const val MAX_DROPS = 200

/** One dungeon's runs and mobs with the facts of its NPCs. */
private class LoadedDungeon(
    val run: DungeonRunRow,
    val names: Map<Int, String?>,
    val mobs: List<DungeonMob>,
    val facts: Map<Int, NpcFacts>,
)

/** Dungeons from players' Tradewright runs (#152): value per run, mobs and the combined drop table. Public. */
@Service
class DungeonService(
    private val world: WorldService,
    private val repository: DungeonRepository,
    private val npcFacts: NpcFactsRepository,
    private val portraits: NpcPortraitRepository,
    private val items: RouteRepository,
) {
    fun dungeons(
        gameVersion: String,
        region: String?,
        realmSlug: String?,
        requested: List<WorldProfession>?,
        subject: String?,
    ): WorldDungeons {
        val version = contributedGameVersion(gameVersion)
        val applied = world.professions(version, requested, subject)
        val house = world.priceHouse(version, region, realmSlug)
        val dungeons = load(version.id, null, house).map { it.toModel(applied, house != null) }
        return WorldDungeons(
            applied,
            dungeons.sortedWith(compareByDescending<WorldDungeon> { it.valuePerRun ?: -1L }.thenByDescending { it.runs }.thenBy { it.instanceId }),
        )
    }

    fun dungeon(
        gameVersion: String,
        instanceId: Int,
        locale: String?,
        region: String?,
        realmSlug: String?,
        requested: List<WorldProfession>?,
        subject: String?,
    ): WorldDungeonDetail {
        val version = contributedGameVersion(gameVersion)
        val applied = world.professions(version, requested, subject)
        val house = world.priceHouse(version, region, realmSlug)
        val dungeon = load(version.id, instanceId, house, withLoot = true).singleOrNull() ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "No runs contributed")
        val priced = house != null
        val portraitUrls = portraits.urls(version.id, dungeon.mobs.map { it.npcId })
        val mobs =
            dungeon.mobs.map { mob ->
                val perKill = mob.worthPerKill?.with(applied)?.takeIf { priced }
                WorldDungeonDetailMobsInner(
                    npcId = mob.npcId,
                    lootedPerRun = mob.lootedPerRun,
                    kills = mob.tally?.kills ?: 0,
                    name = dungeon.names[mob.npcId],
                    portraitUrl = portraitUrls[mob.npcId],
                    facts = dungeon.facts[mob.npcId],
                    seenPerRun = (mob.seen.toDouble() / dungeon.run.runs).takeIf { mob.seen > 0 },
                    valuePerKill = perKill,
                    valuePerRun = perKill?.let { round(it * mob.lootedPerRun) },
                )
            }
        val drops =
            dungeon.mobs
                .flatMap { it.dropsPerRun(applied) }
                .groupBy { (row) -> row.itemId to row.sourceKind }
                .map { (key, rows) ->
                    val perRun = rows.sumOf { it.second }
                    Triple(key, perRun, rows.first().first.item.price.value()?.copper?.takeIf { priced }?.let { round(it * perRun) })
                }.sortedWith(compareByDescending<Triple<Pair<Int, String>, Double, Long?>> { it.third ?: -1L }.thenByDescending { it.second })
                .take(MAX_DROPS)
        val names = items.items(version.id, drops.map { it.first.first }, localeColumn(locale))
        return WorldDungeonDetail(
            dungeon = dungeon.toModel(applied, priced),
            professions = applied,
            mobs = mobs.sortedWith(compareByDescending<WorldDungeonDetailMobsInner> { it.valuePerRun ?: -1L }.thenByDescending { it.lootedPerRun }),
            drops =
                drops.map { (key, perRun, value) ->
                    WorldDungeonDetailDropsInner(
                        itemId = key.first,
                        sourceKind = WorldDungeonDetailDropsInner.SourceKind.forValue(key.second),
                        perRun = perRun,
                        name = names[key.first]?.name,
                        quality = names[key.first]?.quality,
                        mediaUrl = names[key.first]?.mediaUrl,
                        valuePerRun = value,
                    )
                },
        )
    }

    /** The dungeons (or [instanceId]) with their mobs; loot only priced on [house], and read only with a house or [withLoot]. */
    private fun load(
        gameVersionId: Int,
        instanceId: Int?,
        house: PriceHouse?,
        withLoot: Boolean = house != null,
    ): List<LoadedDungeon> {
        val runs = repository.runs(gameVersionId, instanceId)
        if (runs.isEmpty()) return emptyList()
        val npcs = repository.npcs(gameVersionId, instanceId).groupBy { it.instanceId }
        val tallies = if (withLoot) repository.tallies(gameVersionId, instanceId) else emptyMap()
        val loot = if (withLoot) repository.loot(gameVersionId, instanceId, house).groupBy { it.refId } else emptyMap()
        val facts = npcFacts.facts(gameVersionId, npcs.values.flatten().map { it.npcId })
        return runs.map { run ->
            val rows = npcs[run.instanceId].orEmpty()
            LoadedDungeon(
                run,
                rows.associate { it.npcId to it.name },
                rows.map { DungeonMob(it.npcId, run.runs, it.seen, it.looted, tallies[it.npcId], loot[it.npcId].orEmpty()) },
                facts,
            )
        }
    }
}

private fun LoadedDungeon.toModel(
    applied: List<WorldProfession>,
    priced: Boolean,
): WorldDungeon {
    val worth = worthPerRun(mobs).takeIf { priced }
    val levels = mobs.mapNotNull { facts[it.npcId] }
    return WorldDungeon(
        instanceId = run.instanceId,
        runs = run.runs,
        players = run.players,
        mobsPerRun = mobsPerRun(run.runs, mobs),
        name = run.name,
        valuePerRun = worth?.with(applied),
        worthByProfession = worth,
        levelMin = levels.mapNotNull { it.levelMin }.filter { it >= 0 }.minOrNull(),
        levelMax = levels.mapNotNull { it.levelMax }.filter { it >= 0 }.maxOrNull(),
        dataBuild = run.dataBuild,
    )
}
