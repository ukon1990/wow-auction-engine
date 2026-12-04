package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.generated.model.WorldProfession
import net.jonasmf.auctionengine.generated.model.WorthByProfession

// What a dungeon run is worth (#152, docs/game-maps.md "Dungeons"): its mobs' value per kill as on the World page,
// times how many of each are met per run: players cannot loot every mob, so the drop rates of the looted ones are
// applied to all observed.

/** An NPC's kills (with coin), the kills of players who gathered from the corpse, and its pickpockets (with coin). */
data class MobTally(
    val kills: Int,
    val coin: Long?,
    val gatherKills: Int,
    val pickpockets: Int,
    val pickpocketCoin: Long?,
)

/** A dungeon's mob: [seen] and [looted] over the dungeon's [runs]; its [tally] and counted loot [items] over all its kills. */
data class DungeonMob(
    val npcId: Int,
    val runs: Int,
    val seen: Int,
    val looted: Int,
    val tally: MobTally?,
    val items: List<ZoneLootRow> = emptyList(),
) {
    val lootedPerRun get() = looted.toDouble() / runs.coerceAtLeast(1)

    /** Met per run: the larger of seen and looted, as retail hides creatures in dungeons. */
    val observedPerRun get() = maxOf(seen, looted).toDouble() / runs.coerceAtLeast(1)

    /** Value per kill by profession ([SourceLoot.worthByProfession]); null without kills. */
    val worthPerKill: WorthByProfession? by lazy {
        tally?.takeIf { it.kills > 0 }?.let { tally ->
            val byKind = items.groupBy({ it.sourceKind }, { it.item })
            SourceLoot(
                opened = tally.kills,
                coin = tally.coin,
                main = byKind["kill"].orEmpty(),
                pickpocket = if (tally.pickpockets > 0) lootWorth(tally.pickpockets, tally.pickpocketCoin, byKind["pickpocket"].orEmpty()) else null,
                gather = byKind["gather"].orEmpty(),
                gatherKills = tally.gatherKills,
            ).worthByProfession()
        }
    }

    /**
     * Each counted item with its amount per run: observed per run × amount per loot of its way (kill; gathering per
     * gathering kill with the item's profession; pickpocketing with Pickpocket).
     */
    fun dropsPerRun(professions: Collection<WorldProfession>): List<Pair<ZoneLootRow, Double>> =
        items.mapNotNull { row ->
            val loots =
                when (row.sourceKind) {
                    "kill" -> tally?.kills
                    "gather" -> tally?.gatherKills?.takeIf { row.item.profession in professions }
                    "pickpocket" -> tally?.pickpockets?.takeIf { WorldProfession.PICKPOCKET in professions }
                    else -> null
                }
            loots?.takeIf { it > 0 }?.let { row to observedPerRun * row.item.amount / it }
        }
}

/** Mobs met per run ([DungeonMob.observedPerRun]). */
fun mobsPerRun(mobs: List<DungeonMob>): Double = mobs.sumOf { it.observedPerRun }

/** Value per run part by part: Σ observed per run × the part per kill; mobs without kills add nothing. */
fun worthPerRun(mobs: List<DungeonMob>): WorthByProfession {
    fun part(of: (WorthByProfession) -> Long) = round(mobs.sumOf { mob -> mob.worthPerKill?.let { mob.observedPerRun * of(it) } ?: 0.0 })
    return WorthByProfession(part { it.base }, part { it.skinning }, part { it.herbalism }, part { it.mining }, part { it.enchanting }, part { it.pickpocket })
}
