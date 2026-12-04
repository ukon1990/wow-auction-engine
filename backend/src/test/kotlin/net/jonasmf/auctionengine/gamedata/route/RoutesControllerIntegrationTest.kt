package net.jonasmf.auctionengine.gamedata.route

import net.jonasmf.auctionengine.gamedata.ContributionMvcTest
import net.jonasmf.auctionengine.gamedata.contribution
import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath

/** The fake game files' zone (10, "Zone DE" in German) and its cave (11). */
private const val ZONE = 10
private const val CAVE = 11
private const val MOB = 8
private const val WOLF = 5

/** Priced by [AuctionSearchTestFixtures.seedAuctionData]; [HIDE] is vendor-only Leather (Trade Goods 7, subclass 6). */
private const val POTION = 19019
private const val HIDE = 100
private const val ROUTES = "/api/world/retail/routes?region=eu&realmSlug=argent-dawn"

/** Farming routes on data the addon's `RouteLogic` would rank the same; the shared cases are in WorldControllerIntegrationTest. */
class RoutesControllerIntegrationTest : ContributionMvcTest() {
    @BeforeEach
    fun seed() {
        AuctionSearchTestFixtures.seedAuctionData(jdbcTemplate)
        jdbcTemplate.update(
            "INSERT INTO locale (id, en_gb, en_us, source_type, source_key, source_field) VALUES (?, 'Hide', 'Hide', 'ITEM', ?, 'name')",
            HIDE,
            "1:$HIDE",
        )
        jdbcTemplate.update("INSERT INTO item_class (id) VALUES (7)")
        jdbcTemplate.update("INSERT INTO item_subclass (internal_id, class_id, subclass_id) VALUES (706, 7, 6)")
        jdbcTemplate.update(
            """
            INSERT INTO item (id, game_version_id, is_equippable, is_stackable, level, rank, max_count, purchase_price,
                              purchase_quantity, required_level, sell_price, name_id, is_override, media_url, item_class_id, item_subclass_id)
            VALUES ($HIDE, 1, FALSE, TRUE, 1, 1, 200, 0, 1, 1, 30, $HIDE, FALSE, NULL, 7, 706)
            """.trimIndent(),
        )
    }

    private fun npc(
        id: Int,
        vararg places: Pair<Int, Double>,
    ) = mapOf("npcId" to id, "name" to "Npc $id", "places" to places.map { (mapId, posX) -> mapOf("mapId" to mapId, "x" to posX, "y" to 0.5) })

    private fun obj(
        id: Int,
        mapId: Int,
    ) = mapOf("objectId" to id, "name" to "Chest $id", "places" to listOf(mapOf("mapId" to mapId, "x" to 0.5, "y" to 0.5)))

    private fun loot(
        kind: String,
        id: Int,
        opened: Int,
        vararg items: Triple<Int, Int, Int>,
    ) = mapOf(
        "epoch" to 1,
        "sourceKind" to kind,
        "sourceId" to id,
        "opened" to opened,
        "items" to items.map { (itemId, held, amount) -> mapOf("itemId" to itemId, "held" to held, "amount" to amount) },
    )

    @Test
    fun `gathering is worth its loot per gather, and a gather-only mob is a target`() {
        upload(
            contribution(
                "npcs" to listOf(npc(MOB, ZONE to 0.5), npc(WOLF, CAVE to 0.5)),
                // 20 kills, 10 of them skinned for 100 hides: 10 hides a gather × 30 copper; the wolf was only skinned.
                "loot" to listOf(loot("kill", MOB, 20), loot("gather", MOB, 10, Triple(HIDE, 10, 100)), loot("gather", WOLF, 25, Triple(HIDE, 25, 50))),
            ),
        )

        mvcGet("$ROUTES&professions=skinning", actor = null)
            .andExpect(jsonPath("$.routes[*].mapId", contains(ZONE, CAVE)))
            .andExpect(jsonPath("$.routes[*].perLoot", contains(300, 60)))
            .andExpect(jsonPath("$.routes[*].loots", contains(20, 25)))
            .andExpect(jsonPath("$.routes[0].drops[*].itemId", contains(HIDE)))
            .andExpect(jsonPath("$.routes[0].drops[0].name").value("Hide"))
            .andExpect(jsonPath("$.routes[0].drops[0].way").value("skinning"))
            .andExpect(jsonPath("$.routes[0].drops[0].valuePerLoot").value(300))
        mvcGet("$ROUTES&professions=", actor = null).andExpect(jsonPath("$.routes", hasSize<Any>(0)))
    }

    @Test
    fun `map names follow the request's locale`() {
        upload(contribution("npcs" to listOf(npc(MOB, ZONE to 0.5)), "loot" to listOf(loot("kill", MOB, 20, Triple(POTION, 2, 2)))))

        mvcGet("$ROUTES&goal=item&itemId=$POTION&locale=de_DE", actor = null).andExpect(jsonPath("$.routes[*].mapName", contains("Zone DE")))
        mvcGet("$ROUTES&goal=item&itemId=$POTION&locale=en_US", actor = null).andExpect(jsonPath("$.routes[*].mapName", contains("Zone")))
    }

    @Test
    fun `item routes reach every map of the item's sources, however many places come first`() {
        val spots = (0 until 500).map { ZONE to it / 500.0 }.toTypedArray()
        upload(
            contribution(
                "npcs" to listOf(npc(MOB, *spots)),
                "objects" to listOf(obj(9, CAVE)),
                "loot" to listOf(loot("kill", MOB, 20, Triple(POTION, 2, 2)), loot("object", 9, 20, Triple(POTION, 1, 1))),
            ),
        )

        mvcGet("$ROUTES&goal=item&itemId=$POTION&professions=", actor = null).andExpect(jsonPath("$.routes[*].mapId", containsInAnyOrder(ZONE, CAVE)))
    }

    @Test
    fun `targets on the way worth the same are in the addon's key order`() {
        upload(
            contribution(
                "npcs" to listOf(npc(MOB, ZONE to 0.5)),
                "objects" to listOf(obj(4, ZONE), obj(31, ZONE)),
                "loot" to listOf(loot("kill", MOB, 20, Triple(POTION, 2, 2)), loot("object", 4, 3), loot("object", 31, 3)),
            ),
        )

        // "object:31" sorts before "object:4", as Lua compares the keys.
        mvcGet("$ROUTES&goal=item&itemId=$POTION&professions=", actor = null).andExpect(jsonPath("$.routes[0].onTheWay[*].refId", contains(31, 4)))
    }
}
