package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.generated.model.DashboardDefinition
import net.jonasmf.auctionengine.generated.model.DashboardPreviewRequest
import net.jonasmf.auctionengine.generated.model.DashboardRule
import net.jonasmf.auctionengine.generated.model.DashboardRule.Condition
import net.jonasmf.auctionengine.generated.model.DashboardRuleGroup
import net.jonasmf.auctionengine.generated.model.DashboardSort
import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.hasItem
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.cache.CacheManager
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** Market rows of the fixture: Healing Potion at 1000 (realm) and 900 (commodity), Peacebloom at 50. */
class DashboardControllerTest : DashboardApiTestBase() {
    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    private lateinit var cacheManager: CacheManager

    @BeforeEach
    fun seed() {
        AuctionSearchTestFixtures.seedAuctionData(jdbcTemplate)
        AuctionSearchTestFixtures.addCraftingData(jdbcTemplate)
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate)
        jdbcTemplate.update("UPDATE tsm_region_metric SET market_value = 950")
    }

    @ParameterizedTest(name = "{0} {1} {2} matches {3} rows")
    @CsvSource(
        "price, GT, 900, 1",
        "price, GE, 900, 2",
        "price, EQ, 900, 1",
        "price, LE, 900, 2",
        "price, LT, 900, 1",
        "price, NE, 900, 2",
        "item, CONTAINS, heal, 2",
        "item, NOT_CONTAINS, heal, 1",
        "item, EQ, Peacebloom, 1",
        "tsmMarketValue, EQ, 950, 2",
        "tsmMarketValue, NE, 950, 1",
        "marketValue, LT, 900, 2",
    )
    fun `each condition with a value target filters the market rows`(
        field: String,
        condition: Condition,
        value: String,
        expected: Int,
    ) {
        preview(listOf(dashboardRule(field, condition, value = value)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.page.totalItems").value(expected))
            .andExpect(jsonPath("$.problems").isEmpty)
    }

    @ParameterizedTest(name = "{0} {1} {2} matches {3} rows")
    @CsvSource(
        "itemQuality, EQ, 3, 3",
        "itemClass, NE, 2, 0",
        "itemSubclass, EQ, 501, 3",
        "itemSubclass, EQ, 7, 0",
        "expansion, EQ, 2, 1",
    )
    fun `enum rules match option ids for a signed-in viewer`(
        field: String,
        condition: Condition,
        value: String,
        expected: Int,
    ) {
        jdbcTemplate.update("UPDATE item SET expansion_id = 2 WHERE id = 19050")

        preview(listOf(dashboardRule(field, condition, value = value)), actor = user)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.page.totalItems").value(expected))
            .andExpect(jsonPath("$.problems").isEmpty)
    }

    @Test
    fun `a MoP Classic realm previews its own listings without TSM fields`() {
        AuctionSearchTestFixtures.seedClassicRealm(jdbcTemplate)

        // Classic has no catalogue entry for these items, so names fall back to "Item #<id>" as in the search.
        preview(listOf(dashboardRule("item", Condition.CONTAINS, value = "Item #19050")), realm = "classic-dawn")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.page.totalItems").value(1))
            .andExpect(jsonPath("$.marketRows[0].listingPrice").value(50))
        preview(listOf(dashboardRule("tsmMarketValue", Condition.GT, value = "1")), realm = "classic-dawn")
            .andExpect(jsonPath("$.problems[0].code").value("fieldUnavailable"))
    }

    @Test
    fun `a field target compares against another field scaled by its percent`() {
        // Peacebloom has no TSM metric, so it never matches; the market value is 950.
        preview(listOf(dashboardRule("price", Condition.LT, target = "tsmMarketValue", percent = null)))
            .andExpect(jsonPath("$.page.totalItems").value(1))
            .andExpect(jsonPath("$.marketRows[0].listingPrice").value(900))
        preview(listOf(dashboardRule("price", Condition.LT, target = "tsmMarketValue", percent = 110)))
            .andExpect(jsonPath("$.page.totalItems").value(2))
        // ne also matches Peacebloom, whose market value is missing.
        preview(listOf(dashboardRule("price", Condition.NE, target = "tsmMarketValue", percent = null)))
            .andExpect(jsonPath("$.page.totalItems").value(3))
    }

    @Test
    fun `groups are joined by OR and sorted by the dashboard sort`() {
        preview(
            listOf(dashboardRule("price", Condition.LT, value = "100")),
            listOf(dashboardRule("price", Condition.GT, value = "950")),
            sort = DashboardSort("price", DashboardSort.Direction.DESC),
        ).andExpect(jsonPath("$.page.totalItems").value(2))
            .andExpect(jsonPath("$.marketRows[0].listingPrice").value(1_000))
            .andExpect(jsonPath("$.marketRows[1].listingPrice").value(50))
    }

    @Test
    fun `a TSM field on a Forever house is unavailable instead of matching nothing`() {
        AuctionSearchTestFixtures.seedForeverHouse(jdbcTemplate)

        preview(listOf(dashboardRule("tsmMarketValue", Condition.GT, value = "1")), realm = "forever-normal-alliance")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.marketRows").doesNotExist())
            .andExpect(jsonPath("$.page.totalItems").value(0))
            .andExpect(jsonPath("$.problems[0].code").value("fieldUnavailable"))
            .andExpect(jsonPath("$.problems[0].field").value("tsmMarketValue"))
    }

    @Test
    fun `sale rate and sold per day take TSM where present and else our own estimate, on every game version`() {
        AuctionSearchTestFixtures.seedForeverHouse(jdbcTemplate)
        // 70 sold in 14 days: 5 a day at a 100 % sale rate; Healing Potion's TSM metric (25 %, 1.5 a day) wins.
        AuctionSearchTestFixtures.seedSales(jdbcTemplate, sold = 70, unsold = 0)

        preview(listOf(dashboardRule("soldPerDay", Condition.GE, value = "5")))
            .andExpect(jsonPath("$.problems").isEmpty)
            .andExpect(jsonPath("$.marketRows[*].item.name", contains("Peacebloom")))
        preview(listOf(dashboardRule("saleRate", Condition.LT, value = "50")))
            .andExpect(jsonPath("$.page.totalItems").value(2))
        preview(listOf(dashboardRule("saleRate", Condition.EQ, value = "100")), realm = "forever-normal-alliance")
            .andExpect(jsonPath("$.problems").isEmpty)
            .andExpect(jsonPath("$.marketRows[*].item.name", hasItem("Forever Herb")))
    }

    @Test
    fun `known recipe needs a signed-in viewer`() {
        val known = listOf(dashboardRule("knownRecipe", Condition.EQ, value = "false"))

        preview(known, source = DashboardDefinition.Source.CRAFTING, actor = null)
            .andExpect(jsonPath("$.problems[0].code").value("fieldUnavailable"))
            .andExpect(jsonPath("$.craftingRows").doesNotExist())
        preview(known, source = DashboardDefinition.Source.CRAFTING, actor = user)
            .andExpect(jsonPath("$.problems").isEmpty)
            .andExpect(jsonPath("$.craftingRows[0].recipeId").value(7001))
            .andExpect(jsonPath("$.craftingRows[0].profitCopper").value(900))
    }

    @Test
    fun `known recipe matches recipes of the viewer's profession profiles`() {
        val known = listOf(dashboardRule("knownRecipe", Condition.EQ, value = "true"))
        preview(known, source = DashboardDefinition.Source.CRAFTING, actor = user).andExpect(jsonPath("$.page.totalItems").value(0))

        seedAlchemyProfile(user.subject)

        preview(known, source = DashboardDefinition.Source.CRAFTING, actor = user)
            .andExpect(jsonPath("$.page.totalItems").value(1))
            .andExpect(jsonPath("$.craftingRows[0].recipeId").value(7001))
        preview(known, source = DashboardDefinition.Source.CRAFTING, actor = admin).andExpect(jsonPath("$.page.totalItems").value(0))
    }

    @Test
    fun `market rows sorted by item follow the item name`() {
        preview(sort = DashboardSort("item", DashboardSort.Direction.ASC))
            .andExpect(jsonPath("$.marketRows[*].item.name").value(contains("Healing Potion", "Healing Potion", "Peacebloom")))
        preview(sort = DashboardSort("item", DashboardSort.Direction.DESC))
            .andExpect(jsonPath("$.marketRows[*].item.name").value(contains("Peacebloom", "Healing Potion", "Healing Potion")))
    }

    @Test
    fun `crafting rows follow the dashboard sort`() {
        AuctionSearchTestFixtures.addRecipeWithReagentPricedOnlyOnCommodityAh(jdbcTemplate)
        val crafting = DashboardDefinition.Source.CRAFTING

        preview(source = crafting, sort = DashboardSort("item", DashboardSort.Direction.ASC))
            .andExpect(jsonPath("$.craftingRows[*].recipeId").value(contains(7001, 7003)))
        preview(source = crafting, sort = DashboardSort("item", DashboardSort.Direction.DESC))
            .andExpect(jsonPath("$.craftingRows[*].recipeId").value(contains(7003, 7001)))
    }

    @Test
    fun `crafting rules filter on profit and ROI`() {
        val profitable = listOf(dashboardRule("profit", Condition.GE, value = "900"), dashboardRule("roi", Condition.GT, value = "100"))

        preview(profitable, source = DashboardDefinition.Source.CRAFTING, sort = DashboardSort("profit", DashboardSort.Direction.DESC))
            .andExpect(jsonPath("$.source").value("crafting"))
            .andExpect(jsonPath("$.page.totalItems").value(1))
        preview(listOf(dashboardRule("profit", Condition.GT, value = "900")), source = DashboardDefinition.Source.CRAFTING)
            .andExpect(jsonPath("$.page.totalItems").value(0))
    }

    @Test
    fun `crafting rules filter on the output's sale rate and sold per day`() {
        val crafting = DashboardDefinition.Source.CRAFTING
        val bySoldPerDay = DashboardSort("soldPerDay", DashboardSort.Direction.DESC)

        // Healing Potion's TSM metric: 25 % and 1.5 a day.
        preview(listOf(dashboardRule("saleRate", Condition.EQ, value = "25")), source = crafting, sort = bySoldPerDay)
            .andExpect(jsonPath("$.problems").isEmpty)
            .andExpect(jsonPath("$.craftingRows[*].recipeId", hasItem(7001)))
        preview(listOf(dashboardRule("soldPerDay", Condition.GT, value = "1.5")), source = crafting)
            .andExpect(jsonPath("$.page.totalItems").value(0))
    }

    @Test
    fun `a group with a problem is left out while another group still returns rows`() {
        preview(
            listOf(
                dashboardRule("bogus", Condition.GT, value = "1"),
                dashboardRule("price", Condition.GT, value = "lots"),
                dashboardRule("price", Condition.GT, value = "1", target = "quantity"),
                DashboardRule("price", Condition.GT, net.jonasmf.auctionengine.generated.model.DashboardRuleTarget()),
                dashboardRule("price", Condition.CONTAINS, value = "1"),
            ),
            emptyList(),
            listOf(dashboardRule("price", Condition.EQ, value = "50")),
        ).andExpect(jsonPath("$.page.totalItems").value(1))
            .andExpect(jsonPath("$.marketRows[0].item.name").value("Peacebloom"))
            .andExpect(jsonPath("$.problems.length()").value(6))
            .andExpect(jsonPath("$.problems[0].code").value("unknownField"))
            .andExpect(jsonPath("$.problems[0].field").value("bogus"))
            .andExpect(jsonPath("$.problems[1].code").value("invalidValue"))
            .andExpect(jsonPath("$.problems[1].rule").value(1))
            .andExpect(jsonPath("$.problems[2].code").value("invalidValue"))
            .andExpect(jsonPath("$.problems[3].code").value("invalidValue"))
            .andExpect(jsonPath("$.problems[4].code").value("invalidValue"))
            .andExpect(jsonPath("$.problems[5].group").value(1))
            .andExpect(jsonPath("$.problems[5].rule").doesNotExist())
    }

    @Test
    fun `hostile values are bound safely`() {
        preview(listOf(dashboardRule("item", Condition.EQ, value = "'; DROP TABLE dashboard; --")))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.page.totalItems").value(0))
        // An unescaped % would match every item.
        preview(listOf(dashboardRule("item", Condition.CONTAINS, value = "%")))
            .andExpect(jsonPath("$.page.totalItems").value(0))
        mvcGet("/api/dashboards/${saved(user, isPublic = true)}/rows?region=eu&realmSlug=argent-dawn", actor = null)
            .andExpect(status().isOk)
    }

    @Test
    fun `marketValue falls back to the cheapest listing price without a p25`() {
        jdbcTemplate.update("UPDATE auction SET p25 = NULL WHERE item_id = 19050")

        preview(listOf(dashboardRule("marketValue", Condition.EQ, value = "50")))
            .andExpect(jsonPath("$.problems").isEmpty)
            .andExpect(jsonPath("$.marketRows[*].item.name", contains("Peacebloom")))
    }

    @Test
    fun `lists the fields of each source`() {
        mvcGet("/api/dashboards/fields?source=market", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[?(@.id == 'tsmMarketValue')].gameVersions[0]").value("retail"))
            .andExpect(jsonPath("$[?(@.id == 'marketValue')].gameVersions[2]").value("classic"))
            .andExpect(jsonPath("$[?(@.id == 'itemQuality')].options[0].name").value("Rare"))
            .andExpect(jsonPath("$[?(@.id == 'item')].conditions[*]").value(hasItem("contains")))
        mvcGet("/api/dashboards/fields?source=crafting&locale=de_DE", user)
            .andExpect(jsonPath("$[?(@.id == 'knownRecipe')].requiresSignIn").value(true))
            .andExpect(jsonPath("$[?(@.id == 'knownRecipe')].sortable").value(false))
            .andExpect(jsonPath("$[?(@.id == 'profession')].options[0].name").value("Alchemie"))
        mvcGet("/api/dashboards/fields?source=crafting&locale=deDE", user)
            .andExpect(jsonPath("$[?(@.id == 'profession')].options[0].name").value("Alchemie"))
            .andExpect(jsonPath("$[?(@.id == 'knownRecipe')].options[*].name").value(contains("true", "false")))
        mvcGet("/api/dashboards/fields?source=auction", admin).andExpect(status().isBadRequest)
        mvcGet("/api/dashboards/fields?source=market&locale=xx_XX", admin).andExpect(status().isBadRequest)
    }

    @Test
    fun `rows of a saved dashboard follow its visibility`() {
        val public = saved(user, isPublic = true)
        val private = saved(user, isPublic = false)
        val published = saved(null, isPublic = true)
        val draft = saved(null, isPublic = false)

        rows(public, actor = null).andExpect(status().isOk).andExpect(jsonPath("$.page.totalItems").value(1))
        rows(published, actor = null).andExpect(status().isOk)
        rows(private, user).andExpect(status().isOk)
        rows(private, otherUser).andExpect(status().isNotFound)
        rows(private, admin).andExpect(status().isNotFound)
        rows(private, actor = null).andExpect(status().isNotFound)
        rows(draft, admin).andExpect(status().isNotFound)
        rows(999_999, user).andExpect(status().isNotFound).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun `pages past the maximum are rejected`() {
        preview(page = 10_001).andExpect(status().isBadRequest)
        mvcGet("/api/dashboards/${saved(user, isPublic = true)}/rows?region=eu&realmSlug=argent-dawn&page=10001", actor = null)
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `previews are rate limited per viewer apart from saved dashboard rows`() {
        rateLimiter.clock = Clock.fixed(Instant.parse("2026-05-01T12:00:30Z"), ZoneOffset.UTC)
        val flooder = Actor(subject = "flooder")

        repeat(30) { preview(emptyList(), realm = "missing", actor = flooder).andExpect(status().isNotFound) }

        preview(emptyList(), realm = "missing", actor = flooder)
            .andExpect(status().isTooManyRequests)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        rows(saved(flooder, isPublic = false), flooder).andExpect(status().isOk) // rows have their own budget
        preview(emptyList(), realm = "missing", actor = user).andExpect(status().isNotFound)
        rateLimiter.clock = Clock.fixed(Instant.parse("2026-05-01T12:01:00Z"), ZoneOffset.UTC)
        preview(emptyList(), realm = "missing", actor = flooder).andExpect(status().isNotFound)
    }

    @ParameterizedTest(name = "{0} on {1} lists {2}")
    @CsvSource(
        "Profitable crafts that sell, argent-dawn, craftingRows, Healing Potion",
        "Profitable crafts that sell, forever-normal-alliance, craftingRows, Forever Draught",
        "Profitable crafts you know, argent-dawn, craftingRows, Healing Potion",
        "Fast-selling crafts, argent-dawn, craftingRows, Healing Potion",
        "Deals below market value, argent-dawn, marketRows, Healing Potion",
        "Deals below market value, forever-normal-alliance, marketRows, Forever Draught",
        "Trade goods under market value, argent-dawn, marketRows, Healing Potion",
        "Dips below the region average, argent-dawn, marketRows, Healing Potion",
        "Expensive items at half the region value, argent-dawn, marketRows, Healing Potion",
        "Gear flips, argent-dawn, marketRows, Peacebloom",
        "'Cross-faction: buy here, sell elsewhere', forever-normal-horde, marketRows, Forever Draught",
        "'Cross-faction: buy elsewhere, sell here', forever-normal-alliance, marketRows, Forever Draught",
        "Nearly sold out, argent-dawn, marketRows, Healing Potion",
        "Nearly sold out, forever-normal-alliance, marketRows, Forever Draught",
        "Below vendor sell price, argent-dawn, marketRows, Peacebloom",
        "Below vendor sell price, forever-normal-alliance, marketRows, Forever Herb",
    )
    fun `each preset shows rows on a retail realm and on a Forever house where its fields exist`(
        title: String,
        realm: String,
        rows: String,
        item: String,
    ) {
        AuctionSearchTestFixtures.seedForeverHouse(jdbcTemplate)
        AuctionSearchTestFixtures.seedForeverSiblingHouses(jdbcTemplate)
        // The realm catalogue is cached across tests; the realm sync evicts it in production.
        cacheManager.getCache("realmCatalog")?.clear()
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate, itemId = 19050)
        seedAlchemyProfile(user.subject)
        jdbcTemplate.update("UPDATE auction SET cheapest_since = last_seen")
        // Fixture prices are coppers; the presets ignore anything under a gold.
        jdbcTemplate.update("UPDATE auction SET buyout = buyout * 10000")
        jdbcTemplate.update("UPDATE item SET sell_price = 1100000 WHERE id = 19050")
        jdbcTemplate.update("INSERT INTO locale (id, en_gb, source_type, source_key, source_field) VALUES (9, 'Tradeskill', 'ITEM_CLASS', '7', 'name')")
        jdbcTemplate.update("INSERT INTO item_class (id, name_id) VALUES (7, 9)")
        jdbcTemplate.update("UPDATE item SET item_class_id = 7 WHERE id = 19019")
        // Peacebloom stands in for a piece of armor.
        jdbcTemplate.update("INSERT INTO locale (id, en_gb, source_type, source_key, source_field) VALUES (10, 'Armor', 'ITEM_CLASS', '4', 'name')")
        jdbcTemplate.update("INSERT INTO item_class (id, name_id) VALUES (4, 10)")
        jdbcTemplate.update("UPDATE item SET item_class_id = 4 WHERE id = 19050")
        jdbcTemplate.update("UPDATE auction SET p25 = buyout * 2, quantity = GREATEST(quantity, 5)")
        jdbcTemplate.update("UPDATE tsm_region_metric SET sold_per_day = 30, sale_rate = 0.5, market_value = 30000000, historical = 30000000")
        AuctionSearchTestFixtures.seedSales(jdbcTemplate, sold = 420, unsold = 0)
        // Forever has no TSM value: its usual price is the median of the house's daily averages.
        val averages = (1..31).map { "avg%02d".format(it) }
        jdbcTemplate.update(
            """
            INSERT INTO auction_stats_daily (connected_realm_id, item_id, date, pet_species_id, modifier_key, bonus_key, ${averages.joinToString()})
            SELECT connected_realm_id, item_id, CURDATE() - INTERVAL 1 DAY, -1, '', '', ${averages.joinToString { "buyout * 3" }}
            FROM auction WHERE id = 'forever-19019'
            """.trimIndent(),
        )
        val preset = DASHBOARD_PRESETS.single { it.title == title }

        mvcPost("/api/dashboards/preview", DashboardPreviewRequest(preset.definition, DashboardPreviewRequest.Region.EU, realm), user)
            .andExpect(jsonPath("$.problems").isEmpty)
            .andExpect(jsonPath("$.$rows[*].item.name", hasItem(item)))
    }

    private fun preview(
        vararg groups: List<DashboardRule>,
        source: DashboardDefinition.Source = DashboardDefinition.Source.MARKET,
        sort: DashboardSort? = DashboardSort("price", DashboardSort.Direction.ASC).takeIf { source == DashboardDefinition.Source.MARKET },
        realm: String = "argent-dawn",
        actor: Actor? = null,
        page: Int = 0,
    ) = mvcPost(
        "/api/dashboards/preview",
        DashboardPreviewRequest(
            DashboardDefinition(source, groups.map(::DashboardRuleGroup), listOf("item"), sort),
            DashboardPreviewRequest.Region.EU,
            realm,
            page = page,
        ),
        actor,
    )

    /** An Alchemy (profession 50) profile for the first expansion, which recipe 7001's item is moved to. */
    private fun seedAlchemyProfile(subject: String) {
        jdbcTemplate.update("UPDATE item SET expansion_id = 1 WHERE id = 19019")
        jdbcTemplate.update("INSERT INTO profession_tree_import (id, source_type, content_hash) VALUES (1, 'test', ?)", "a".repeat(64))
        jdbcTemplate.update(
            "INSERT INTO profession_skill_tree (id, expansion_id, profession_id, external_tree_id, name, import_id) VALUES (1, 1, 50, 1, 'Alchemy', 1)",
        )
        jdbcTemplate.update(
            "INSERT INTO user_character (id, owner_subject, region, realm_name, character_name) VALUES (1, ?, 'eu', 'Argent Dawn', 'Crafter')",
            subject,
        )
        jdbcTemplate.update("INSERT INTO user_character_profession_profile (character_id, profession_id, tree_id, skill_level) VALUES (1, 50, 1, 1)")
    }

    private fun rows(
        id: Long,
        actor: Actor?,
    ) = mvcGet("/api/dashboards/$id/rows?region=eu&realmSlug=argent-dawn", actor)

    /** A market dashboard listing Peacebloom (price 50). */
    private fun saved(
        owner: Actor?,
        isPublic: Boolean,
    ): Long {
        val definition =
            DashboardDefinition(
                DashboardDefinition.Source.MARKET,
                listOf(DashboardRuleGroup(listOf(dashboardRule("price", Condition.LT, value = "100")))),
                listOf("item", "price"),
            )
        val scope = owner?.let { DashboardScope.Owner(it.subject) } ?: DashboardScope.Defaults
        return dashboardRepository.insert(scope, dashboardRequest().copy(isPublic = isPublic, definition = definition))!!
    }
}
