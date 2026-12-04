package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.gamedata.ContributionMvcTest
import net.jonasmf.auctionengine.gamedata.contribution
import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers.contains
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant

private const val MOB = 8
private const val OLD_MOB = 9
private const val ITEM = 100
private const val DUST = 10940
private const val ZONE = 10
private val OLDER = 70000 to "1.59.0"
private val CURRENT = 71139 to "1.60.1"

/** The patch rule (ContribBuildScope.kt) on drop rates, salvage yields and sale rates, and players counted as people. */
class ContribBuildScopeIntegrationTest : ContributionMvcTest() {
    @Autowired
    private lateinit var saleStats: SaleStatsService

    @AfterEach
    fun forgetLiveBuilds() = LIVE_BUILDS.clear()

    private fun build(
        epoch: Int,
        patch: Pair<Int, String>,
    ) = mapOf("epoch" to epoch, "build" to patch.first, "version" to patch.second)

    private fun kills(
        epoch: Int,
        opened: Int,
        held: Int,
        npc: Int = MOB,
    ) = mapOf(
        "epoch" to epoch,
        "sourceKind" to "kill",
        "sourceId" to npc,
        "opened" to opened,
        "items" to listOf(mapOf("itemId" to ITEM, "held" to held, "amount" to held)),
    )

    /** [MOB] and [OLD_MOB] on the zone, with [loot] counted in the [builds] of its epochs. */
    private fun mobs(
        loot: List<Any>,
        builds: List<Any>? = null,
    ): Map<String, Any> {
        val npcs = listOf(MOB, OLD_MOB).map { mapOf("npcId" to it, "places" to listOf(mapOf("mapId" to ZONE, "x" to 0.3, "y" to 0.5))) }
        return contribution("npcs" to npcs, "loot" to loot) + listOfNotNull(builds?.let { "epochBuilds" to it })
    }

    private fun source(npc: Int = MOB) = mvcGet("/api/world/retail/npc/$npc", actor = null).andExpect(status().isOk)

    private fun itemSources(itemId: Int = ITEM) = mvcGet("/api/items/$itemId/sources?gameVersion=retail", actor = null).andExpect(status().isOk)

    @Test
    fun `epoch builds are kept per collector and epoch, uploads without them still count, and re-uploads count nothing twice`() {
        val section = mobs(listOf(kills(1, opened = 5, held = 2)), listOf(build(1, OLDER)))
        upload(section)
        upload(section)
        upload(mobs(listOf(kills(1, opened = 3, held = 1))), otherUser, "other-collector")

        assertThat(jdbcTemplate.queryForList("SELECT epoch, build, version FROM contrib_epoch_build"))
            .containsExactly(mapOf("epoch" to 1, "build" to 70000, "version" to "1.59.0"))
        // The only build known, 1.59.0, is current; the other collector's kills have no build.
        source()
            .andExpect(jsonPath("$.drops[0].opened").value(8))
            .andExpect(jsonPath("$.drops[0].dataBuild.scope").value("mixed"))
            .andExpect(jsonPath("$.dataBuild.build").value("1.59.0"))
    }

    @Test
    fun `drop rates use only the current patch once it has enough kills, else every patch, and say which`() {
        upload(mobs(listOf(kills(1, opened = 30, held = 30), kills(1, opened = 10, held = 10, npc = OLD_MOB)), listOf(build(1, OLDER))))
        upload(mobs(listOf(kills(1, opened = 5, held = 1)), listOf(build(1, CURRENT))), otherUser, "other-collector")

        source()
            .andExpect(jsonPath("$.drops[0].opened").value(35))
            .andExpect(jsonPath("$.drops[0].items[0].held").value(31))
            .andExpect(jsonPath("$.dataBuild.scope").value("mixed"))
            .andExpect(jsonPath("$.dataBuild.build").value("1.60.1"))
        source(OLD_MOB)
            .andExpect(jsonPath("$.dataBuild.scope").value("olderOnly"))
            .andExpect(jsonPath("$.dataBuild.build").value("1.59.0"))

        upload(
            mobs(listOf(kills(1, opened = 5, held = 1), kills(2, opened = 20, held = 2)), listOf(build(1, CURRENT), build(2, CURRENT))),
            otherUser,
            "other-collector",
        )

        source()
            .andExpect(jsonPath("$.drops[0].opened").value(25))
            .andExpect(jsonPath("$.drops[0].items[0].held").value(3))
            .andExpect(jsonPath("$.drops[0].dataBuild.scope").value("current"))
            .andExpect(jsonPath("$.dataBuild.build").value("1.60.1"))
        itemSources()
            .andExpect(jsonPath("$.droppedBy[?(@.sourceId == $MOB)].opened", contains(25)))
            .andExpect(jsonPath("$.droppedBy[?(@.sourceId == $MOB)].held", contains(3)))
            .andExpect(jsonPath("$.droppedBy[?(@.sourceId == $MOB)].dataBuild.scope", contains("current")))
            .andExpect(jsonPath("$.droppedBy[?(@.sourceId == $OLD_MOB)].dataBuild.scope", contains("olderOnly")))
        mvcGet("/api/world/retail/zones/$ZONE/places", actor = null)
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].kills", contains(25)))
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].dataBuild.scope", contains("current")))
            .andExpect(jsonPath("$.places[?(@.refId == $OLD_MOB)].dataBuild.build", contains("1.59.0")))
    }

    @Test
    fun `salvage yields use only the current patch once it has enough casts`() {
        seedDust()
        val disenchant = { casts: Int, dust: Int ->
            mapOf("epoch" to 1, "key" to "d:0:2:A:11", "casts" to casts, "inputs" to casts, "items" to listOf(mapOf("itemId" to DUST, "amount" to dust)))
        }
        upload(contribution("yields" to listOf(disenchant(30, 60)), "epochBuilds" to listOf(build(1, OLDER))))
        upload(contribution("yields" to listOf(disenchant(5, 5)), "epochBuilds" to listOf(build(1, CURRENT))), otherUser, "other-collector")

        assertThat(salvageStat()).containsEntry("casts", 35).containsEntry("build_scope", "mixed").containsEntry("players", 2)

        upload(contribution("yields" to listOf(disenchant(25, 25)), "epochBuilds" to listOf(build(1, CURRENT))), otherUser, "other-collector")

        assertThat(salvageStat())
            .containsEntry("casts", 25)
            .containsEntry("per_input", 1.0)
            .containsEntry("build_scope", "current")
            .containsEntry("build", "1.60.1")
            .containsEntry("players", 1)
        itemSources(DUST)
            .andExpect(jsonPath("$.salvage[0].casts").value(25))
            .andExpect(jsonPath("$.salvage[0].dataBuild.scope").value("current"))
    }

    @Test
    fun `community sale rates use only sales since the current patch began once enough players posted in it`() {
        val sellers = (1..3).map { Actor(subject = "seller-$it") }
        val hourAgo = Instant.now().minusSeconds(3600).toEpochMilli()
        val tenMinutesAgo = Instant.now().minusSeconds(600).toEpochMilli()
        val sell = { seller: Actor, ts: Long, kinds: List<String> ->
            val sales = kinds.mapIndexed { seq, kind -> mapOf("ts" to ts + seq, "itemId" to ITEM, "kind" to kind, "quantity" to 1, "unitCopper" to 100) }
            upload(contribution("sales" to sales), seller, "collector-${seller.subject}", "forever")
        }
        sellers.forEach { sell(it, hourAgo, listOf("sell", "expired")) }
        upload(contribution("epochBuilds" to listOf(build(1, CURRENT))), sellers[0], "collector-seller-1", "forever")
        jdbcTemplate.update("UPDATE contrib_epoch_build SET created_at = NOW() - INTERVAL 30 MINUTE")
        saleStats.refreshAll()
        val stats = { mvcGet("/api/items/$ITEM/sale-stats?gameVersion=forever&region=eu", actor = null).andExpect(status().isOk) }

        stats()
            .andExpect(jsonPath("$.community.saleRate").value(0.5))
            .andExpect(jsonPath("$.community.dataBuild.scope").value("olderOnly"))
            .andExpect(jsonPath("$.community.dataBuild.build").doesNotExist())

        sellers.take(2).forEach { sell(it, tenMinutesAgo, listOf("sell", "sell")) }

        stats()
            .andExpect(jsonPath("$.community.saleRate").value(0.75))
            .andExpect(jsonPath("$.community.dataBuild.scope").value("mixed"))
            .andExpect(jsonPath("$.community.dataBuild.build").value("1.60.1"))

        sell(sellers[2], tenMinutesAgo, listOf("sell", "sell"))

        stats()
            .andExpect(jsonPath("$.community.saleRate").value(1.0))
            .andExpect(jsonPath("$.community.players").value(3))
            .andExpect(jsonPath("$.community.dataBuild.scope").value("current"))
    }

    @Test
    fun `builds newer than the live build, from PTR clients or bogus uploads, do not move the current patch`() {
        upload(mobs(listOf(kills(1, opened = 5, held = 1)), listOf(build(1, CURRENT))))
        upload(mobs(listOf(kills(1, opened = 5, held = 1)), listOf(build(1, Int.MAX_VALUE to "9.9.9"))), otherUser, "other-collector")
        LIVE_BUILDS[1] = CURRENT.first
        upload(mobs(listOf(kills(2, opened = 5, held = 1)), listOf(build(2, 71200 to "1.61.0"))), otherUser, "other-collector")

        // Newer than live: dropped at import, ignored when already stored.
        assertThat(jdbcTemplate.queryForList("SELECT version FROM contrib_epoch_build", String::class.java)).contains("9.9.9").doesNotContain("1.61.0")
        source()
            .andExpect(jsonPath("$.dataBuild.scope").value("mixed"))
            .andExpect(jsonPath("$.dataBuild.build").value("1.60.1"))
    }

    @Test
    fun `one account's older and newer sales are mixed, and a stored statistic is older once the patch moves on`() {
        val sales =
            listOf(3600L, 600L).mapIndexed { seq, ago ->
                mapOf("ts" to Instant.now().minusSeconds(ago).toEpochMilli() + seq, "itemId" to ITEM, "kind" to "sell", "quantity" to 1, "unitCopper" to 100)
            }
        upload(contribution("sales" to sales, "epochBuilds" to listOf(build(1, CURRENT))), gameVersion = "forever")
        jdbcTemplate.update("UPDATE contrib_epoch_build SET created_at = NOW() - INTERVAL 30 MINUTE")
        saleStats.refreshAll()
        val stats = { mvcGet("/api/items/$ITEM/sale-stats?gameVersion=forever&region=eu", actor = null).andExpect(status().isOk) }

        stats().andExpect(jsonPath("$.community.dataBuild.scope").value("mixed"))

        upload(contribution("epochBuilds" to listOf(build(1, 72000 to "1.61.0"))), otherUser, "other-collector", "forever")

        stats()
            .andExpect(jsonPath("$.community.dataBuild.scope").value("olderOnly"))
            .andExpect(jsonPath("$.community.dataBuild.build").value("1.60.1"))
    }

    @Test
    fun `players count people, not addon installs`() {
        val section = mobs(listOf(kills(1, opened = 5, held = 1)))
        upload(section, user, "install-1")
        upload(section, user, "install-2")

        mvcGet("/api/world/retail/zones/$ZONE/places", actor = null)
            .andExpect(jsonPath("$.players").value(1))
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].players", contains(1)))
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].kills", contains(10)))
        source().andExpect(jsonPath("$.players").value(1))
        itemSources()
            .andExpect(jsonPath("$.contributors").value(1))
            .andExpect(jsonPath("$.droppedBy[?(@.sourceId == $MOB)].players", contains(1)))
            .andExpect(jsonPath("$.droppedBy[?(@.sourceId == $MOB)].opened", contains(10)))
    }

    private fun salvageStat() =
        jdbcTemplate.queryForMap("SELECT * FROM contrib_salvage_stat WHERE game_version_id = 1 AND yield_key = 'd:0:2:A' AND result_item_id = $DUST")

    /** [DUST] as an enchanting material (Trade Goods 7, subclass 12), so disenchanting can give it. */
    private fun seedDust() {
        jdbcTemplate.update("INSERT INTO item_class (id) VALUES (7)")
        jdbcTemplate.update("INSERT INTO item_subclass (internal_id, class_id, subclass_id) VALUES (762, 7, 12)")
        jdbcTemplate.update(
            "INSERT INTO item (id, game_version_id, is_equippable, is_stackable, level, max_count, purchase_price, purchase_quantity, " +
                "required_level, sell_price, item_class_id, item_subclass_id) VALUES (?, 1, 0, 1, 1, 0, 0, 1, 1, 0, 7, 762)",
            DUST,
        )
    }
}
