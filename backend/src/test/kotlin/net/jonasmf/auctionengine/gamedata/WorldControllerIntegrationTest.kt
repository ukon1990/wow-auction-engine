package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures
import org.hamcrest.Matchers.closeTo
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.BeforeEach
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

/** Priced on Argent Dawn by [AuctionSearchTestFixtures.seedAuctionData] (1000 copper, a rare weapon); vendor-only [HIDE], leather. */
private const val POTION = 19019
private const val HIDE = 100
private const val HIDE_VENDOR_PRICE = 30
private const val OTHER_MOB = 5
private const val LURKER = 4
private const val HOUSE = "region=eu&realmSlug=argent-dawn"

class WorldControllerIntegrationTest : ContributionMvcTest() {
    /** [HIDE] is Leather (Trade Goods 7, subclass 6), so skinning it counts as gathering. */
    @BeforeEach
    fun insertHide() {
        jdbcTemplate.update(
            "INSERT INTO locale (id, en_gb, en_us, source_type, source_key, source_field) VALUES (?, 'Hide', 'Hide', 'ITEM', ?, 'name')",
            HIDE,
            "1:$HIDE",
        )
        jdbcTemplate.update("INSERT INTO item_class (id) VALUES (7)")
        jdbcTemplate.update("INSERT INTO item_subclass (internal_id, class_id, subclass_id) VALUES (706, 7, 6)")
        insertHideItem()
    }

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
            .andExpect(jsonPath("$.maps[?(@.id == $ZONE)].placesByKind.node", contains(1)))
            .andExpect(jsonPath("$.maps[?(@.id == $COSMIC)].totalPlacesByKind.node", contains(2)))
            .andExpect(jsonPath("$.maps[?(@.id == $COSMIC)].totalPlacesByKind.mob", contains(2)))
            .andExpect(jsonPath("$.maps[?(@.id == $COSMIC)].totalPlacesByKind.vendor", contains(1)))
            .andExpect(jsonPath("$.maps[?(@.id == $COSMIC)].totalPlacesByKind.trainer", contains(1)))
    }

    @Test
    fun `with an item the atlas counts per kind only the places of the NPCs and objects that sell or drop it`() {
        upload(world())
        upload(contribution("npcs" to listOf(mapOf("npcId" to MOB, "places" to listOf(mapOf("mapId" to DUNGEON, "x" to 0.5, "y" to 0.5))))))

        mvcGet("/api/world/retail/atlas?itemId=$HIDE", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.maps[?(@.id == $COSMIC)].totalPlaces", contains(6)))
            .andExpect(jsonPath("$.maps[?(@.id == $COSMIC)].totalPlacesByKind.node", contains(0)))
            .andExpect(jsonPath("$.maps[?(@.id == $COSMIC)].totalPlacesByKind.mob", contains(2)))
            .andExpect(jsonPath("$.maps[?(@.id == $COSMIC)].totalPlacesByKind.vendor", contains(1)))
            .andExpect(jsonPath("$.maps[?(@.id == $COSMIC)].totalPlacesByKind.trainer", contains(0)))
            .andExpect(jsonPath("$.maps[?(@.id == $DUNGEON)].totalPlacesByKind.mob", contains(1)))
        mvcGet("/api/world/retail/atlas?itemId=0", actor = null).andExpect(status().isBadRequest)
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
    fun `sightings are seen places on the zone, the atlas and the npc page, but no route stops`() {
        seedWorthPrices()
        upload(farms())
        val seen = { npcId: Int, posX: Double -> mapOf("npcId" to npcId, "places" to emptyList<Any>(), "seenPlaces" to listOf(mapOf("mapId" to ZONE, "x" to posX, "y" to 0.5))) }
        upload(contribution("npcs" to listOf(seen(MOB, 0.5), seen(LURKER, 0.6))))

        mvcGet("/api/world/retail/zones/$ZONE/places", actor = null)
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].seen", contains(false, false, true)))
            .andExpect(jsonPath("$.places[?(@.refId == $LURKER)].seen", contains(true)))
        mvcGet("/api/world/retail/atlas", actor = null)
            .andExpect(jsonPath("$.maps[?(@.id == $ZONE)].places", contains(4)))
            .andExpect(jsonPath("$.maps[?(@.id == $ZONE)].placesByKind.mob", contains(4)))
        mvcGet("/api/world/retail/npc/$MOB", actor = null).andExpect(jsonPath("$.places[*].seen", contains(false, false, true)))
        mvcGet("/api/world/retail/routes?$HOUSE&professions=", actor = null)
            .andExpect(jsonPath("$.routes[*].mapId", contains(ZONE)))
            .andExpect(jsonPath("$.routes[0].stops", hasSize<Any>(2)))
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
        upload(world(hideInKill = true))
        val house = HOUSE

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
    fun `gather records count only gathering materials that are no copy of the kill loot`() {
        // As WoW Forever's addon files them: the mob's kill loot again under its gather key, so the record is dropped.
        val copy = listOf(mapOf("itemId" to POTION, "held" to 2, "amount" to 2), mapOf("itemId" to HIDE, "held" to 3, "amount" to 6))
        upload(
            contribution(
                "npcs" to listOf(MOB, OTHER_MOB).map { mapOf("npcId" to it, "name" to "Mob $it", "places" to emptyList<Any>()) },
                "loot" to
                    listOf(
                        loot("kill", MOB, 4, copy),
                        loot("gather", MOB, 4, copy),
                        loot("kill", OTHER_MOB, 1, listOf(mapOf("itemId" to POTION, "held" to 1, "amount" to 1))),
                        loot("gather", OTHER_MOB, 2, listOf(mapOf("itemId" to POTION, "held" to 1, "amount" to 1), mapOf("itemId" to HIDE, "held" to 1, "amount" to 3))),
                    ),
            ),
        )

        mvcGet("/api/world/retail/npc/$MOB", actor = null).andExpect(jsonPath("$.drops[*].sourceKind", contains("kill")))
        // The potion is no gathering material (and copies the kill), the hide is a real skinning result.
        mvcGet("/api/world/retail/npc/$OTHER_MOB", actor = null)
            .andExpect(jsonPath("$.drops[*].sourceKind", contains("kill", "gather")))
            .andExpect(jsonPath("$.drops[1].opened").value(2))
            .andExpect(jsonPath("$.drops[1].items[*].itemId", contains(HIDE)))
        mvcGet("/api/items/$HIDE/sources?gameVersion=retail", actor = null)
            .andExpect(jsonPath("$.droppedBy[?(@.sourceKind == 'gather')].sourceId", contains(OTHER_MOB)))
        mvcGet("/api/items/$POTION/sources?gameVersion=retail", actor = null)
            .andExpect(jsonPath("$.droppedBy[*].sourceKind", contains("kill", "kill")))
    }

    @Test
    fun `worth per kill splits into the main loot, gathering, pickpocketing and disenchanting`() {
        seedWorthPrices()
        upload(world(pickpocket = true))

        // Kills: 101 coin / 4 → 25 + 2 potions × 950 / 4 → 475. Skinning: 2 hides × 30 / 4 kills → 15. Pickpocket
        // (2): 50 coin → 25 + 2 hides × 30 → 30. Disenchanting the potion (a rare weapon): 100 hides at the contributed
        // vendor price 13 → 1300, 350 over its 950, × 2 / 4 kills → 175.
        mvcGet("/api/world/retail/npc/$MOB?$HOUSE&professions=skinning,enchanting", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.worthByProfession.base").value(500))
            .andExpect(jsonPath("$.worthByProfession.skinning").value(15))
            .andExpect(jsonPath("$.worthByProfession.herbalism").value(0))
            .andExpect(jsonPath("$.worthByProfession.mining").value(0))
            .andExpect(jsonPath("$.worthByProfession.pickpocket").value(55))
            .andExpect(jsonPath("$.worthByProfession.enchanting").value(175))
            .andExpect(jsonPath("$.professions", contains("skinning", "enchanting")))
            .andExpect(jsonPath("$.worthWithProfessions").value(690))
        mvcGet("/api/world/retail/zones/$ZONE/places?$HOUSE&professions=pickpocket", actor = null)
            .andExpect(jsonPath("$.professions", contains("pickpocket")))
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].worthByProfession.enchanting", contains(175)))
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].worthWithProfessions", contains(555)))
            .andExpect(jsonPath("$.places[?(@.refId == $VENDOR)].worthByProfession", contains(nullValue())))
        mvcGet("/api/world/retail/npc/$MOB?$HOUSE", actor = null)
            .andExpect(jsonPath("$.professions", hasSize<Any>(0)))
            .andExpect(jsonPath("$.worthWithProfessions").value(500))
        mvcGet("/api/world/retail/npc/$MOB", actor = null).andExpect(jsonPath("$.worthByProfession").value(nullValue()))
    }

    @Test
    fun `signed-in callers default to their saved professions, else their profile's`() {
        seedWorthPrices()
        upload(world(pickpocket = true))
        jdbcTemplate.update("INSERT INTO user_character (id, owner_subject, region, realm_name, character_name) VALUES (1, 'test-user', 'eu', 'Argent Dawn', 'Skinner')")
        jdbcTemplate.update("INSERT INTO profession (id, game_version_id) VALUES (393, 1), (171, 1)")
        jdbcTemplate.update("INSERT INTO user_character_profession_profile (character_id, profession_id) VALUES (1, 393), (1, 171)")
        val npc = "/api/world/retail/npc/$MOB?$HOUSE"

        mvcGet(npc)
            .andExpect(jsonPath("$.professions", contains("skinning")))
            .andExpect(jsonPath("$.worthWithProfessions").value(515))
        mvcGet(npc, otherUser).andExpect(jsonPath("$.professions", hasSize<Any>(0)))
        mvcGet(npc, actor = null).andExpect(jsonPath("$.professions", hasSize<Any>(0)))
        mvcGet("$npc&professions=").andExpect(jsonPath("$.professions", hasSize<Any>(0))).andExpect(jsonPath("$.worthWithProfessions").value(500))
        mvcGet("/api/world/forever/zones/$ZONE/places").andExpect(jsonPath("$.professions", hasSize<Any>(0)))

        mvcPut("/api/profile/addon-data/settings", mapOf("preferOwnSaleRates" to true, "worldProfessions" to listOf("mining", "pickpocket")))
            .andExpect(status().isOk)
        mvcGet(npc).andExpect(jsonPath("$.professions", contains("mining", "pickpocket"))).andExpect(jsonPath("$.worthWithProfessions").value(555))
        mvcGet("$npc&professions=enchanting").andExpect(jsonPath("$.professions", contains("enchanting")))
        mvcGet("/api/world/retail/zones/$ZONE/places?$HOUSE")
            .andExpect(jsonPath("$.professions", contains("mining", "pickpocket")))
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].worthWithProfessions", contains(555)))
    }

    @Test
    fun `signed-in callers default to the professions of their latest addon import, also on forever`() {
        seedWorthPrices()
        upload(world())
        jdbcTemplate.update("INSERT INTO user_character (id, owner_subject, region, realm_name, character_name) VALUES (1, 'test-user', 'eu', 'Argent Dawn', 'Skinner')")
        jdbcTemplate.update("INSERT INTO profession (id, game_version_id) VALUES (393, 1)")
        jdbcTemplate.update("INSERT INTO user_character_profession_profile (character_id, profession_id) VALUES (1, 393)")
        importCharacters("retail", listOf(186, 164), listOf(333))
        importCharacters("forever", listOf(393))

        // The import's mining and enchanting win over the profile's skinning; blacksmithing (164) is no World profession.
        mvcGet("/api/world/retail/npc/$MOB?$HOUSE").andExpect(jsonPath("$.professions", contains("mining", "enchanting")))
        mvcGet("/api/world/forever/zones/$ZONE/places").andExpect(jsonPath("$.professions", contains("skinning")))
        mvcGet("/api/world/forever/zones/$ZONE/places", otherUser).andExpect(jsonPath("$.professions", hasSize<Any>(0)))
    }

    @Test
    fun `gathering counts per kill of the players who gathered`() {
        seedWorthPrices()
        upload(world())
        upload(contribution("loot" to listOf(loot("kill", MOB, 4, emptyList()))), otherUser, "other-collector")

        // 2 hides × 30 over the skinner's 4 kills, not over all 8.
        mvcGet("/api/world/retail/npc/$MOB?$HOUSE", actor = null).andExpect(jsonPath("$.worthByProfession.skinning").value(15))
        mvcGet("/api/world/retail/zones/$ZONE/places?$HOUSE", actor = null)
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].worthByProfession.skinning", contains(15)))
    }

    @Test
    fun `gathering follows the patch rule of the kills it is divided by`() {
        seedWorthPrices()
        val builds = listOf(mapOf("epoch" to 1, "build" to 70000, "version" to "1.59.0"), mapOf("epoch" to 2, "build" to 71139, "version" to "1.60.1"))
        upload(
            contribution(
                "npcs" to listOf(mapOf("npcId" to MOB, "name" to "Mob", "places" to listOf(mapOf("mapId" to ZONE, "x" to 0.3, "y" to 0.5)))),
                "loot" to
                    listOf(
                        loot("kill", MOB, 20, emptyList()),
                        loot("gather", MOB, 20, listOf(hides(20, 40))),
                        loot("kill", MOB, 20, emptyList(), epoch = 2),
                        loot("gather", MOB, 2, listOf(hides(2, 2)), epoch = 2),
                    ),
                "epochBuilds" to builds,
            ),
        )

        // The current patch has 20 kills, enough alone: its 2 hides × 30 over its 20 kills, nothing from 1.59.0.
        mvcGet("/api/world/retail/npc/$MOB?$HOUSE", actor = null).andExpect(jsonPath("$.worthByProfession.skinning").value(3))
        mvcGet("/api/world/retail/zones/$ZONE/places?$HOUSE", actor = null)
            .andExpect(jsonPath("$.kills").value(20))
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].worthByProfession.skinning", contains(3)))
    }

    @Test
    fun `a copied gather record adds nothing to skinning, a mixed one what was gathered beyond the kill loot`() {
        seedWorthPrices()
        upload(
            contribution(
                "npcs" to listOf(MOB, OTHER_MOB).map { mapOf("npcId" to it, "name" to "Mob $it", "places" to emptyList<Any>()) },
                "loot" to
                    listOf(
                        loot("kill", MOB, 4, listOf(hides(3, 6))),
                        loot("gather", MOB, 4, listOf(hides(3, 6))),
                        loot("kill", OTHER_MOB, 4, listOf(hides(3, 6))),
                        loot("gather", OTHER_MOB, 4, listOf(hides(4, 8))),
                    ),
            ),
        )

        mvcGet("/api/world/retail/npc/$MOB?$HOUSE", actor = null).andExpect(jsonPath("$.worthByProfession.skinning").value(0))
        // 8 − 6 = 2 hides × 30 / 4 kills.
        mvcGet("/api/world/retail/npc/$OTHER_MOB?$HOUSE", actor = null).andExpect(jsonPath("$.worthByProfession.skinning").value(15))
    }

    @Test
    fun `forever gather records drop the copied kill loot`() {
        jdbcTemplate.update(
            "INSERT INTO locale (id, en_gb, en_us, source_type, source_key, source_field) VALUES (?, 'Hide', 'Hide', 'ITEM', ?, 'name')",
            HIDE + 1,
            "forever:1:$HIDE",
        )
        insertHideItem(gameVersionId = 2, nameId = HIDE + 1)
        upload(
            contribution(
                "npcs" to listOf(MOB, OTHER_MOB).map { mapOf("npcId" to it, "name" to "Mob $it", "places" to emptyList<Any>()) },
                "loot" to
                    listOf(
                        loot("kill", MOB, 4, listOf(hides(3, 6))),
                        loot("gather", MOB, 4, listOf(hides(3, 6))),
                        loot("kill", OTHER_MOB, 2, listOf(hides(2, 3))),
                        loot("gather", OTHER_MOB, 3, listOf(hides(3, 5))),
                    ),
            ),
            gameVersion = "forever",
        )

        mvcGet("/api/world/forever/npc/$MOB", actor = null).andExpect(jsonPath("$.drops[*].sourceKind", contains("kill")))
        mvcGet("/api/world/forever/npc/$OTHER_MOB", actor = null)
            .andExpect(jsonPath("$.drops[*].sourceKind", contains("kill", "gather")))
            .andExpect(jsonPath("$.drops[1].items[0].amount").value(2))
            .andExpect(jsonPath("$.drops[1].items[0].held").value(1))
    }

    @Test
    fun `unknown professions are rejected`() {
        upload(world())

        mvcGet("/api/world/retail/npc/$MOB?professions=fishing", actor = null).andExpect(status().isBadRequest)
        mvcGet("/api/world/retail/zones/$ZONE/places?professions=skinning,fishing", actor = null).andExpect(status().isBadRequest)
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
        mvcGet("/api/world/classic/zones/$ZONE/places?professions=skinning", actor = null).andExpect(status().isBadRequest)
        mvcGet("/api/world/classic/object/$VEIN?professions=skinning").andExpect(status().isBadRequest)
        mvcGet("/api/world/classic/routes?$HOUSE", actor = null).andExpect(status().isBadRequest)
    }

    @Test
    fun `routes rank maps by worth per loot like the addon, and professions decide which loot counts`() {
        seedWorthPrices()
        upload(farms())
        val routes = "/api/world/retail/routes?$HOUSE"

        // 2 potions × 950 / 20 kills → 95 a kill; two stops 320 yards apart (the zone is 533 yards wide): a 107 s lap,
        // so the 300 s respawn caps it at 12 laps an hour. The cave's wolf is worth nothing without skinning: no route.
        mvcGet("$routes&professions=", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.goal").value("gold"))
            .andExpect(jsonPath("$.assumptions.respawnSeconds").value(300))
            .andExpect(jsonPath("$.routes[*].mapId", contains(ZONE)))
            .andExpect(jsonPath("$.routes[0].mapName").value("Zone"))
            .andExpect(jsonPath("$.routes[0].stops", hasSize<Any>(2)))
            .andExpect(jsonPath("$.routes[0].stops[0].targets[0].refId").value(MOB))
            .andExpect(jsonPath("$.routes[0].stops[0].targets[0].perKill").value(95.0))
            .andExpect(jsonPath("$.routes[0].perLap").value(190.0))
            .andExpect(jsonPath("$.routes[0].lapSeconds").value(107))
            .andExpect(jsonPath("$.routes[0].perHour").value(2280.0))
            .andExpect(jsonPath("$.routes[0].loots").value(20))
            .andExpect(jsonPath("$.routes[0].perLoot").value(95))
            .andExpect(jsonPath("$.routes[0].wantedPerLoot").value(nullValue()))
            .andExpect(jsonPath("$.routes[0].onTheWay", hasSize<Any>(0)))
            .andExpect(jsonPath("$.routes[0].stops[0].targets[0].perLoot").value(95))
            .andExpect(jsonPath("$.routes[0].stops[0].targets[0].loots").value(20))
            .andExpect(jsonPath("$.routes[0].rating").value("good"))
        // Skinning: 400 hides × 30 / 20 kills → 600 a kill in the cave, one stop of 8 + 3 seconds.
        mvcGet("$routes&professions=skinning", actor = null)
            .andExpect(jsonPath("$.professions", contains("skinning")))
            .andExpect(jsonPath("$.routes[*].mapId", contains(CAVE, ZONE)))
            .andExpect(jsonPath("$.routes[0].lapSeconds").value(11))
            .andExpect(jsonPath("$.routes[0].perHour").value(7200.0))
            .andExpect(jsonPath("$.routes[*].perLoot", contains(600, 95)))
            .andExpect(jsonPath("$.routes[*].rating", contains("good", "ok")))
    }

    @Test
    fun `per hour is only an estimate, so a map of many cheap spots ranks below the richer loot`() {
        seedWorthPrices()
        // Ten imp spots 107 yards apart: 950 copper a lap under the respawn, 11400 an hour against the cave's 7200.
        upload(farms(impSpots = listOf(0.1, 0.3, 0.5, 0.7, 0.9).flatMap { posX -> listOf(posX to 0.2, posX to 0.8) }))

        mvcGet("/api/world/retail/routes?$HOUSE&professions=skinning", actor = null)
            .andExpect(jsonPath("$.routes[*].mapId", contains(CAVE, ZONE)))
            .andExpect(jsonPath("$.routes[*].perHour", contains(7200.0, 11400.0)))
            .andExpect(jsonPath("$.routes[*].rating", contains("good", "ok")))
    }

    @Test
    fun `signed-in callers get routes for their saved professions`() {
        seedWorthPrices()
        upload(farms())
        mvcPut("/api/profile/addon-data/settings", mapOf("preferOwnSaleRates" to true, "worldProfessions" to listOf("skinning"))).andExpect(status().isOk)

        mvcGet("/api/world/retail/routes?$HOUSE").andExpect(jsonPath("$.routes[*].mapId", contains(CAVE, ZONE)))
        mvcGet("/api/world/retail/routes?$HOUSE", actor = null).andExpect(jsonPath("$.routes[*].mapId", contains(ZONE)))
    }

    @Test
    fun `item routes go where the targets give the item, per item and hour`() {
        seedWorthPrices()
        upload(farms())
        val routes = "/api/world/retail/routes?$HOUSE&goal=item"

        mvcGet("$routes&itemId=$POTION&professions=skinning", actor = null)
            .andExpect(jsonPath("$.goal").value("item"))
            .andExpect(jsonPath("$.itemId").value(POTION))
            .andExpect(jsonPath("$.routes[*].mapId", contains(ZONE)))
            .andExpect(jsonPath("$.routes[0].stops[0].targets[0].perKill").value(0.1))
            .andExpect(jsonPath("$.routes[0].wantedPerLoot").value(closeTo(0.1, 1e-9)))
            .andExpect(jsonPath("$.routes[0].share").value(closeTo(0.1, 1e-9)))
            .andExpect(jsonPath("$.routes[0].perLoot").value(95))
            .andExpect(jsonPath("$.routes[0].perHour").value(closeTo(2.4, 1e-9)))
        mvcGet("$routes&itemId=$HIDE&professions=skinning", actor = null)
            .andExpect(jsonPath("$.routes[*].mapId", contains(CAVE)))
            .andExpect(jsonPath("$.routes[0].wantedPerLoot").value(20.0))
            .andExpect(jsonPath("$.routes[0].share").value(1.0))
            .andExpect(jsonPath("$.routes[0].perLoot").value(600))
            .andExpect(jsonPath("$.routes[0].perHour").value(240.0))
        mvcGet("$routes&itemId=$HIDE&professions=", actor = null).andExpect(jsonPath("$.routes", hasSize<Any>(0)))
    }

    @Test
    fun `routes leave out maps of mobs far above the level, and reject a bad goal or realm`() {
        seedWorthPrices()
        upload(farms(level = 30))
        val routes = "/api/world/retail/routes?$HOUSE&professions=skinning"

        mvcGet("$routes&level=27", actor = null).andExpect(jsonPath("$.routes[*].mapId", contains(CAVE, ZONE)))
        mvcGet("$routes&level=26", actor = null).andExpect(jsonPath("$.routes[*].mapId", contains(CAVE)))
        mvcGet("$routes&mapId=$ZONE", actor = null).andExpect(jsonPath("$.routes[*].mapId", contains(ZONE)))
        mvcGet("$routes&goal=item", actor = null).andExpect(status().isBadRequest)
        mvcGet("$routes&goal=xp", actor = null).andExpect(status().isBadRequest)
        mvcGet("/api/world/retail/routes?region=eu&realmSlug=nowhere", actor = null).andExpect(status().isBadRequest)
    }

    @Test
    fun `item routes list the map's nodes on the way without counting them`() {
        seedWorthPrices()
        upload(world())

        // The imp gives potions (2 in 4 kills); the vein on the zone, opened 3 times, is on the way.
        mvcGet("/api/world/retail/routes?$HOUSE&goal=item&itemId=$POTION&professions=", actor = null)
            .andExpect(jsonPath("$.routes[*].mapId", contains(ZONE)))
            .andExpect(jsonPath("$.routes[0].loots").value(4))
            .andExpect(jsonPath("$.routes[0].wantedPerLoot").value(0.5))
            .andExpect(jsonPath("$.routes[0].stops[*].targets[*].refId", contains(MOB)))
            .andExpect(jsonPath("$.routes[0].onTheWay[*].refId", contains(VEIN)))
            .andExpect(jsonPath("$.routes[0].onTheWay[0].kind").value("object"))
            .andExpect(jsonPath("$.routes[0].onTheWay[0].loots").value(3))
            .andExpect(jsonPath("$.routes[0].onTheWay[0].spots[0].x").value(0.4))
    }

    @Test
    fun `routes with under 20 loots are marked`() {
        seedWorthPrices()
        upload(world())

        mvcGet("/api/world/retail/routes?$HOUSE", actor = null)
            .andExpect(jsonPath("$.routes[*].mapId", contains(ZONE)))
            .andExpect(jsonPath("$.routes[0].rating").value("fewLoots"))
    }

    /**
     * Argent Dawn prices with the potion selling 1.5 a day, and community yields disenchanting it (a rare Vanilla
     * weapon, `d:0:3:W`) into 100 hides each.
     */
    private fun seedWorthPrices() {
        AuctionSearchTestFixtures.seedAuctionData(jdbcTemplate)
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate, soldPerDay = "1.50000000")
        jdbcTemplate.update("UPDATE item SET expansion_id = 1 WHERE id = $POTION")
        jdbcTemplate.update(
            "INSERT INTO contrib_salvage_stat (game_version_id, yield_key, result_item_id, per_input, chance, casts, inputs, players) " +
                "VALUES (1, 'd:0:3:W', $HIDE, 100, NULL, 20, 20, 3)",
        )
    }

    /** A personal import of one character with [professions] skill lines per character. */
    private fun importCharacters(
        gameVersion: String,
        vararg professions: List<Int>,
    ) {
        val characters =
            professions.mapIndexed { index, ids ->
                mapOf("name" to "Char$index", "realm" to "ArgentDawn", "faction" to "horde", "professions" to ids) +
                    if (gameVersion == "forever") mapOf("foreverRuleset" to "normal") else emptyMap()
            }
        val request =
            mapOf(
                "gameVersion" to gameVersion,
                "region" to "eu",
                "addonVersion" to "1.2.0",
                "formats" to mapOf("professions" to 1),
                "personal" to true,
                "contribute" to false,
                "characters" to characters,
            )
        mvcPost("/api/profile/addon-imports", request).andExpect(status().isCreated)
        val id = jdbcTemplate.queryForObject("SELECT MAX(id) FROM addon_import", Long::class.java)!!
        mvcPost("/api/profile/addon-imports/$id/complete").andExpect(status().isOk)
    }

    private fun hides(
        held: Int,
        amount: Int,
    ) = mapOf("itemId" to HIDE, "held" to held, "amount" to amount)

    private fun insertHideItem(
        gameVersionId: Int = 1,
        nameId: Int = HIDE,
    ) {
        jdbcTemplate.update(
            """
            INSERT INTO item (id, game_version_id, is_equippable, is_stackable, level, rank, max_count, purchase_price,
                              purchase_quantity, required_level, sell_price, name_id, is_override, media_url, item_class_id, item_subclass_id)
            VALUES (?, ?, FALSE, TRUE, 1, 1, 200, 0, 1, 1, ?, ?, FALSE, 'https://render.example/hide.jpg', 7, 706)
            """.trimIndent(),
            HIDE,
            gameVersionId,
            HIDE_VENDOR_PRICE,
            nameId,
        )
    }

    private fun loot(
        kind: String,
        id: Int,
        opened: Int,
        items: List<Map<String, Int>>,
        epoch: Int = 1,
    ) = mapOf("epoch" to epoch, "sourceKind" to kind, "sourceId" to id, "opened" to opened, "items" to items)

    /** [MOB] (level [level]) on two far spots of the zone drops potions; [OTHER_MOB] in the cave only gives skinned hides. */
    private fun farms(
        level: Int = 10,
        impSpots: List<Pair<Double, Double>> = listOf(0.2 to 0.5, 0.8 to 0.5),
    ) =
        contribution(
            "npcs" to
                listOf(
                    mapOf(
                        "npcId" to MOB,
                        "name" to "Imp",
                        "facts" to mapOf("levelMin" to level, "levelMax" to level),
                        "places" to impSpots.map { (posX, posY) -> mapOf("mapId" to ZONE, "x" to posX, "y" to posY) },
                    ),
                    mapOf("npcId" to OTHER_MOB, "name" to "Wolf", "places" to listOf(mapOf("mapId" to CAVE, "x" to 0.5, "y" to 0.5))),
                ),
            "loot" to
                listOf(
                    loot("kill", MOB, 20, listOf(mapOf("itemId" to POTION, "held" to 2, "amount" to 2))),
                    loot("kill", OTHER_MOB, 20, emptyList()),
                    loot("gather", OTHER_MOB, 20, listOf(hides(20, 400))),
                ),
        )

    /**
     * On the zone: a vendor selling hides, a trainer, a mob killed 4 times and skinned once; a vein opened 3 times
     * in the cave and on the zone; a place on a map the game files do not know.
     */
    private fun world(
        hideInKill: Boolean = false,
        pickpocket: Boolean = false,
    ): Map<String, Any> {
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
                ) +
                    listOf(
                        mapOf(
                            "epoch" to 1,
                            "sourceKind" to "pickpocket",
                            "sourceId" to MOB,
                            "opened" to 2,
                            "coin" to 50,
                            "items" to listOf(mapOf("itemId" to HIDE, "held" to 2, "amount" to 2)),
                        ),
                    ).takeIf { pickpocket }.orEmpty(),
        )
    }
}
