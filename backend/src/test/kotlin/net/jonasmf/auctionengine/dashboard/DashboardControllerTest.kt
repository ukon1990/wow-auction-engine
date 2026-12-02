package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.config.MVCIntegrationTest
import net.jonasmf.auctionengine.generated.model.DashboardDefinition
import net.jonasmf.auctionengine.generated.model.DashboardPreviewRequest
import net.jonasmf.auctionengine.generated.model.DashboardRule
import net.jonasmf.auctionengine.generated.model.DashboardRule.Condition
import net.jonasmf.auctionengine.generated.model.DashboardRuleGroup
import net.jonasmf.auctionengine.generated.model.DashboardSort
import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures
import org.hamcrest.Matchers.hasItem
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** Market rows of the fixture: Healing Potion at 1000 (realm) and 900 (commodity), Peacebloom at 50. */
class DashboardControllerTest : MVCIntegrationTest() {
    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    private lateinit var dashboardRepository: DashboardRepository

    @Autowired
    private lateinit var rateLimiter: DashboardPreviewRateLimiter

    @BeforeEach
    fun seed() {
        AuctionSearchTestFixtures.seedAuctionData(jdbcTemplate)
        AuctionSearchTestFixtures.addCraftingData(jdbcTemplate)
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate)
        jdbcTemplate.update("UPDATE tsm_region_metric SET market_value = 950")
        rateLimiter.reset()
    }

    @AfterEach
    fun restoreClock() {
        rateLimiter.clock = Clock.systemUTC()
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

    @Test
    fun `a field target compares against another field scaled by its percent`() {
        // Peacebloom has no TSM metric, so it never matches; the market value is 950.
        preview(listOf(dashboardRule("price", Condition.LT, target = "tsmMarketValue", percent = null)))
            .andExpect(jsonPath("$.page.totalItems").value(1))
            .andExpect(jsonPath("$.marketRows[0].listingPrice").value(900))
        preview(listOf(dashboardRule("price", Condition.LT, target = "tsmMarketValue", percent = 110)))
            .andExpect(jsonPath("$.page.totalItems").value(2))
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
    fun `crafting rules filter on profit and ROI`() {
        val profitable = listOf(dashboardRule("profit", Condition.GE, value = "900"), dashboardRule("roi", Condition.GT, value = "100"))

        preview(profitable, source = DashboardDefinition.Source.CRAFTING, sort = DashboardSort("profit", DashboardSort.Direction.DESC))
            .andExpect(jsonPath("$.source").value("crafting"))
            .andExpect(jsonPath("$.page.totalItems").value(1))
        preview(listOf(dashboardRule("profit", Condition.GT, value = "900")), source = DashboardDefinition.Source.CRAFTING)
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
        mvcGet("/api/dashboards/${saved("user-1", isPublic = true)}/rows?region=eu&realmSlug=argent-dawn", actor = null)
            .andExpect(status().isOk)
    }

    @Test
    fun `lists the fields of each source`() {
        mvcGet("/api/dashboards/fields?source=market", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[?(@.id == 'tsmMarketValue')].gameVersions[0]").value("retail"))
            .andExpect(jsonPath("$[?(@.id == 'itemQuality')].options[0].name").value("Rare"))
            .andExpect(jsonPath("$[?(@.id == 'item')].conditions[*]").value(hasItem("contains")))
        mvcGet("/api/dashboards/fields?source=crafting&locale=de_DE", user)
            .andExpect(jsonPath("$[?(@.id == 'knownRecipe')].requiresSignIn").value(true))
            .andExpect(jsonPath("$[?(@.id == 'knownRecipe')].sortable").value(false))
            .andExpect(jsonPath("$[?(@.id == 'profession')].options[0].name").value("Alchemie"))
        mvcGet("/api/dashboards/fields?source=auction", admin).andExpect(status().isBadRequest)
    }

    @Test
    fun `rows of a saved dashboard follow its visibility`() {
        val public = saved("user-1", isPublic = true)
        val private = saved("user-1", isPublic = false)
        val published = saved(null, isPublic = true)
        val draft = saved(null, isPublic = false)

        rows(public, actor = null).andExpect(status().isOk).andExpect(jsonPath("$.page.totalItems").value(1))
        rows(published, actor = null).andExpect(status().isOk)
        rows(private, Actor(subject = "user-1")).andExpect(status().isOk)
        rows(private, user).andExpect(status().isNotFound)
        rows(private, admin).andExpect(status().isNotFound)
        rows(private, actor = null).andExpect(status().isNotFound)
        rows(draft, admin).andExpect(status().isNotFound)
        rows(999_999, user).andExpect(status().isNotFound).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun `previews are rate limited per viewer`() {
        rateLimiter.clock = Clock.fixed(Instant.parse("2026-05-01T12:00:30Z"), ZoneOffset.UTC)
        val flooder = Actor(subject = "flooder")

        repeat(30) { preview(emptyList(), realm = "missing", actor = flooder).andExpect(status().isNotFound) }

        preview(emptyList(), realm = "missing", actor = flooder)
            .andExpect(status().isTooManyRequests)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        preview(emptyList(), realm = "missing", actor = user).andExpect(status().isNotFound)
        rateLimiter.clock = Clock.fixed(Instant.parse("2026-05-01T12:01:00Z"), ZoneOffset.UTC)
        preview(emptyList(), realm = "missing", actor = flooder).andExpect(status().isNotFound)
    }

    private fun preview(
        vararg groups: List<DashboardRule>,
        source: DashboardDefinition.Source = DashboardDefinition.Source.MARKET,
        sort: DashboardSort? = DashboardSort("price", DashboardSort.Direction.ASC).takeIf { source == DashboardDefinition.Source.MARKET },
        realm: String = "argent-dawn",
        actor: Actor? = null,
    ) = mvcPost(
        "/api/dashboards/preview",
        DashboardPreviewRequest(
            DashboardDefinition(source, groups.map(::DashboardRuleGroup), listOf("item"), sort),
            DashboardPreviewRequest.Region.EU,
            realm,
        ),
        actor,
    )

    private fun rows(
        id: Long,
        actor: Actor?,
    ) = mvcGet("/api/dashboards/$id/rows?region=eu&realmSlug=argent-dawn", actor)

    /** A market dashboard listing Peacebloom (price 50). */
    private fun saved(
        owner: String?,
        isPublic: Boolean,
    ): Long {
        val definition =
            DashboardDefinition(
                DashboardDefinition.Source.MARKET,
                listOf(DashboardRuleGroup(listOf(dashboardRule("price", Condition.LT, value = "100")))),
                listOf("item", "price"),
            )
        return dashboardRepository.insert(owner, dashboardRequest().copy(isPublic = isPublic, definition = definition), position = 0)
    }
}
