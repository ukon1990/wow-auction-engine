package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

private const val MONASTERY = 189
private const val DOWNS = 300
private const val IMP = 8
private const val BOSS = 9

/** Priced on Argent Dawn by [AuctionSearchTestFixtures.seedAuctionData] (1000 copper). */
private const val POTION = 19019
private const val HOUSE = "region=eu&realmSlug=argent-dawn"
private const val DUNGEONS = "/api/world/retail/dungeons"

class DungeonControllerIntegrationTest : ContributionMvcTest() {
    @Test
    fun `anyone sees dungeons valued per run, with professions`() {
        AuctionSearchTestFixtures.seedAuctionData(jdbcTemplate)
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate, soldPerDay = "1.50000000")
        upload(monastery())
        upload(contribution("dungeons" to listOf(run(DOWNS, 1, npcs = listOf(mob(BOSS, 1, 1))))), otherUser, "other-collector")

        // Imp: 25 coin + 2 potions × 950 / 4 kills → 500 a kill, pickpocket 50 / 2 → 25; seen 6 (looted 4) in 2 runs.
        mvcGet("$DUNGEONS?$HOUSE", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.dungeons[*].instanceId", contains(MONASTERY, DOWNS)))
            .andExpect(jsonPath("$.dungeons[0].name").value("Scarlet Monastery"))
            .andExpect(jsonPath("$.dungeons[0].runs").value(2))
            .andExpect(jsonPath("$.dungeons[0].players").value(1))
            .andExpect(jsonPath("$.dungeons[0].mobsPerRun").value(4.0))
            .andExpect(jsonPath("$.dungeons[0].levelMin").value(30))
            .andExpect(jsonPath("$.dungeons[0].valuePerRun").value(1500))
            .andExpect(jsonPath("$.dungeons[0].worthByProfession.pickpocket").value(75))
            .andExpect(jsonPath("$.dungeons[1].name").value(nullValue()))
            .andExpect(jsonPath("$.dungeons[1].valuePerRun").value(0))
        mvcGet("$DUNGEONS?$HOUSE&professions=pickpocket", actor = null).andExpect(jsonPath("$.dungeons[0].valuePerRun").value(1575))
        mvcGet(DUNGEONS, actor = null).andExpect(jsonPath("$.dungeons[0].valuePerRun").value(nullValue()))
    }

    @Test
    fun `a dungeon page lists its mobs and the combined drop table`() {
        AuctionSearchTestFixtures.seedAuctionData(jdbcTemplate)
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate, soldPerDay = "1.50000000")
        upload(monastery())

        mvcGet("$DUNGEONS/$MONASTERY?$HOUSE", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.dungeon.valuePerRun").value(1500))
            .andExpect(jsonPath("$.mobs[*].npcId", contains(IMP, BOSS)))
            .andExpect(jsonPath("$.mobs[0].name").value("Imp"))
            .andExpect(jsonPath("$.mobs[0].observedPerRun").value(3.0))
            .andExpect(jsonPath("$.mobs[0].lootedPerRun").value(2.0))
            .andExpect(jsonPath("$.mobs[0].kills").value(4))
            .andExpect(jsonPath("$.mobs[0].valuePerKill").value(500))
            .andExpect(jsonPath("$.mobs[0].valuePerRun").value(1500))
            .andExpect(jsonPath("$.mobs[1].name").value(nullValue()))
            .andExpect(jsonPath("$.mobs[1].observedPerRun").value(1.0))
            // 3 observed a run × 2 potions / 4 kills.
            .andExpect(jsonPath("$.drops[*].itemId", contains(POTION)))
            .andExpect(jsonPath("$.drops[0].sourceKind").value("kill"))
            .andExpect(jsonPath("$.drops[0].perRun").value(1.5))
            .andExpect(jsonPath("$.drops[0].valuePerRun").value(1425))
            .andExpect(jsonPath("$.drops[0].name").value("Healing Potion"))
        mvcGet("$DUNGEONS/$DOWNS", actor = null).andExpect(status().isNotFound)
        mvcGet("/api/world/classic/dungeons", actor = null).andExpect(status().isBadRequest)
        mvcGet("/api/world/classic/dungeons/$MONASTERY", actor = null).andExpect(status().isBadRequest)
    }

    @Test
    fun `dungeons are found by name and named on their mobs' pages`() {
        upload(monastery())

        mvcGet("/api/world/retail/search?q=scarlet", actor = null).andExpect(jsonPath("$.dungeons[*].instanceId", contains(MONASTERY)))
        mvcGet("/api/world/retail/npc/$IMP", actor = null)
            .andExpect(jsonPath("$.dungeons[*].instanceId", contains(MONASTERY)))
            .andExpect(jsonPath("$.dungeons[0].name").value("Scarlet Monastery"))
    }

    @Test
    fun `re-uploads do not double count, older backups do not lower counts and epochs add up`() {
        upload(monastery())
        upload(monastery())
        upload(contribution("dungeons" to listOf(run(MONASTERY, 1, runs = 1, npcs = listOf(mob(IMP, 1, 1))))))
        upload(contribution("dungeons" to listOf(run(MONASTERY, 2, runs = 3, npcs = listOf(mob(IMP, 0, 2))))))

        mvcGet("$DUNGEONS/$MONASTERY", actor = null)
            .andExpect(jsonPath("$.dungeon.runs").value(5))
            .andExpect(jsonPath("$.mobs[0].lootedPerRun").value(1.2))
            .andExpect(jsonPath("$.dungeon.dataBuild").value(nullValue()))
    }

    @Test
    fun `dungeons follow the patch rule of their runs`() {
        val builds = listOf(mapOf("epoch" to 1, "build" to 70000, "version" to "1.59.0"), mapOf("epoch" to 2, "build" to 71139, "version" to "1.60.1"))
        val runs = { current: Int -> listOf(run(MONASTERY, 1, runs = 10), run(MONASTERY, 2, runs = current)) }
        upload(contribution("dungeons" to runs(5), "epochBuilds" to builds))

        mvcGet("$DUNGEONS/$MONASTERY", actor = null)
            .andExpect(jsonPath("$.dungeon.runs").value(5))
            .andExpect(jsonPath("$.dungeon.dataBuild.scope").value("current"))
            .andExpect(jsonPath("$.dungeon.dataBuild.build").value("1.60.1"))
        upload(contribution("dungeons" to runs(2), "epochBuilds" to builds), otherUser, "other-collector")
        jdbcTemplate.update("DELETE FROM contrib_dungeon_run WHERE runs = 5")
        mvcGet("$DUNGEONS/$MONASTERY", actor = null)
            .andExpect(jsonPath("$.dungeon.runs").value(22))
            .andExpect(jsonPath("$.dungeon.players").value(2))
            .andExpect(jsonPath("$.dungeon.dataBuild.scope").value("mixed"))
    }

    @Test
    fun `only runs count, for mobs and players per collector and for search and NPC pages`() {
        upload(monastery())
        upload(monastery(), otherUser, "other-collector")
        jdbcTemplate.update("UPDATE contrib_dungeon_run SET runs = 0 WHERE collector_id = (SELECT MAX(id) FROM addon_collector)")

        mvcGet(DUNGEONS, actor = null)
            .andExpect(jsonPath("$.dungeons[0].players").value(1))
            .andExpect(jsonPath("$.dungeons[0].mobsPerRun").value(4.0))
        jdbcTemplate.update("UPDATE contrib_dungeon_run SET runs = 0")
        mvcGet("/api/world/retail/search?q=scarlet", actor = null).andExpect(jsonPath("$.dungeons", hasSize<Any>(0)))
        mvcGet("/api/world/retail/npc/$IMP", actor = null).andExpect(jsonPath("$.dungeons", hasSize<Any>(0)))
    }

    @Test
    fun `invalid dungeon rows are rejected`() {
        val bad =
            listOf(
                contribution("dungeons" to listOf(run(MONASTERY, 1, npcs = listOf(mob(0, 1, 1))))),
                contribution("dungeons" to listOf(run(MONASTERY, 1, runs = -1))),
                contribution("dungeons" to listOf(run(MONASTERY, 1, runs = 10_001))),
                contribution("dungeons" to listOf(run(MONASTERY, 1, runs = 0, npcs = listOf(mob(IMP, 1, 0))))),
                contribution("dungeons" to listOf(run(MONASTERY, 1, runs = 1, npcs = listOf(mob(IMP, 0, 501))))),
                contribution("instances" to listOf(mapOf("instanceId" to MONASTERY, "name" to "x".repeat(129)))),
            )
        mvcPost(
            "/api/profile/addon-imports",
            mapOf(
                "gameVersion" to "retail", "region" to "eu", "addonVersion" to "1.2.0", "formats" to mapOf("contribute" to 1),
                "personal" to false, "contribute" to true, "collectorId" to "collector", "characters" to emptyList<Any>(),
            ),
        ).andExpect(status().isCreated)
        val id = jdbcTemplate.queryForObject("SELECT MAX(id) FROM addon_import", Long::class.java)!!
        bad.forEach { mvcPut("/api/profile/addon-imports/$id/contribution", it).andExpect(status().isBadRequest) }
        mvcGet(DUNGEONS, actor = null).andExpect(jsonPath("$.dungeons", hasSize<Any>(0)))
    }

    private fun mob(
        npcId: Int,
        seen: Int,
        looted: Int,
    ) = mapOf("npcId" to npcId, "seen" to seen, "looted" to looted)

    private fun run(
        instanceId: Int,
        epoch: Int,
        runs: Int = 2,
        npcs: List<Map<String, Int>> = emptyList(),
    ) = mapOf("epoch" to epoch, "instanceId" to instanceId, "runs" to runs, "npcs" to npcs)

    /** Two runs of the Monastery: 6 imps met and 4 looted (level 30), and a nameless boss looted twice, never seen. */
    private fun monastery() =
        contribution(
            "npcs" to listOf(mapOf("npcId" to IMP, "name" to "Imp", "facts" to mapOf("levelMin" to 30, "levelMax" to 32), "places" to emptyList<Any>())),
            "loot" to
                listOf(
                    mapOf("epoch" to 1, "sourceKind" to "kill", "sourceId" to IMP, "opened" to 4, "coin" to 101, "items" to listOf(mapOf("itemId" to POTION, "held" to 2, "amount" to 2))),
                    mapOf("epoch" to 1, "sourceKind" to "pickpocket", "sourceId" to IMP, "opened" to 2, "coin" to 50, "items" to emptyList<Any>()),
                ),
            "dungeons" to listOf(run(MONASTERY, 1, npcs = listOf(mob(IMP, 6, 4), mob(BOSS, 0, 2)))),
            "instances" to listOf(mapOf("instanceId" to MONASTERY, "name" to "Scarlet Monastery")),
        )
}
