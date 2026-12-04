package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.generated.model.WorldProfession
import net.jonasmf.auctionengine.generated.model.WorthByProfession
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val POTION = ItemPrice(vendor = 0, usual = 1000, soldPerDay = 2.0)
private val HIDE = ItemPrice(vendor = 30, usual = null, soldPerDay = null)

private fun row(
    sourceKind: String,
    itemId: Int,
    amount: Int,
    price: ItemPrice,
    profession: WorldProfession? = null,
) = ZoneLootRow(WorldSourceKind.NPC, 1, sourceKind, itemId, LootedItem(amount, price, profession), amount)

/** Killed 4 times for 101 coin and 2 potions; skinned by players with 2 kills for 2 hides; pickpocketed twice for 50 coin. */
private val IMP =
    DungeonMob(
        npcId = 1,
        runs = 2,
        seen = 6,
        looted = 4,
        tally = MobTally(kills = 4, coin = 101, gatherKills = 2, pickpockets = 2, pickpocketCoin = 50),
        items = listOf(row("kill", 10, 2, POTION), row("gather", 20, 2, HIDE, WorldProfession.SKINNING)),
    )

class DungeonValueTest {
    @Test
    fun `value per run is looted per run times each part per kill`() {
        // Per kill: 25 coin + 475 potions; skinning 2 hides × 30 / 2 kills → 30; pickpocket 50 / 2 → 25. Looted 2 a run.
        assertThat(worthPerRun(listOf(IMP))).isEqualTo(WorthByProfession(base = 1000, skinning = 60, herbalism = 0, mining = 0, enchanting = 0, pickpocket = 50))
        assertThat(worthPerRun(listOf(IMP)).with(listOf(WorldProfession.PICKPOCKET))).isEqualTo(1050)
    }

    @Test
    fun `mobs without kills add nothing to the value but count as met`() {
        val boss = DungeonMob(npcId = 2, runs = 2, seen = 0, looted = 2, tally = null)

        assertThat(worthPerRun(listOf(IMP, boss)).base).isEqualTo(1000)
        // max(6 seen, 4 looted) + max(0, 2) over 2 runs.
        assertThat(mobsPerRun(2, listOf(IMP, boss))).isEqualTo(4.0)
    }

    @Test
    fun `drops per run count gathering and pickpocketing only with their profession`() {
        assertThat(IMP.dropsPerRun(emptyList()).map { it.first.itemId to it.second }).containsExactly(10 to 1.0)
        // 2 looted a run × 2 hides / 2 gathering kills.
        assertThat(IMP.dropsPerRun(listOf(WorldProfession.SKINNING)).map { it.first.itemId to it.second }).containsExactly(10 to 1.0, 20 to 2.0)
    }
}
