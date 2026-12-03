package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.generated.model.WorldSourceDropsInnerItemsInner.ValueKind
import net.jonasmf.auctionengine.generated.model.LootWorth
import net.jonasmf.auctionengine.generated.model.WorldProfession
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class WorldValueTest {
    @Test
    fun `an item that sells daily counts at its usual price after the 5 percent cut`() {
        assertThat(ItemPrice(vendor = 10, usual = 1000, soldPerDay = 1.0).value()).isEqualTo(ItemValue(950.0, ValueKind.AUCTION))
    }

    @Test
    fun `the vendor price wins when it beats the auction price after the cut`() {
        assertThat(ItemPrice(vendor = 960, usual = 1000, soldPerDay = 5.0).value()).isEqualTo(ItemValue(960.0, ValueKind.VENDOR))
    }

    @Test
    fun `an item that sells less than daily, or has no turnover, counts at its vendor price`() {
        assertThat(ItemPrice(vendor = 10, usual = 1000, soldPerDay = 0.9).value()).isEqualTo(ItemValue(10.0, ValueKind.VENDOR))
        assertThat(ItemPrice(vendor = 10, usual = 1000, soldPerDay = null).value()).isEqualTo(ItemValue(10.0, ValueKind.VENDOR))
    }

    @Test
    fun `an item without vendor price or auction value has no value`() {
        assertThat(ItemPrice(vendor = null, usual = 1000, soldPerDay = 0.5).value()).isNull()
        assertThat(ItemPrice(vendor = null, usual = 1000, soldPerDay = 2.0).value()).isEqualTo(ItemValue(950.0, ValueKind.AUCTION))
    }

    @Test
    fun `one loot is worth coin plus items per loot, split by kind and rounded`() {
        val worth =
            lootWorth(
                opened = 4,
                coin = 101,
                items =
                    listOf(
                        LootedItem(amount = 2, price = ItemPrice(vendor = 0, usual = 1000, soldPerDay = 2.0)),
                        LootedItem(amount = 6, price = ItemPrice(vendor = 30, usual = null, soldPerDay = null)),
                        LootedItem(amount = 9, price = ItemPrice(vendor = null, usual = null, soldPerDay = null)),
                    ),
            )

        // 101 / 4 = 25.25; 2 / 4 × 950 = 475; 6 / 4 × 30 = 45; the unpriced item adds nothing.
        assertThat(worth).isEqualTo(LootWorth(coin = 25, vendor = 45, auction = 475, total = 545))
    }

    @Test
    fun `gathering counts per kill of the gatherers, and nothing when they killed nothing`() {
        val hides = listOf(LootedItem(amount = 2, price = ItemPrice(vendor = 30, usual = null, soldPerDay = null), profession = WorldProfession.SKINNING))
        val loot = SourceLoot(opened = 8, coin = null, main = emptyList(), gather = hides, gatherKills = 4)

        assertThat(loot.worthByProfession().skinning).isEqualTo(15)
        assertThat(loot.copy(gatherKills = 0).worthByProfession().skinning).isZero()
    }
}
