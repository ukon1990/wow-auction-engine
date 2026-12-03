package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures
import org.hamcrest.Matchers.closeTo
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/** The fake game files' cosmic map (946), continent (1), its zone (10), the zone's cave (11) and two-floor dungeon (12, 13). */
private const val COSMIC = 946
private const val CONTINENT = 1
private const val ZONE = 10
private const val CAVE = 11
private const val DUNGEON = 12
private const val LOWER_FLOOR = 13
private const val UNKNOWN_MAP = 999

private const val VENDOR = 7
private const val TRAINER = 6
private const val MOB = 8
private const val VEIN = 9

/** Priced on Argent Dawn by [AuctionSearchTestFixtures.seedAuctionData] (1000 copper); vendor-only [HIDE]. */
private const val POTION = 19019
private const val HIDE = 100
private const val HIDE_VENDOR_PRICE = 30

class WorldControllerIntegrationTest : ContributionMvcTest() {
    @Test
    fun `zones list the maps with places and their parent chain`() {
        upload(world())

        mvcGet("/api/world/retail/zones", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[*].mapId", containsInAnyOrder(ZONE, CONTINENT, COSMIC, CAVE, UNKNOWN_MAP)))
            .andExpect(jsonPath("$[?(@.mapId == $ZONE)].places", contains(4)))
            .andExpect(jsonPath("$[?(@.mapId == $ZONE)].name", contains("Zone")))
            .andExpect(jsonPath("$[?(@.mapId == $ZONE)].parentId", contains(CONTINENT)))
            .andExpect(jsonPath("$[?(@.mapId == $CONTINENT)].places", contains(0)))
            .andExpect(jsonPath("$[?(@.mapId == $CAVE)].type", contains("micro")))
            .andExpect(jsonPath("$[?(@.mapId == $UNKNOWN_MAP)].name", contains("$UNKNOWN_MAP")))
    }

    @Test
    fun `the atlas places the maps with places and their parents on the root map, and dungeons by their entrance`() {
        upload(world())
        upload(contribution("npcs" to listOf(mapOf("npcId" to MOB, "places" to listOf(mapOf("mapId" to DUNGEON, "x" to 0.5, "y" to 0.5))))))

        mvcGet("/api/world/retail/atlas", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.rootId").value(COSMIC))
            .andExpect(jsonPath("$.maps[*].id", contains(CONTINENT, ZONE, CAVE, DUNGEON, LOWER_FLOOR, COSMIC)))
            .andExpect(jsonPath("$.maps[?(@.id == $COSMIC)].totalPlaces", contains(6)))
            .andExpect(jsonPath("$.maps[?(@.id == $ZONE)].places", contains(4)))
            .andExpect(jsonPath("$.maps[?(@.id == $ZONE)].rect.x0", contains(closeTo(2 / 3.0, 1e-4))))
            .andExpect(jsonPath("$.maps[?(@.id == $CAVE)].rect").isNotEmpty)
            .andExpect(jsonPath("$.maps[?(@.id == $DUNGEON)].rect", contains(nullValue())))
            .andExpect(jsonPath("$.maps[?(@.id == $DUNGEON)].entrance.x", contains(closeTo(0.6875, 1e-4))))
            .andExpect(jsonPath("$.maps[?(@.id == $LOWER_FLOOR)].floor.name", contains("Lower")))
            .andExpect(jsonPath("$.maps[?(@.id == $LOWER_FLOOR)].places", contains(0)))
    }

    @Test
    fun `zone places carry role, counts and the zone's totals`() {
        upload(world())
        upload(world(), otherUser, "other-collector")

        mvcGet("/api/world/retail/zones/$ZONE/places", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.players").value(2))
            .andExpect(jsonPath("$.kills").value(8))
            .andExpect(jsonPath("$.nodeLoots").value(6))
            .andExpect(jsonPath("$.valuePerKill").value(nullValue()))
            .andExpect(jsonPath("$.places", hasSize<Any>(4)))
            .andExpect(jsonPath("$.places[?(@.refId == $VENDOR)].role", contains("vendor")))
            .andExpect(jsonPath("$.places[?(@.refId == $VENDOR)].itemsSold", contains(1)))
            .andExpect(jsonPath("$.places[?(@.refId == $TRAINER)].role", contains("trainer")))
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].role", contains("mob")))
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].name", contains("Fire_Imp")))
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].kills", contains(8)))
            // Skinned hide and killed potion.
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].itemsDropped", contains(2)))
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].players", contains(2)))
            .andExpect(jsonPath("$.places[?(@.refId == $VEIN)].role", contains("node")))
            .andExpect(jsonPath("$.places[?(@.refId == $VEIN)].kills", contains(6)))
    }

    @Test
    fun `search finds npcs, objects and zones by name, escaping wildcards`() {
        upload(world())

        mvcGet("/api/world/retail/search?q=e_I", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.npcs[*].npcId", contains(MOB)))
            .andExpect(jsonPath("$.npcs[0].role").value("mob"))
            .andExpect(jsonPath("$.npcs[0].mapId").value(ZONE))
            .andExpect(jsonPath("$.npcs[0].mapName").value("Zone"))
        mvcGet("/api/world/retail/search?q=%25", actor = null).andExpect(jsonPath("$.npcs", hasSize<Any>(0)))
        mvcGet("/api/world/retail/search?q=vein", actor = null)
            .andExpect(jsonPath("$.objects[*].objectId", contains(VEIN)))
            .andExpect(jsonPath("$.npcs", hasSize<Any>(0)))
        mvcGet("/api/world/retail/search?q=ZON", actor = null).andExpect(jsonPath("$.zones[*].mapId", contains(ZONE)))
        mvcGet("/api/world/retail/search?q=e", actor = null).andExpect(status().isBadRequest)
    }

    @Test
    fun `search finds contributed items by localized name with how many places have them`() {
        AuctionSearchTestFixtures.seedAuctionData(jdbcTemplate)
        upload(world())

        mvcGet("/api/world/retail/search?q=potion", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.items[*].itemId", contains(POTION)))
            .andExpect(jsonPath("$.items[0].name").value("Healing Potion"))
            .andExpect(jsonPath("$.items[0].quality").value("RARE"))
            .andExpect(jsonPath("$.items[0].mediaUrl").value("https://media.example/item.png"))
            .andExpect(jsonPath("$.items[0].places").value(1))
        mvcGet("/api/world/retail/search?q=heiltrank&locale=de_DE", actor = null).andExpect(jsonPath("$.items[*].itemId", contains(POTION)))
        mvcGet("/api/world/forever/search?q=potion", actor = null).andExpect(jsonPath("$.items", hasSize<Any>(0)))
    }

    @Test
    fun `an npc page shows kill and skinning loot apart, wares, training and places`() {
        upload(world())

        mvcGet("/api/world/retail/npc/$MOB", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.kind").value("npc"))
            .andExpect(jsonPath("$.name").value("Fire_Imp"))
            .andExpect(jsonPath("$.faction").value("Horde"))
            .andExpect(jsonPath("$.players").value(1))
            .andExpect(jsonPath("$.drops[*].sourceKind", contains("kill", "gather")))
            .andExpect(jsonPath("$.drops[0].opened").value(4))
            .andExpect(jsonPath("$.drops[0].coin").value(101))
            .andExpect(jsonPath("$.drops[0].items[*].itemId", contains(POTION)))
            .andExpect(jsonPath("$.drops[0].items[0].unitPrice").value(nullValue()))
            .andExpect(jsonPath("$.drops[0].valuePerLoot").value(nullValue()))
            .andExpect(jsonPath("$.drops[1].items[*].itemId", contains(HIDE)))
            .andExpect(jsonPath("$.places", hasSize<Any>(1)))
            .andExpect(jsonPath("$.sells", hasSize<Any>(0)))

        mvcGet("/api/world/retail/npc/$VENDOR", actor = null)
            .andExpect(jsonPath("$.sells[0].itemId").value(HIDE))
            .andExpect(jsonPath("$.sells[0].price").value(13))
            .andExpect(jsonPath("$.lastSeen").value("1970-01-01T00:03:20Z"))
        mvcGet("/api/world/retail/npc/$TRAINER", actor = null)
            .andExpect(jsonPath("$.trains[0].service").value("Skinning"))
            .andExpect(jsonPath("$.trains[0].skillLineId").value(393))
            .andExpect(jsonPath("$.trains[0].cost").value(500))
    }

    @Test
    fun `an object page shows its loot and places`() {
        upload(world())

        mvcGet("/api/world/retail/object/$VEIN", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.kind").value("object"))
            .andExpect(jsonPath("$.name").value("Copper vein"))
            .andExpect(jsonPath("$.drops[*].sourceKind", contains("object")))
            .andExpect(jsonPath("$.drops[0].opened").value(3))
            .andExpect(jsonPath("$.sells", hasSize<Any>(0)))
            .andExpect(jsonPath("$.places[*].mapId", contains(ZONE, CAVE)))
    }

    @Test
    fun `items are priced and loot valued on the requested house`() {
        AuctionSearchTestFixtures.seedAuctionData(jdbcTemplate)
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate, soldPerDay = "1.50000000")
        jdbcTemplate.update(
            "INSERT INTO locale (id, en_gb, en_us, source_type, source_key, source_field) VALUES (?, 'Hide', 'Hide', 'ITEM', ?, 'name')",
            HIDE,
            "1:$HIDE",
        )
        jdbcTemplate.update(
            """
            INSERT INTO item (id, game_version_id, is_equippable, is_stackable, level, rank, max_count, purchase_price,
                              purchase_quantity, required_level, sell_price, name_id, is_override, media_url)
            VALUES (?, 1, FALSE, TRUE, 1, 1, 200, 0, 1, 1, ?, ?, FALSE, 'https://render.example/hide.jpg')
            """.trimIndent(),
            HIDE,
            HIDE_VENDOR_PRICE,
            HIDE,
        )
        upload(world(hideInKill = true))
        val house = "region=eu&realmSlug=argent-dawn"

        // 4 kills: 101 coin → 25; 2 potions at 1000 − 5% → 475 (auction); 6 hides at 30 → 45 (vendor).
        mvcGet("/api/world/retail/npc/$MOB?$house", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.drops[0].items[?(@.itemId == $POTION)].unitPrice", contains(1000)))
            .andExpect(jsonPath("$.drops[0].items[?(@.itemId == $POTION)].value", contains(950)))
            .andExpect(jsonPath("$.drops[0].items[?(@.itemId == $POTION)].valueKind", contains("auction")))
            .andExpect(jsonPath("$.drops[0].items[?(@.itemId == $POTION)].itemClass", contains("Consumable")))
            .andExpect(jsonPath("$.drops[0].items[?(@.itemId == $POTION)].itemSubclass", contains("Potion")))
            .andExpect(jsonPath("$.drops[0].items[?(@.itemId == $HIDE)].valueKind", contains("vendor")))
            .andExpect(jsonPath("$.drops[0].items[?(@.itemId == $HIDE)].mediaUrl", contains("https://render.example/hide.jpg")))
            .andExpect(jsonPath("$.drops[0].valuePerLoot.coin").value(25))
            .andExpect(jsonPath("$.drops[0].valuePerLoot.auction").value(475))
            .andExpect(jsonPath("$.drops[0].valuePerLoot.vendor").value(45))
            .andExpect(jsonPath("$.drops[0].valuePerLoot.total").value(545))
        mvcGet("/api/world/retail/zones/$ZONE/places?$house", actor = null)
            .andExpect(jsonPath("$.valuePerKill").value(545))
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].valuePerLoot", contains(545)))
            .andExpect(jsonPath("$.places[?(@.refId == $VENDOR)].valuePerLoot", contains(nullValue())))
        mvcGet("/api/world/retail/npc/$VENDOR?$house", actor = null)
            .andExpect(jsonPath("$.sells[0].unitPrice").value(nullValue()))
            .andExpect(jsonPath("$.sells[0].mediaUrl").value("https://render.example/hide.jpg"))
            .andExpect(jsonPath("$.sells[0].itemClass").value(nullValue()))
    }

    @Test
    fun `nothing contributed is not found`() {
        mvcGet("/api/world/retail/npc/$MOB", actor = null).andExpect(status().isNotFound)
        mvcGet("/api/world/retail/object/$VEIN", actor = null).andExpect(status().isNotFound)
    }

    @Test
    fun `retail and forever data stay separate`() {
        upload(world(), gameVersion = "forever")

        mvcGet("/api/world/retail/npc/$MOB", actor = null).andExpect(status().isNotFound)
        mvcGet("/api/world/retail/zones", actor = null).andExpect(jsonPath("$", hasSize<Any>(0)))
        mvcGet("/api/world/forever/npc/$MOB", actor = null).andExpect(status().isOk)
        mvcGet("/api/world/forever/zones/$ZONE/places", actor = null).andExpect(jsonPath("$.places", hasSize<Any>(4)))
    }

    @Test
    fun `mop classic is rejected`() {
        mvcGet("/api/world/classic/zones", actor = null).andExpect(status().isBadRequest)
        mvcGet("/api/world/classic/atlas", actor = null).andExpect(status().isBadRequest)
        mvcGet("/api/world/classic/search?q=imp", actor = null).andExpect(status().isBadRequest)
        mvcGet("/api/world/classic/npc/$MOB", actor = null).andExpect(status().isBadRequest)
    }

    /**
     * On the zone: a vendor selling hides, a trainer, a mob killed 4 times and skinned once; a vein opened 3 times
     * in the cave and on the zone; a place on a map the game files do not know.
     */
    private fun world(hideInKill: Boolean = false): Map<String, Any> {
        val place = { mapId: Int, left: Double -> listOf(mapOf("mapId" to mapId, "x" to left, "y" to 0.5)) }
        val killItems =
            listOf(mapOf("itemId" to POTION, "held" to 2, "amount" to 2)) +
                listOf(mapOf("itemId" to HIDE, "held" to 3, "amount" to 6)).takeIf { hideInKill }.orEmpty()
        return contribution(
            "npcs" to
                listOf(
                    mapOf("npcId" to VENDOR, "name" to "Vendor", "places" to place(ZONE, 0.1)),
                    mapOf("npcId" to TRAINER, "name" to "Trainer", "places" to place(ZONE, 0.2)),
                    mapOf("npcId" to MOB, "name" to "Fire_Imp", "faction" to "Horde", "places" to place(ZONE, 0.3)),
                    mapOf("npcId" to 5, "name" to "Fire Imp", "places" to place(UNKNOWN_MAP, 0.3)),
                ),
            "objects" to listOf(mapOf("objectId" to VEIN, "name" to "Copper vein", "places" to place(CAVE, 0.4) + place(ZONE, 0.4))),
            "vendorItems" to listOf(mapOf("npcId" to VENDOR, "itemId" to HIDE, "price" to 12.6, "seenAt" to 200)),
            "trainers" to
                listOf(mapOf("npcId" to TRAINER, "skillLineId" to 393, "service" to "Skinning", "kind" to "rank", "cost" to 500, "seenAt" to 1)),
            "loot" to
                listOf(
                    mapOf("epoch" to 1, "sourceKind" to "kill", "sourceId" to MOB, "opened" to 4, "coin" to 101, "items" to killItems),
                    mapOf(
                        "epoch" to 1,
                        "sourceKind" to "gather",
                        "sourceId" to MOB,
                        "opened" to 1,
                        "items" to listOf(mapOf("itemId" to HIDE, "held" to 1, "amount" to 2)),
                    ),
                    mapOf("epoch" to 1, "sourceKind" to "object", "sourceId" to VEIN, "opened" to 3, "items" to emptyList<Any>()),
                ),
        )
    }
}
