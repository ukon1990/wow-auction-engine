package net.jonasmf.auctionengine.gamedata.route

import net.jonasmf.auctionengine.gamedata.ItemPrice
import net.jonasmf.auctionengine.gamedata.LootedItem
import net.jonasmf.auctionengine.gamedata.WorldSourceKind
import net.jonasmf.auctionengine.gamedata.ZoneLootRow
import net.jonasmf.auctionengine.generated.model.WorldProfession
import net.jonasmf.auctionengine.generated.model.WorldProfession.ENCHANTING
import net.jonasmf.auctionengine.generated.model.WorldProfession.HERBALISM
import net.jonasmf.auctionengine.generated.model.WorldProfession.MINING
import net.jonasmf.auctionengine.generated.model.WorldProfession.PICKPOCKET
import net.jonasmf.auctionengine.generated.model.WorldProfession.SKINNING
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test

private const val LEATHER = 1
private const val ORE = 2
private const val ELEMENTAL = 3
private const val HERB = 4
private const val CLOTH = 5

class RouteTargetsTest {
    private fun item(
        itemId: Int,
        held: Int,
        amount: Int,
        vendor: Long,
        profession: WorldProfession? = null,
        disenchant: Long? = null,
    ) = ZoneLootRow(WorldSourceKind.NPC, 1, "", itemId, LootedItem(amount, ItemPrice(vendor, null, null, disenchant), profession), held)

    private fun tally(
        kind: String,
        opened: Int,
        vararg items: ZoneLootRow,
        coin: Long? = null,
    ) = SourceTally(kind, opened, coin, items.toList())

    @Test
    fun `gathering is worth its loot over the gathers done, and loots are the most of any counting tally`() {
        val worth = targetWorth(listOf(tally("kill", 20), tally("gather", 10, item(LEATHER, 10, 100, 30, SKINNING))), listOf(SKINNING), LEATHER)!!

        assertThat(worth.perLoot).isEqualTo(300)
        assertThat(worth.loots).isEqualTo(20)
        assertThat(worth.wantedPerLoot).isEqualTo(10.0)
        assertThat(worth.share).isEqualTo(1.0)
        assertThat(worth.kinds).containsExactlyInAnyOrder("kill", "gather")
    }

    @Test
    fun `a corpse is gathered by the profession most loots held, and then all its loot counts`() {
        val mostlyLeather =
            tally("gather", 10, item(LEATHER, 8, 8, 10, SKINNING), item(ORE, 2, 2, 100, MINING), item(ELEMENTAL, 5, 5, 20))

        assertThat(gatheringProfession(mostlyLeather.items)).isEqualTo(SKINNING)
        // (80 + 200 + 100) / 10 for a skinner; nothing for a miner who does not skin.
        assertThat(targetWorth(listOf(mostlyLeather), listOf(SKINNING), ORE)!!.let { it.perLoot to it.wantedPerLoot }).isEqualTo(38L to 0.2)
        assertThat(targetWorth(listOf(mostlyLeather), listOf(MINING), null)).isNull()
        assertThat(targetWorth(listOf(tally("kill", 4), mostlyLeather), listOf(MINING), null)!!.kinds).containsExactly("kill")
    }

    @Test
    fun `a node needs its profession, a chest without gathering materials counts for everyone`() {
        val chest = tally("object", 4, item(CLOTH, 4, 8, 10), coin = 400)
        val vein = tally("object", 4, item(ORE, 4, 4, 100, MINING), item(HERB, 1, 1, 10, HERBALISM))

        assertThat(targetWorth(listOf(chest), emptyList(), null)!!.perLoot).isEqualTo(120)
        assertThat(targetWorth(listOf(vein), listOf(HERBALISM), null)).isNull()
        assertThat(targetWorth(listOf(vein), listOf(MINING), null)!!.perLoot).isEqualTo(103)
        // As the addon's GatheringProfession: any herb held, however few, makes the chest a herb node.
        assertThat(targetWorth(listOf(tally("object", 4, item(CLOTH, 4, 8, 10), item(HERB, 1, 1, 10, HERBALISM))), emptyList(), null)).isNull()
    }

    @Test
    fun `route worth has no disenchanting term, as the addon's SourceWorth`() {
        val gear = tally("kill", 2, item(CLOTH, 1, 1, 10, disenchant = 1000))

        assertThat(targetWorth(listOf(gear), listOf(ENCHANTING), null)!!.perLoot).isEqualTo(5)
    }

    @Test
    fun `gather-only and pocket-only targets are kept, nothing counts without its profession or opened loots`() {
        val gather = tally("gather", 5, item(LEATHER, 5, 10, 30, SKINNING))
        val pocket = tally("pickpocket", 3, coin = 30)

        assertThat(targetWorth(listOf(gather), listOf(SKINNING), null)!!.copy(drops = emptyMap())).isEqualTo(TargetWorth(5, 60, kinds = setOf("gather")))
        assertThat(targetWorth(listOf(pocket), listOf(PICKPOCKET), null)).isEqualTo(TargetWorth(3, 10, kinds = setOf("pickpocket")))
        assertThat(targetWorth(listOf(pocket), emptyList(), null)).isNull()
        assertThat(targetWorth(listOf(tally("kill", 0)), emptyList(), null)).isNull()
        assertThat(targetWorth(listOf(tally("fishing", 5)), listOf(SKINNING), null)).isNull()
    }

    @Test
    fun `the wanted item adds up amount per loot over the counting tallies, share is the largest`() {
        val worth = targetWorth(listOf(tally("kill", 10, item(LEATHER, 2, 4, 30)), tally("gather", 5, item(LEATHER, 5, 10, 30, SKINNING))), listOf(SKINNING), LEATHER)!!

        assertThat(worth.wantedPerLoot).isCloseTo(2.4, within(1e-9))
        assertThat(worth.share).isEqualTo(1.0)
    }

    @Test
    fun `drops add up amount and value per loot over the tallies, chance and way come from the largest share`() {
        val drops =
            targetWorth(
                listOf(tally("kill", 10, item(LEATHER, 2, 4, 30), item(CLOTH, 5, 5, 3)), tally("gather", 5, item(LEATHER, 5, 10, 30, SKINNING))),
                listOf(SKINNING),
                null,
            )!!.drops

        // Leather: 4/10 + 10/5 per loot, round(0.4 × 30) + round(2 × 30) copper; every gather held it.
        assertThat(drops[LEATHER]).isEqualTo(TargetDrop(2.4, 1.0, 72, "skinning"))
        assertThat(drops[CLOTH]).isEqualTo(TargetDrop(0.5, 0.5, 2, "kill"))
        assertThat(targetWorth(listOf(tally("object", 4, item(CLOTH, 1, 2, 10))), emptyList(), null)!!.drops[CLOTH]!!.way).isEqualTo("chest")
    }
}
