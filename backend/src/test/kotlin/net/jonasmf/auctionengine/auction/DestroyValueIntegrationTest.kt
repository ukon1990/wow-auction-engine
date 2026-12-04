package net.jonasmf.auctionengine.auction

import com.jayway.jsonpath.JsonPath
import net.jonasmf.auctionengine.auction.repository.DESTROY_MAX_VALUE
import net.jonasmf.auctionengine.config.MVCIntegrationTest
import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures
import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures.FOREVER_HOUSE
import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.everyItem
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant

/** Retail item 19019 is a rare weapon (disenchant group `d:0:3:W`); retail 19050 mills (`m:19050`). */
private const val GEAR = 19019
private const val HERB = 19050
private const val DISENCHANT = "d:0:3:W"
private const val MILL = "m:$HERB"
private const val VENDOR_DUST = 30000
private const val UNPRICED_SHARD = 39999
private const val PIGMENT = 39151
private const val FOREVER_DUST = 10978
private const val REALM = "region=eu&realmSlug=argent-dawn"
private const val FOREVER_REALM = "region=eu&realmSlug=forever-normal-alliance"
private const val CLASSIC_REALM = "region=eu&realmSlug=classic-dawn"

/** Destroy value on market and crafting rows and the item detail section (#148). */
class DestroyValueIntegrationTest : MVCIntegrationTest() {
    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    private val salvageTs = Instant.now().toEpochMilli()

    @BeforeEach
    fun seed() {
        AuctionSearchTestFixtures.seedAuctionData(jdbcTemplate)
        AuctionSearchTestFixtures.addCraftingData(jdbcTemplate)
        jdbcTemplate.update("UPDATE item SET expansion_id = 1 WHERE id = $GEAR")
        jdbcTemplate.update("INSERT INTO addon_collector (id, owner_subject, hash) VALUES (1, 'collector', REPEAT('a', 64))")
        jdbcTemplate.update(
            "INSERT INTO addon_import (owner_subject, game_version_id, region, addon_version, format_versions, personal, contribute, " +
                "collector_id, status) VALUES ('collector', 1, 'eu', '1', '{}', FALSE, TRUE, 1, 'complete')",
        )
        // Own yields count only results the action can give: a pigment (Inscription) mills, the dusts (Enchanting) disenchant.
        jdbcTemplate.update("INSERT INTO item_class (id) VALUES (7)")
        jdbcTemplate.update("INSERT INTO item_subclass (internal_id, class_id, subclass_id) VALUES (712, 7, 12), (716, 7, 16)")
        listOf(Triple(PIGMENT, 1, 716), Triple(VENDOR_DUST, 1, 712), Triple(FOREVER_DUST, 2, 712)).forEach { (itemId, gameVersionId, subclass) ->
            jdbcTemplate.update(
                "INSERT INTO item (id, game_version_id, is_equippable, is_stackable, level, max_count, purchase_price, purchase_quantity, " +
                    "required_level, sell_price, item_class_id, item_subclass_id) VALUES (?, ?, 0, 1, 1, 0, 0, 1, 1, 0, 7, ?)",
                itemId,
                gameVersionId,
                subclass,
            )
        }
    }

    /** Disenchanting the gear gives 2 herbs (AH 50), 1 vendor dust (7) and 1 unpriced shard per item: 95 + 7 = 102. */
    private fun communityDisenchant(casts: Int = 20) {
        communityYield(DISENCHANT, HERB, 2.0, casts)
        communityYield(DISENCHANT, VENDOR_DUST, 1.0, casts)
        communityYield(DISENCHANT, UNPRICED_SHARD, 1.0, casts)
        vendorPrice(VENDOR_DUST, 7.0)
    }

    /** Milling the herb gives 0.2 gear (AH 1000) per herb: 190. */
    private fun communityMill(casts: Int = 50) = communityYield(MILL, GEAR, 0.2, casts, inputs = casts * 5)

    @Test
    fun `market rows value a destroy after the AH cut, vendor prices without it, with the margin to the listing`() {
        communityDisenchant()

        search("sortBy=destroyMargin&sortDirection=desc&destroy=destroyable")
            .andExpect(jsonPath("$.page.totalItems").value(2))
            .andExpect(jsonPath("$.items[0].item.id").value(GEAR))
            .andExpect(jsonPath("$.items[0].listingPrice").value(900))
            .andExpect(jsonPath("$.items[0].destroyAction").value("disenchant"))
            .andExpect(jsonPath("$.items[0].destroyValue").value(102))
            .andExpect(jsonPath("$.items[0].destroyMargin").value(-798))
            .andExpect(jsonPath("$.items[0].destroySource").value("community"))
            .andExpect(jsonPath("$.items[0].destroyCasts").value(20))
            .andExpect(jsonPath("$.items[1].destroyMargin").value(-898))
    }

    @Test
    fun `below 20 casts a row names the source and casts but has no value, and sorts last both ways`() {
        communityDisenchant()
        communityMill(casts = 19)

        search("sortBy=destroyMargin&sortDirection=desc").andExpect(jsonPath("$.items[*].listingPrice", contains(900, 1000, 50)))
        search("sortBy=destroyMargin&sortDirection=asc")
            .andExpect(jsonPath("$.items[*].listingPrice", contains(1000, 900, 50)))
            .andExpect(jsonPath("$.items[2].item.id").value(HERB))
            .andExpect(jsonPath("$.items[2].destroyAction").value("mill"))
            .andExpect(jsonPath("$.items[2].destroyCasts").value(19))
            .andExpect(jsonPath("$.items[2].destroyValue").doesNotExist())
        search("destroy=destroyable").andExpect(jsonPath("$.page.totalItems").value(2))
    }

    @Test
    fun `the profitable filter keeps rows worth more destroyed than listed`() {
        communityDisenchant()
        communityMill()

        search("destroy=profitable")
            .andExpect(jsonPath("$.page.totalItems").value(1))
            .andExpect(jsonPath("$.items[0].item.id").value(HERB))
            .andExpect(jsonPath("$.items[0].destroyValue").value(190))
            .andExpect(jsonPath("$.items[0].destroyMargin").value(140))
    }

    @Test
    fun `own yields from 20 casts replace the community's while the owner prefers own data`() {
        communityMill()
        vendorPrice(PIGMENT, 950.0)
        // The gear is no milling result and is left out: 0.3 pigments × 950 = 285.
        uploadSalvageLog(casts = 20, inputs = 100, listOf(PIGMENT to 30, GEAR to 30))

        search("destroy=profitable", user)
            .andExpect(jsonPath("$.items[0].destroySource").value("own"))
            .andExpect(jsonPath("$.items[0].destroyValue").value(285))
            .andExpect(jsonPath("$.items[0].destroyCasts").value(20))
        listOf(null, otherUser).forEach { search("destroy=profitable", it).andExpect(jsonPath("$.items[0].destroyValue").value(190)) }

        mvcPut("/api/profile/addon-data/settings", mapOf("preferOwnSaleRates" to false)).andExpect(status().isOk)
        search("destroy=profitable", user).andExpect(jsonPath("$.items[0].destroySource").value("community"))
    }

    @Test
    fun `fewer than 20 own casts leave the community's yields in the rows`() {
        communityMill()
        uploadSalvageLog(casts = 19, inputs = 95, listOf(PIGMENT to 30))

        search("destroy=profitable", user).andExpect(jsonPath("$.items[0].destroySource").value("community"))
    }

    @Test
    fun `crafting rows show the destroy profit over the reagent cost, sortable and filterable`() {
        communityDisenchant()

        crafting("sortBy=destroyMargin&sortDirection=desc&destroy=profitable")
            .andExpect(jsonPath("$.page.totalItems").value(1))
            .andExpect(jsonPath("$.items[0].recipeId").value(7001))
            .andExpect(jsonPath("$.items[0].destroyAction").value("disenchant"))
            .andExpect(jsonPath("$.items[0].destroyValue").value(102))
            .andExpect(jsonPath("$.items[0].destroyMargin").value(2))
            .andExpect(jsonPath("$.items[0].destroySource").value("community"))
        jdbcTemplate.update("UPDATE contrib_salvage_stat SET per_input = 1 WHERE result_item_id = $HERB")
        crafting("destroy=profitable").andExpect(jsonPath("$.page.totalItems").value(0))
    }

    @Test
    fun `forever gear without community yields uses the researched table of its item level band`() {
        AuctionSearchTestFixtures.seedForeverHouse(jdbcTemplate)
        vendorPrice(FOREVER_DUST, 40.0, gameVersionId = 2)

        search("destroy=destroyable&query=Draught", realm = FOREVER_REALM)
            .andExpect(jsonPath("$.items[0].destroySource").value("researched"))
            .andExpect(jsonPath("$.items[0].destroyValue").value(40))
            .andExpect(jsonPath("$.items[0].destroyMargin").value(-2960))
            .andExpect(jsonPath("$.items[0].destroyCasts").doesNotExist())
        crafting("destroy=destroyable", realm = FOREVER_REALM).andExpect(jsonPath("$.items[0].destroyMargin").value(-160))
        mvcGet("/api/items/$GEAR/destroy?$FOREVER_REALM", actor = null)
            .andExpect(jsonPath("$.groupKey").value("d:0:3:W:5"))
            .andExpect(jsonPath("$.itemLevelMin").value(1))
            .andExpect(jsonPath("$.itemLevelMax").value(5))
            .andExpect(jsonPath("$.yields[0].source").value("researched"))
            .andExpect(jsonPath("$.yields[0].dataBuild").doesNotExist())
            .andExpect(jsonPath("$.yields[0].trusted").value(true))
            .andExpect(jsonPath("$.yields[0].results[0].chance").value(1.0))
    }

    @Test
    fun `item detail lists every result with its price, value and the unpriced share`() {
        communityDisenchant()

        mvcGet("/api/items/$GEAR/destroy?$REALM", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.action").value("disenchant"))
            .andExpect(jsonPath("$.groupKey").value(DISENCHANT))
            .andExpect(jsonPath("$.quality").value("RARE"))
            .andExpect(jsonPath("$.gearType").value("weapon"))
            .andExpect(jsonPath("$.itemLevelMin").doesNotExist())
            .andExpect(jsonPath("$.buyPrice").value(1000))
            .andExpect(jsonPath("$.minCasts").value(20))
            .andExpect(jsonPath("$.yields", hasSize<Any>(1)))
            .andExpect(jsonPath("$.yields[0].valuePerItem").value(102))
            .andExpect(jsonPath("$.yields[0].margin").value(-898))
            .andExpect(jsonPath("$.yields[0].unpricedShare").value(0.25))
            .andExpect(jsonPath("$.yields[0].results[*].itemId", contains(HERB, VENDOR_DUST, UNPRICED_SHARD)))
            .andExpect(jsonPath("$.yields[0].results[0].priceSource").value("ah"))
            .andExpect(jsonPath("$.yields[0].results[0].value").value(95.0))
            .andExpect(jsonPath("$.yields[0].results[1].priceSource").value("vendor"))
            .andExpect(jsonPath("$.yields[0].results[1].value").value(7.0))
            .andExpect(jsonPath("$.yields[0].results[2].price").doesNotExist())
    }

    @Test
    fun `item detail shows the owner's yields first and the community's beside them, to the owner only`() {
        communityMill()
        jdbcTemplate.update("UPDATE contrib_salvage_stat SET build_scope = 'olderOnly', build = '1.59.0'")
        uploadSalvageLog(casts = 20, inputs = 100, listOf(PIGMENT to 30))

        mvcGet("/api/items/$HERB/destroy?$REALM", user)
            .andExpect(jsonPath("$.action").value("mill"))
            // Only community yields have a patch rule.
            .andExpect(jsonPath("$.yields[0].dataBuild").doesNotExist())
            .andExpect(jsonPath("$.yields[1].dataBuild.scope").value("olderOnly"))
            .andExpect(jsonPath("$.yields[1].dataBuild.build").value("1.59.0"))
            .andExpect(jsonPath("$.yields[*].source", contains("own", "community")))
            .andExpect(jsonPath("$.yields[0].inputsPerCast").value(5.0))
            .andExpect(jsonPath("$.yields[0].players").value(1))
            .andExpect(jsonPath("$.yields[0].results[0].perInput").value(0.3))
            .andExpect(jsonPath("$.yields[0].results[0].perCast").value(1.5))
            .andExpect(jsonPath("$.yields[0].results[0].chance").doesNotExist())
            .andExpect(jsonPath("$.yields[1].valuePerItem").value(190))
        listOf(null, otherUser, admin).forEach {
            mvcGet("/api/items/$HERB/destroy?$REALM", it).andExpect(jsonPath("$.yields[*].source", contains("community")))
        }
    }

    @Test
    fun `item detail answers 404 without yields or realm`() {
        communityMill(casts = 3)
        mvcGet("/api/items/$HERB/destroy?$REALM", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.yields[0].trusted").value(false))
            .andExpect(jsonPath("$.yields[0].casts").value(3))
        mvcGet("/api/items/$GEAR/destroy?$REALM", actor = null).andExpect(status().isNotFound)
        mvcGet("/api/items/$HERB/destroy?region=eu&realmSlug=nowhere", actor = null).andExpect(status().isNotFound)
    }

    @Test
    fun `filters offer the destroy filter`() {
        listOf("auctions/search", "crafting").forEach { path ->
            mvcGet("/api/$path/filters?$REALM", actor = null)
                .andExpect(jsonPath("$.filters[?(@.id == 'destroy')].options[*].id", contains("destroyable", "profitable")))
        }
    }

    @Test
    fun `own disenchant yields group retail gear by expansion, quality and type`() {
        communityDisenchant()
        uploadSalvageLog(casts = 20, inputs = 20, listOf(VENDOR_DUST to 40), action = "disenchant", itemId = GEAR)

        search("destroy=destroyable&query=Healing", user)
            .andExpect(jsonPath("$.items[0].destroySource").value("own"))
            .andExpect(jsonPath("$.items[0].destroyValue").value(14))
    }

    @Test
    fun `own forever disenchant yields use the item level band and beat the researched table`() {
        AuctionSearchTestFixtures.seedForeverHouse(jdbcTemplate)
        vendorPrice(FOREVER_DUST, 40.0, gameVersionId = 2)
        uploadSalvageLog(casts = 20, inputs = 20, listOf(FOREVER_DUST to 40), action = "disenchant", itemId = GEAR, gameVersion = "forever")

        search("destroy=destroyable&query=Draught", user, realm = FOREVER_REALM)
            .andExpect(jsonPath("$.items[0].destroySource").value("own"))
            .andExpect(jsonPath("$.items[0].destroyValue").value(80))
        mvcGet("/api/items/$GEAR/destroy?$FOREVER_REALM", user)
            .andExpect(jsonPath("$.groupKey").value("d:0:3:W:5"))
            .andExpect(jsonPath("$.yields[*].source", contains("own", "researched")))
    }

    @Test
    fun `a re-upload replaces an event's results, summing repeated items, and deleting it keeps the yields readable`() {
        vendorPrice(PIGMENT, 50.0)
        uploadSalvageLog(casts = 20, inputs = 100, listOf(PIGMENT to 30))
        val second = uploadSalvageLog(casts = 20, inputs = 100, listOf(PIGMENT to 20, PIGMENT to 20))

        // 40 pigments from 100: 0.4 × 50 = 20, without the first upload's 30.
        mvcGet("/api/items/$HERB/destroy?$REALM", user)
            .andExpect(jsonPath("$.yields[0].source").value("own"))
            .andExpect(jsonPath("$.yields[0].casts").value(20))
            .andExpect(jsonPath("$.yields[0].valuePerItem").value(20))
        mvcDelete("/api/profile/addon-imports/$second").andExpect(status().isNoContent)
        mvcGet("/api/items/$HERB/destroy?$REALM", user).andExpect(jsonPath("$.yields[0].valuePerItem").value(20))
        mvcGet("/api/profile/addon-data/items/$HERB?gameVersion=retail").andExpect(jsonPath("$.salvage", hasSize<Any>(1)))
    }

    @Test
    fun `an item that both mills and prospects shows the action worth more`() {
        communityMill()
        communityYield("p:$HERB", GEAR, 0.3, casts = 50, inputs = 250)

        search("destroy=profitable")
            .andExpect(jsonPath("$.items[0].destroyAction").value("prospect"))
            .andExpect(jsonPath("$.items[0].destroyValue").value(285))
        mvcGet("/api/items/$HERB/destroy?$REALM", actor = null).andExpect(jsonPath("$.groupKey").value("p:$HERB"))
    }

    @Test
    fun `one player's community yields give a value from 20 casts`() {
        communityYield(MILL, GEAR, 0.2, casts = 20, inputs = 100, players = 1)

        search("destroy=profitable")
            .andExpect(jsonPath("$.items[0].destroySource").value("community"))
            .andExpect(jsonPath("$.items[0].destroyValue").value(190))
    }

    @Test
    fun `implausible yields are capped instead of overflowing the value`() {
        communityDisenchant()
        jdbcTemplate.update("UPDATE contrib_salvage_stat SET per_input = 1e18 WHERE result_item_id = $HERB")

        search("sortBy=destroyMargin&sortDirection=desc").andExpect(jsonPath("$.items[0].destroyValue").value(DESTROY_MAX_VALUE))
        crafting("sortBy=destroyMargin&sortDirection=desc").andExpect(jsonPath("$.items[0].destroyValue").value(DESTROY_MAX_VALUE))
        mvcGet("/api/items/$GEAR/destroy?$REALM", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.yields[0].valuePerItem").value(DESTROY_MAX_VALUE))
    }

    @Test
    fun `an AH price above 3 times the usual price is capped in destroy values, one within it is not`() {
        communityDisenchant()
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate, itemId = HERB, marketValue = 20)
        mvcGet("/api/items/$GEAR/destroy?$REALM", actor = null)
            .andExpect(jsonPath("$.yields[0].valuePerItem").value(102))
            .andExpect(jsonPath("$.yields[0].results[0].priceCapped").value(false))

        // 2 herbs × 30 (3 × 10) × 0.95 + 7 = 64.
        jdbcTemplate.update("UPDATE tsm_region_metric SET market_value = 10")
        search("destroy=destroyable&sortBy=destroyMargin&sortDirection=desc").andExpect(jsonPath("$.items[0].destroyValue").value(64))
        mvcGet("/api/items/$GEAR/destroy?$REALM", actor = null)
            .andExpect(jsonPath("$.yields[0].valuePerItem").value(64))
            .andExpect(jsonPath("$.yields[0].results[0].price").value(30))
            .andExpect(jsonPath("$.yields[0].results[0].priceSource").value("ah"))
            .andExpect(jsonPath("$.yields[0].results[0].priceCapped").value(true))
    }

    @Test
    fun `MoP Classic has no destroy values, filter or sort`() {
        AuctionSearchTestFixtures.seedClassicRealm(jdbcTemplate)
        communityDisenchant()
        communityMill()
        val ids = { query: String ->
            JsonPath.read<List<Int>>(search(query, realm = CLASSIC_REALM).andReturn().response.contentAsString, "$.items[*].item.id")
        }

        assertThat(ids("destroy=profitable&sortBy=destroyMargin&sortDirection=desc")).isNotEmpty.isEqualTo(ids("sortBy=itemName&sortDirection=desc"))
        search("destroy=profitable&sortBy=destroyMargin", realm = CLASSIC_REALM).andExpect(jsonPath("$.items[*].destroyAction", everyItem(nullValue())))
        crafting("destroy=profitable&sortBy=destroyMargin", realm = CLASSIC_REALM).andExpect(jsonPath("$.items[*].destroyAction", everyItem(nullValue())))
        listOf("auctions/search", "crafting").forEach { path ->
            mvcGet("/api/$path/filters?$CLASSIC_REALM", actor = null).andExpect(jsonPath("$.filters[?(@.id == 'destroy')]", hasSize<Any>(0)))
        }
        mvcGet("/api/items/$HERB/destroy?$CLASSIC_REALM", actor = null).andExpect(status().isNotFound)
    }

    private fun search(
        query: String,
        actor: Actor? = null,
        realm: String = REALM,
    ) = mvcGet("/api/auctions/search?$realm&$query", actor).andExpect(status().isOk)

    private fun crafting(
        query: String,
        realm: String = REALM,
    ) = mvcGet("/api/crafting/search?$realm&includeUnlisted=true&$query", actor = null).andExpect(status().isOk)

    private fun communityYield(
        key: String,
        resultItemId: Int,
        perInput: Double,
        casts: Int,
        inputs: Int = casts,
        players: Int = 3,
    ) = jdbcTemplate.update(
        "INSERT INTO contrib_salvage_stat (game_version_id, yield_key, result_item_id, per_input, chance, casts, inputs, players) " +
            "VALUES (1, ?, ?, ?, NULL, ?, ?, ?)",
        key,
        resultItemId,
        perInput,
        casts,
        inputs,
        players,
    )

    private fun vendorPrice(
        itemId: Int,
        price: Double,
        gameVersionId: Int = 1,
    ) = jdbcTemplate.update(
        "INSERT INTO contrib_vendor_item (collector_id, game_version_id, npc_id, item_id, price, seen_at, import_id) " +
            "VALUES (1, ?, 1, ?, ?, 1, (SELECT MAX(id) FROM addon_import))",
        gameVersionId,
        itemId,
        price,
    )

    /**
     * Completes an import of the user's salvage log: one entry destroying [inputs] of [itemId] in [casts] casts into
     * [results] (item to quantity); returns the import id. The same arguments upload the same entry again.
     */
    private fun uploadSalvageLog(
        casts: Int,
        inputs: Int,
        results: List<Pair<Int, Int>>,
        action: String = "mill",
        itemId: Int = HERB,
        gameVersion: String = "retail",
    ): Long {
        val character = mapOf("name" to "Crafter", "realm" to "ArgentDawn", "faction" to "horde")
        val upload =
            mapOf(
                "gameVersion" to gameVersion,
                "region" to "eu",
                "addonVersion" to "1.2.0",
                "formats" to mapOf("personal" to 1),
                "personal" to true,
                "contribute" to false,
                "characters" to listOf(if (gameVersion == "forever") character + ("foreverRuleset" to "normal") else character),
            )
        mvcPost("/api/profile/addon-imports", upload).andExpect(status().isCreated)
        val id = jdbcTemplate.queryForObject("SELECT MAX(id) FROM addon_import", Long::class.java)!!
        val entry =
            mapOf(
                "character" to "Crafter-ArgentDawn",
                "ts" to salvageTs,
                "action" to action,
                "itemId" to itemId,
                "inputs" to inputs,
                "casts" to casts,
                "results" to results.map { (resultId, quantity) -> mapOf("itemId" to resultId, "quantity" to quantity) },
            )
        val section = mapOf("holdings" to emptyList<Any>(), "warbandBank" to emptyList<Any>(), "ledgerEvents" to emptyList<Any>(), "income" to emptyList<Any>(), "salvageLog" to listOf(entry))
        mvcPut("/api/profile/addon-imports/$id/personal", section).andExpect(status().isNoContent)
        mvcPost("/api/profile/addon-imports/$id/complete").andExpect(status().isOk)
        return id
    }
}
