package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.gamedata.ContributionMvcTest
import net.jonasmf.auctionengine.gamedata.contribution
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

private const val HERB = 2449
private const val ORE = 2770
private const val PIGMENT = 39151
private const val RARE_PIGMENT = 43103
private const val GEM = 774
private const val DUST = 10940
private const val MOUNT = 32458

class SalvageStatsIntegrationTest : ContributionMvcTest() {
    @Autowired
    private lateinit var saleStats: SaleStatsService

    private val players = (1..2).map { Actor(subject = "salvager-$it") }

    /**
     * Retail and Forever know, as Trade Goods, [HERB] as a herb (subclass 9), [ORE] as Metal & Stone (7), the pigments
     * as Inscription (16), [GEM] as Jewelcrafting (4) and [DUST] as Enchanting (12); [MOUNT] is a mount (class 15).
     */
    @BeforeEach
    fun seedCatalogue() {
        jdbcTemplate.update("INSERT INTO item_class (id) VALUES (7), (15)")
        jdbcTemplate.update(
            "INSERT INTO item_subclass (internal_id, class_id, subclass_id) VALUES (743, 7, 9), (761, 7, 7), (766, 7, 16), (754, 7, 4), " +
                "(762, 7, 12), (1505, 15, 5)",
        )
        val items = mapOf(HERB to 743, ORE to 761, PIGMENT to 766, RARE_PIGMENT to 766, GEM to 754, DUST to 762, MOUNT to 1505)
        listOf(1, 2).forEach { gameVersionId ->
            items.forEach { (itemId, subclass) ->
                jdbcTemplate.update(
                    "INSERT INTO item (id, game_version_id, is_equippable, is_stackable, level, max_count, purchase_price, purchase_quantity, " +
                        "required_level, sell_price, item_class_id, item_subclass_id) VALUES (?, ?, 0, 1, 1, 0, 0, 1, 1, 0, ?, ?)",
                    itemId,
                    gameVersionId,
                    if (itemId == MOUNT) 15 else 7,
                    subclass,
                )
            }
        }
    }

    private fun contribute(
        actor: Actor,
        vararg yields: Map<String, Any?>,
        gameVersion: String = "retail",
    ) = upload(contribution("yields" to yields.toList()), actor, collectorId = "collector-${actor.subject}", gameVersion = gameVersion)

    private fun yieldOf(
        key: String,
        casts: Int,
        inputs: Int?,
        single: Int? = null,
        vararg items: Triple<Int, Int, Int?>,
        epoch: Int = 1,
    ) = mapOf(
        "epoch" to epoch,
        "key" to key,
        "casts" to casts,
        "inputs" to inputs,
        "single" to single,
        "items" to items.map { (itemId, amount, hits) -> mapOf("itemId" to itemId, "amount" to amount, "hits" to hits) },
    )

    private fun stat(
        key: String,
        itemId: Int,
        gameVersionId: Int = 1,
    ) = jdbcTemplate
        .queryForList(
            "SELECT * FROM contrib_salvage_stat WHERE game_version_id = ? AND yield_key = ? AND result_item_id = ?",
            gameVersionId,
            key,
            itemId,
        ).singleOrNull()

    @Test
    fun `yields are per input over every player's casts, with the chance from single casts`() {
        contribute(players[0], yieldOf("m:$HERB", casts = 10, inputs = 50, single = 4, Triple(PIGMENT, 60, 4), Triple(RARE_PIGMENT, 2, 1)))
        contribute(players[1], yieldOf("m:$HERB", casts = 10, inputs = 50, single = 6, Triple(PIGMENT, 40, 6)))

        val pigment = requireNotNull(stat("m:$HERB", PIGMENT))
        assertThat(pigment["per_input"] as Double).isCloseTo(1.0, within(1e-9))
        assertThat(pigment["chance"] as Double).isCloseTo(1.0, within(1e-9))
        assertThat(pigment).containsEntry("casts", 20).containsEntry("inputs", 100).containsEntry("players", 2)
        val rare = requireNotNull(stat("m:$HERB", RARE_PIGMENT))
        assertThat(rare["per_input"] as Double).isCloseTo(0.02, within(1e-9))
        assertThat(rare["chance"] as Double).isCloseTo(0.1, within(1e-9))
    }

    @Test
    fun `retail disenchant groups ignore the item level, forever ones keep 5-level bands of expansion 0`() {
        val dust = Triple(DUST, 3, null)
        contribute(players[0], yieldOf("d:0:2:A:11", casts = 2, inputs = null, single = null, dust), yieldOf("d:0:2:A:14", casts = 1, inputs = 1, single = null, dust))
        contribute(players[0], yieldOf("d:0:2:A:11", casts = 2, inputs = 2, single = null, dust), yieldOf("d:3:2:A:16", casts = 1, inputs = 1, single = null, dust), gameVersion = "forever")

        val retail = requireNotNull(stat("d:0:2:A", DUST))
        assertThat(retail["per_input"] as Double).isCloseTo(2.0, within(1e-9))
        assertThat(retail).containsEntry("casts", 3).containsEntry("inputs", 3).containsEntry("chance", null)
        assertThat(stat("d:0:2:A:15", DUST, gameVersionId = 2)).containsEntry("casts", 2)
        assertThat(stat("d:0:2:A:20", DUST, gameVersionId = 2)).containsEntry("casts", 1)
    }

    @Test
    fun `mill and prospect records without inputs are left out`() {
        contribute(players[0], yieldOf("m:$HERB", casts = 5, inputs = null, single = null, Triple(PIGMENT, 10, null)))

        assertThat(stat("m:$HERB", PIGMENT)).isNull()
    }

    @Test
    fun `mill keys count only for herbs and prospect keys only for ore and gems of the catalogue`() {
        val pigment = Triple(PIGMENT, 5, null)
        val gem = Triple(GEM, 5, null)
        contribute(
            players[0],
            yieldOf("m:$ORE", casts = 1, inputs = 5, single = null, pigment),
            yieldOf("p:$HERB", casts = 1, inputs = 5, single = null, gem),
            yieldOf("m:99999", casts = 1, inputs = 5, single = null, pigment),
            yieldOf("p:$ORE", casts = 1, inputs = 5, single = null, gem),
        )

        assertThat(jdbcTemplate.queryForList("SELECT DISTINCT yield_key FROM contrib_salvage_stat", String::class.java)).containsExactly("p:$ORE")
    }

    @Test
    fun `records with implausible yields or fewer inputs than casts are left out`() {
        contribute(
            players[0],
            yieldOf("m:$HERB", casts = 1, inputs = 5, single = 1, Triple(PIGMENT, 5, 1)),
            yieldOf("m:$HERB", casts = 1, inputs = 5, single = 1, Triple(PIGMENT, Int.MAX_VALUE, 1), epoch = 2),
            yieldOf("m:$HERB", casts = 5, inputs = 1, single = null, Triple(PIGMENT, 1, null), epoch = 3),
            yieldOf("m:$HERB", casts = 1, inputs = 5, single = 2, Triple(PIGMENT, 1, 1), epoch = 4),
        )

        assertThat(stat("m:$HERB", PIGMENT)).containsEntry("casts", 1).containsEntry("per_input", 1.0)
    }

    @Test
    fun `a contribution refreshes only the groups its owner touched`() {
        contribute(players[0], yieldOf("m:$HERB", casts = 1, inputs = 5, single = 1, Triple(PIGMENT, 5, 1)))
        jdbcTemplate.update("UPDATE contrib_salvage_stat SET casts = 99")

        contribute(players[1], yieldOf("p:$ORE", casts = 1, inputs = 5, single = 1, Triple(GEM, 5, 1)))

        assertThat(stat("m:$HERB", PIGMENT)).containsEntry("casts", 99)
        assertThat(stat("p:$ORE", GEM)).containsEntry("casts", 1)
    }

    @Test
    fun `results the action cannot give are dropped`() {
        contribute(
            players[0],
            yieldOf("m:$HERB", casts = 20, inputs = 100, single = null, Triple(PIGMENT, 50, null), Triple(MOUNT, 10, null), Triple(GEM, 10, null)),
            yieldOf("d:0:2:A:11", casts = 20, inputs = 20, single = null, Triple(DUST, 20, null), Triple(MOUNT, 10, null)),
        )

        assertThat(jdbcTemplate.queryForList("SELECT result_item_id FROM contrib_salvage_stat", Int::class.java))
            .containsExactlyInAnyOrder(PIGMENT, DUST)
        assertThat(stat("m:$HERB", PIGMENT)).containsEntry("casts", 20).containsEntry("per_input", 0.5)
    }

    @Test
    fun `the chance is at most 1, even with more hits than single casts`() {
        contribute(players[0], yieldOf("m:$HERB", casts = 4, inputs = 20, single = 1, Triple(PIGMENT, 20, 3)))

        assertThat(stat("m:$HERB", PIGMENT)).containsEntry("chance", 1.0)
    }

    @Test
    fun `blocking a contributor and the nightly run refresh the yields`() {
        contribute(players[0], yieldOf("m:$HERB", casts = 1, inputs = 5, single = 1, Triple(PIGMENT, 5, 1)))
        contribute(players[1], yieldOf("m:$HERB", casts = 1, inputs = 5, single = 1, Triple(PIGMENT, 15, 1)))
        assertThat(stat("m:$HERB", PIGMENT)).containsEntry("players", 2)

        mvcPost("/api/admin/addon-contributors/${jdbcTemplate.queryForObject("SELECT id FROM addon_collector WHERE owner_subject = ?", Long::class.java, players[0].subject)}/block", actor = admin).andExpect(status().isNoContent)

        assertThat(stat("m:$HERB", PIGMENT)).containsEntry("players", 1).containsEntry("per_input", 3.0)
        jdbcTemplate.update("DELETE FROM contrib_salvage_stat")
        saleStats.refreshAll()
        assertThat(stat("m:$HERB", PIGMENT)).containsEntry("players", 1)
    }

    @Test
    fun `the researched forever disenchant table is seeded per band`() {
        val dust =
            jdbcTemplate.queryForMap(
                "SELECT chance, min_count, max_count, per_input FROM salvage_researched WHERE game_version_id = 2 AND yield_key = 'd:0:2:A:15' AND result_item_id = 10940",
            )

        assertThat(dust).containsEntry("chance", 0.8).containsEntry("min_count", 1).containsEntry("max_count", 2)
        assertThat(dust["per_input"] as Double).isCloseTo(1.2, within(1e-9))
    }
}
