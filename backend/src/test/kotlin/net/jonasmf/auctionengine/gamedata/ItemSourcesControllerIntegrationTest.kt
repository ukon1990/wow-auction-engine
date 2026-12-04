package net.jonasmf.auctionengine.gamedata

import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

private const val ITEM = 100
private const val ORE = 200
private const val VENDOR = 7
private const val MOB = 8
private const val VEIN = 9

class ItemSourcesControllerIntegrationTest : ContributionMvcTest() {
    private val sources = "/api/items/$ITEM/sources"

    @Test
    fun `nothing contributed gives empty sections, also to anonymous callers`() {
        mvcGet("$sources?gameVersion=retail", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contributors").value(0))
            .andExpect(jsonPath("$.soldBy", hasSize<Any>(0)))
            .andExpect(jsonPath("$.droppedBy", hasSize<Any>(0)))
            .andExpect(jsonPath("$.salvage", hasSize<Any>(0)))
            .andExpect(jsonPath("$.taughtBy", hasSize<Any>(0)))
            .andExpect(jsonPath("$.places", hasSize<Any>(0)))
    }

    @Test
    fun `two collectors' data adds up, with the newest vendor price and name`() {
        insertItem(ITEM, "Copper Bar")
        insertItem(ORE, "Copper Ore")
        jdbcTemplate.update(
            "INSERT INTO locale (id, en_gb, en_us, source_type, source_key, source_field) VALUES (900, 'Tradeskill', 'Tradeskill', 'ITEM_CLASS', '7', 'name')",
        )
        jdbcTemplate.update("INSERT INTO item_class (id, name_id) VALUES (7, 900)")
        jdbcTemplate.update("UPDATE item SET item_class_id = 7 WHERE id = $ORE")
        // Metal & Stone, so gathering it from a corpse (mining) counts.
        jdbcTemplate.update("INSERT INTO item_subclass (internal_id, class_id, subclass_id) VALUES (707, 7, 7)")
        jdbcTemplate.update("UPDATE item SET item_class_id = 7, item_subclass_id = 707 WHERE id = $ITEM")
        upload(section(price = 12.4, seenAt = 100, opened = 10, held = 4, casts = 5, npcName = "Old name"))
        upload(section(price = 15.6, seenAt = 200, opened = 30, held = 6, casts = 7, npcName = "Vendor"), otherUser, "other-collector")
        jdbcTemplate.update("INSERT INTO npc_portrait (npc_id, game_version_id, media_url) VALUES ($VENDOR, 1, 's3/npc/$VENDOR.jpg'), ($MOB, 1, 's3/npc/$MOB.jpg')")

        mvcGet("$sources?gameVersion=retail&locale=en_US", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value("Copper Bar"))
            .andExpect(jsonPath("$.contributors").value(2))
            .andExpect(jsonPath("$.soldBy", hasSize<Any>(1)))
            .andExpect(jsonPath("$.soldBy[0].npcId").value(VENDOR))
            .andExpect(jsonPath("$.soldBy[0].npcName").value("Vendor"))
            .andExpect(jsonPath("$.soldBy[0].npcPortraitUrl").value("s3/npc/$VENDOR.jpg"))
            .andExpect(jsonPath("$.taughtBy[0].npcPortraitUrl").value("s3/npc/$VENDOR.jpg"))
            .andExpect(jsonPath("$.droppedBy[?(@.sourceKind == 'kill')].sourcePortraitUrl", contains("s3/npc/$MOB.jpg")))
            .andExpect(jsonPath("$.droppedBy[?(@.sourceKind == 'object')].sourcePortraitUrl", contains(nullValue())))
            .andExpect(jsonPath("$.soldBy[0].price").value(16))
            .andExpect(jsonPath("$.soldBy[0].players").value(2))
            .andExpect(jsonPath("$.droppedBy", hasSize<Any>(3)))
            .andExpect(jsonPath("$.droppedBy[?(@.sourceKind == 'kill')].sourceId", contains(MOB)))
            .andExpect(jsonPath("$.droppedBy[?(@.sourceKind == 'kill')].sourceName", contains("Mob")))
            // Two epochs per collector: 10 + 1 and 30 + 1 loots.
            .andExpect(jsonPath("$.droppedBy[?(@.sourceKind == 'kill')].opened", contains(42)))
            .andExpect(jsonPath("$.droppedBy[?(@.sourceKind == 'kill')].held", contains(10)))
            .andExpect(jsonPath("$.droppedBy[?(@.sourceKind == 'kill')].amount", contains(20)))
            .andExpect(jsonPath("$.droppedBy[?(@.sourceKind == 'kill')].players", contains(2)))
            // Gathering is skinning a creature's corpse; nodes and chests are objects.
            .andExpect(jsonPath("$.droppedBy[?(@.sourceKind == 'gather')].sourceName", contains("Mob")))
            .andExpect(jsonPath("$.droppedBy[?(@.sourceKind == 'object')].sourceName", contains("Ore vein")))
            .andExpect(jsonPath("$.salvage", hasSize<Any>(1)))
            .andExpect(jsonPath("$.salvage[0].action").value("prospect"))
            .andExpect(jsonPath("$.salvage[0].key").value("p:$ORE"))
            .andExpect(jsonPath("$.salvage[0].inputItemId").value(ORE))
            .andExpect(jsonPath("$.salvage[0].inputName").value("Copper Ore"))
            .andExpect(jsonPath("$.salvage[0].inputItemClass").value("Tradeskill"))
            .andExpect(jsonPath("$.salvage[0].inputItemSubclass").value(nullValue()))
            .andExpect(jsonPath("$.salvage[0].inputMediaUrl").value("https://render.example/$ORE.jpg"))
            .andExpect(jsonPath("$.salvage[0].casts").value(12))
            .andExpect(jsonPath("$.salvage[0].amount").value(12))
            .andExpect(jsonPath("$.salvage[0].players").value(2))
            .andExpect(jsonPath("$.taughtBy", hasSize<Any>(2)))
            .andExpect(jsonPath("$.taughtBy[0].npcId").value(VENDOR))
            .andExpect(jsonPath("$.taughtBy[0].kind").value("taught"))
            .andExpect(jsonPath("$.taughtBy[0].cost").value(500))
            .andExpect(jsonPath("$.taughtBy[1].kind").value("recipeItem"))
            .andExpect(jsonPath("$.taughtBy[1].players").value(2))
            .andExpect(jsonPath("$.places", hasSize<Any>(3)))
    }

    @Test
    fun `retail and forever data stay separate`() {
        upload(section(opened = 10))
        upload(section(opened = 3), gameVersion = "forever")

        mvcGet("$sources?gameVersion=forever", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contributors").value(1))
            .andExpect(jsonPath("$.droppedBy[?(@.sourceKind == 'kill')].opened", contains(4)))
            .andExpect(jsonPath("$.soldBy[0].players").value(1))
    }

    @Test
    fun `two addon installs of one account count as one player`() {
        upload(section(), collectorId = "install-1")
        upload(section(), collectorId = "install-2")

        mvcGet("$sources?gameVersion=retail", actor = null)
            .andExpect(jsonPath("$.contributors").value(1))
            .andExpect(jsonPath("$.soldBy[0].players").value(1))
            .andExpect(jsonPath("$.taughtBy[?(@.kind == 'recipeItem')].players", contains(1)))
            .andExpect(jsonPath("$.droppedBy[?(@.sourceKind == 'kill')].players", contains(1)))
            .andExpect(jsonPath("$.salvage[0].players").value(1))
    }

    @Test
    fun `unsupported game versions are rejected`() {
        mvcGet("$sources?gameVersion=classic", actor = null).andExpect(status().isBadRequest)
        mvcGet("/api/maps/classic?ids=1", actor = null).andExpect(status().isBadRequest)
        mvcGet("/api/maps/classic/1/picture", actor = null).andExpect(status().isBadRequest)
    }

    /** A vendor selling the item; a mob dropping it (two epochs) and skinned for it; an ore vein; and prospecting. */
    private fun section(
        price: Double = 12.5,
        seenAt: Long = 100,
        opened: Int = 10,
        held: Int = 4,
        casts: Int = 5,
        npcName: String = "Vendor",
    ): Map<String, Any> {
        val place = { left: Double -> listOf(mapOf("mapId" to 2248, "x" to left, "y" to 0.5)) }
        val loot = { epoch: Int, kind: String, id: Int, count: Int ->
            mapOf(
                "epoch" to epoch,
                "sourceKind" to kind,
                "sourceId" to id,
                "opened" to count,
                // Gathering gives more than the kills, or it would only be a copy of their loot.
                "items" to
                    listOf(mapOf("itemId" to ITEM, "held" to held, "amount" to if (kind == "gather") held * 3 else held * 2))
                        .takeIf { epoch == 3 }
                        .orEmpty(),
            )
        }
        return mapOf(
            "npcs" to
                listOf(
                    mapOf("npcId" to VENDOR, "name" to npcName, "places" to place(0.1)),
                    mapOf("npcId" to MOB, "name" to "Mob", "places" to place(0.2)),
                ),
            "objects" to listOf(mapOf("objectId" to VEIN, "name" to "Ore vein", "places" to place(0.3))),
            "vendorItems" to listOf(mapOf("npcId" to VENDOR, "itemId" to ITEM, "price" to price, "seenAt" to seenAt)),
            "trainers" to
                listOf(
                    mapOf("npcId" to VENDOR, "skillLineId" to 186, "service" to "Copper Bar", "kind" to "taught", "cost" to 500, "seenAt" to 1),
                ),
            "recipeItems" to listOf(mapOf("recipeName" to "Smelt Copper", "itemId" to ITEM)),
            "loot" to
                listOf(loot(2, "kill", MOB, 1), loot(3, "kill", MOB, opened), loot(3, "gather", MOB, 1), loot(3, "object", VEIN, 1)),
            "yields" to
                listOf(
                    mapOf("epoch" to 3, "key" to "p:$ORE", "casts" to casts, "items" to listOf(mapOf("itemId" to ITEM, "amount" to 6))),
                ),
            "sales" to emptyList<Any>(),
        )
    }

    private fun insertItem(
        id: Int,
        name: String,
    ) {
        jdbcTemplate.update(
            "INSERT INTO locale (id, en_gb, en_us, source_type, source_key, source_field) VALUES (?, ?, ?, 'ITEM', ?, 'name')",
            id,
            name,
            name,
            "1:$id",
        )
        jdbcTemplate.update(
            """
            INSERT INTO item (
                id, game_version_id, is_equippable, is_stackable, level, rank, max_count, purchase_price,
                purchase_quantity, required_level, sell_price, name_id, is_override, media_url
            ) VALUES (?, 1, FALSE, TRUE, 1, 1, 200, 0, 1, 1, 0, ?, FALSE, ?)
            """.trimIndent(),
            id,
            id,
            "https://render.example/$id.jpg",
        )
    }
}
