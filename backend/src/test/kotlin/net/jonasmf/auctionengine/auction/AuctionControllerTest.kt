package net.jonasmf.auctionengine.auction

import net.jonasmf.auctionengine.config.MVCIntegrationTest
import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures
import org.hamcrest.Matchers.closeTo
import org.hamcrest.Matchers.contains
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.cache.CacheManager
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class AuctionControllerTest : MVCIntegrationTest() {
    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    private lateinit var cacheManager: CacheManager

    private val realm = "region=eu&realmSlug=argent-dawn"

    @BeforeEach
    fun seedAuctions() {
        AuctionSearchTestFixtures.seedAuctionData(jdbcTemplate)
        AuctionSearchTestFixtures.addCraftingData(jdbcTemplate)
    }

    @Test
    fun `searches the auction market and its filters anonymously`() {
        mvcGet("/api/auctions/search?$realm&page=0&pageSize=10", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.page.totalItems").isNumber)
        mvcGet("/api/auctions/search/filters?$realm", actor = null).andExpect(status().isOk)
    }

    @Test
    fun `returns item detail with crafting profit`() {
        mvcGet("/api/auctions/items/detail?$realm&itemId=19019&preferredRecipeId=7001", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.craftings[0].recipeId").value(7001))
            .andExpect(jsonPath("$.craftings[0].profit").value(900))
    }

    @Test
    fun `searches crafting recipes by profit`() {
        mvcGet("/api/crafting/search?$realm&page=0&pageSize=10&sortBy=itemName&sortDirection=asc", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.items[0].recipeId").value(7001))
            .andExpect(jsonPath("$.items[0].profitCopper").value(900))
        mvcGet("/api/crafting/filters?$realm", actor = null).andExpect(status().isOk)
    }

    @Test
    fun `serves a forever house from its own catalogue, commodity house and snapshot sale estimate`() {
        AuctionSearchTestFixtures.seedForeverHouse(jdbcTemplate)
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate)
        // TSM is retail-only: Forever shows the estimate, 28 of 40 ended units sold in 14 days.
        AuctionSearchTestFixtures.seedSales(jdbcTemplate, sold = 28, unsold = 12)
        val forever = "region=eu&realmSlug=forever-normal-alliance"

        mvcGet("/api/auctions/search?$forever&page=0&pageSize=10&sortBy=itemName&sortDirection=asc", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.page.totalItems").value(2))
            .andExpect(jsonPath("$.items[0].item.name").value("Forever Draught"))
            .andExpect(jsonPath("$.items[0].saleRate").value(0.7))
            .andExpect(jsonPath("$.items[0].soldPerDay").value(2.0))
            .andExpect(jsonPath("$.items[1].item.name").value("Forever Herb"))
            .andExpect(jsonPath("$.items[1].listingPrice").value(100))
        mvcGet("/api/auctions/items/detail?$forever&itemId=19019", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.item.name").value("Forever Draught"))
            .andExpect(jsonPath("$.saleRate").value(0.7))
            .andExpect(jsonPath("$.soldPerDay").value(2.0))
            .andExpect(jsonPath("$.craftings[0].recipeName").value("Recipe: Forever Draught"))
            .andExpect(jsonPath("$.craftings[0].profit").value(2_800))
        mvcGet("/api/crafting/search?$forever&page=0&pageSize=10", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.page.totalItems").value(1))
            .andExpect(jsonPath("$.items[0].item.name").value("Forever Draught"))
            .andExpect(jsonPath("$.items[0].profitCopper").value(2_800))
            .andExpect(jsonPath("$.items[0].saleRate").value(0.7))
        // Profiles and crafting rules are retail-only, so a signed-in user gets no profile fit here.
        mvcGet("/api/crafting/search?$forever&page=0&pageSize=10", user)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.items[0].profileFit").doesNotExist())
        // The sale filters work on the estimate.
        mvcGet("/api/auctions/search?$forever&page=0&pageSize=10&minSoldPerDay=2&minSaleRatePercent=70", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.page.totalItems").value(2))
        mvcGet("/api/crafting/search?$forever&page=0&pageSize=10&minSoldPerDay=2&maxSaleRatePercent=69", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.page.totalItems").value(0))
        // Too few ended units to show a sale rate; sold per day stays.
        jdbcTemplate.update("UPDATE auction_sale_daily SET sold_quantity = 7, cancelled_quantity = 2")
        mvcGet("/api/auctions/search?$forever&page=0&pageSize=10&sortBy=itemName&sortDirection=asc", actor = null)
            .andExpect(jsonPath("$.items[0].saleRate").doesNotExist())
            .andExpect(jsonPath("$.items[0].soldPerDay").value(0.5))
        // While estimates go back one day only, sold per day divides by that day.
        jdbcTemplate.update("UPDATE auction_sale_daily SET `date` = CURRENT_DATE")
        mvcGet("/api/auctions/search?$forever&page=0&pageSize=10&sortBy=itemName&sortDirection=asc", actor = null)
            .andExpect(jsonPath("$.items[0].soldPerDay").value(7.0))
        // Forever has no expansion data, so that filter is left out even when retail has it.
        jdbcTemplate.update("UPDATE item SET expansion_id = 1 WHERE id = 19019 AND game_version_id = 1")
        for (path in listOf("auctions/search", "crafting")) {
            mvcGet("/api/$path/filters?$forever", actor = null)
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.filters[?(@.id == 'qualityIds')]").exists())
                .andExpect(jsonPath("$.filters[?(@.id == 'saleRatePercent')]").exists())
                .andExpect(jsonPath("$.filters[?(@.id == 'expansionIds')]").isEmpty)
        }
    }

    @Test
    fun `compares a forever item across the houses of its ruleset`() {
        AuctionSearchTestFixtures.seedForeverHouse(jdbcTemplate)
        AuctionSearchTestFixtures.seedForeverSiblingHouses(jdbcTemplate)
        // The realm catalogue is cached across tests; the realm sync evicts it in production.
        cacheManager.getCache("realmCatalog")?.clear()
        val forever = "region=eu&realmSlug=forever-normal-alliance"

        mvcGet("/api/auctions/items/detail?$forever&itemId=19019", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.factionComparison.length()").value(3))
            .andExpect(jsonPath("$.factionComparison[0].faction").value("alliance"))
            .andExpect(jsonPath("$.factionComparison[0].selected").value(true))
            .andExpect(jsonPath("$.factionComparison[0].price").value(3_000))
            .andExpect(jsonPath("$.factionComparison[1].realmSlug").value("forever-normal-horde"))
            .andExpect(jsonPath("$.factionComparison[1].price").value(2_000))
            .andExpect(jsonPath("$.factionComparison[1].quantity").value(4))
            .andExpect(jsonPath("$.factionComparison[1].priceChangePercent").value(-20.0))
            .andExpect(jsonPath("$.factionComparison[2].faction").value("blackwater"))
        // The commodity side counts for its house.
        mvcGet("/api/auctions/items/detail?$forever&itemId=19050", actor = null)
            .andExpect(jsonPath("$.factionComparison[*].price", contains(100, 150, 120)))

        mvcGet("/api/auctions/search?$forever&page=0&pageSize=10&sortBy=itemName&sortDirection=asc", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.items[0].factionPrices[*].faction", contains("horde", "blackwater")))
            .andExpect(jsonPath("$.items[0].factionPrices[*].price", contains(2_000, 4_000)))
            .andExpect(jsonPath("$.items[0].factionGapPercent", closeTo(33.33, 0.01)))
            .andExpect(jsonPath("$.items[1].factionGapPercent").value(-20.0))
        mvcGet("/api/auctions/search?$forever&page=0&pageSize=10&factionDeal=buy&minFactionGapPercent=30", actor = null)
            .andExpect(jsonPath("$.items[*].item.name", contains("Forever Draught")))
        mvcGet("/api/auctions/search?$forever&page=0&pageSize=10&factionDeal=sell", actor = null)
            .andExpect(jsonPath("$.items[*].item.name", contains("Forever Herb")))
        mvcGet("/api/auctions/search?$forever&page=0&pageSize=10&sortBy=factionGap&sortDirection=desc", actor = null)
            .andExpect(jsonPath("$.items[*].item.name", contains("Forever Draught", "Forever Herb")))
            .andExpect(jsonPath("$.sort.sortBy").value("factionGap"))
        mvcGet("/api/auctions/search/filters?$forever", actor = null)
            .andExpect(jsonPath("$.filters[?(@.id == 'factionDeal')]").exists())
    }

    @Test
    fun `ignores cross-faction parameters outside wow forever`() {
        val retail = "region=eu&realmSlug=argent-dawn&page=0&pageSize=10"

        mvcGet("/api/auctions/search?$retail&sortBy=factionGap&factionDeal=buy", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.sort.sortBy").value("itemName"))
            .andExpect(jsonPath("$.items[0].factionPrices").doesNotExist())
        mvcGet("/api/auctions/search/filters?region=eu&realmSlug=argent-dawn", actor = null)
            .andExpect(jsonPath("$.filters[?(@.id == 'factionDeal')]").isEmpty)
    }

    @Test
    fun `search rows take community sale rates from enough players over TSM and name the source`() {
        AuctionSearchTestFixtures.seedForeverHouse(jdbcTemplate)
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate)
        val forever = "region=eu&realmSlug=forever-normal-alliance"
        val search = "page=0&pageSize=10&sortBy=saleRate&sortDirection=desc"

        mvcGet("/api/auctions/search?$realm&$search", actor = null)
            .andExpect(jsonPath("$.items[0].saleRate").value(0.25))
            .andExpect(jsonPath("$.items[0].saleRateSource").value("tsm"))
        // Below the minimum number of players the stats row has no sale rate.
        jdbcTemplate.update(
            "INSERT INTO contrib_sale_stat (game_version_id, item_id, sale_rate, players, posts) VALUES (1, 19019, 0.6, 3, 9), (2, 19019, 0.4, 3, 9), (2, 19050, NULL, 2, 4)",
        )

        mvcGet("/api/auctions/search?$realm&$search", actor = null)
            .andExpect(jsonPath("$.items[0].saleRate").value(0.6))
            .andExpect(jsonPath("$.items[0].saleRateSource").value("community"))
        mvcGet("/api/auctions/search?$forever&$search&minSaleRatePercent=30", actor = null)
            .andExpect(jsonPath("$.page.totalItems").value(1))
            .andExpect(jsonPath("$.items[0].saleRate").value(0.4))
            .andExpect(jsonPath("$.items[0].saleRateSource").value("community"))
        mvcGet("/api/crafting/search?$forever&$search&minSaleRatePercent=30", actor = null)
            .andExpect(jsonPath("$.page.totalItems").value(1))
            .andExpect(jsonPath("$.items[0].saleRate").value(0.4))
            .andExpect(jsonPath("$.items[0].saleRateSource").value("community"))
        mvcGet("/api/crafting/search?$realm&$search", actor = null)
            .andExpect(jsonPath("$.items[0].saleRate").value(0.6))
            .andExpect(jsonPath("$.items[0].saleRateSource").value("community"))
    }

    @Test
    fun `signed-in players who prefer their own sale rates see them from 10 own auctions`() {
        AuctionSearchTestFixtures.seedForeverHouse(jdbcTemplate)
        jdbcTemplate.update("INSERT INTO contrib_sale_stat (game_version_id, item_id, sale_rate, players, posts) VALUES (2, 19019, 0.4, 3, 9)")
        jdbcTemplate.update(
            "INSERT INTO addon_import (owner_subject, game_version_id, region, addon_version, format_versions, personal, contribute, status) " +
                "VALUES (?, 2, 'eu', '1.2.0', '{}', TRUE, FALSE, 'complete')",
            user.subject,
        )
        val importId = jdbcTemplate.queryForObject("SELECT MAX(id) FROM addon_import", Long::class.java)!!
        val now = System.currentTimeMillis()
        (0 until 10).forEach {
            jdbcTemplate.update(
                "INSERT INTO addon_ledger_event (import_id, owner_subject, game_version_id, character_key, ts_ms, kind, item_id, quantity, seq) " +
                    "VALUES (?, ?, 2, 'Crafter-Realm', ?, ?, 19019, 1, 0)",
                importId,
                user.subject,
                now - it,
                if (it < 3) "sell" else "expired",
            )
        }
        val forever = "region=eu&realmSlug=forever-normal-alliance&page=0&pageSize=10&sortBy=saleRate&sortDirection=desc"

        for (path in listOf("auctions/search", "crafting/search")) {
            mvcGet("/api/$path?$forever&minSaleRatePercent=25&maxSaleRatePercent=35", user)
                .andExpect(jsonPath("$.items[0].saleRate").value(0.3))
                .andExpect(jsonPath("$.items[0].saleRateSource").value("own"))
            mvcGet("/api/$path?$forever", actor = null).andExpect(jsonPath("$.items[0].saleRateSource").value("community"))
        }
        mvcPut("/api/profile/addon-data/settings", mapOf("preferOwnSaleRates" to false), user).andExpect(status().isOk)

        mvcGet("/api/auctions/search?$forever", user)
            .andExpect(jsonPath("$.items[0].saleRate").value(0.4))
            .andExpect(jsonPath("$.items[0].saleRateSource").value("community"))
    }

    @Test
    fun `lists and details a forever item without a catalogue entry as Item #id`() {
        AuctionSearchTestFixtures.seedForeverHouse(jdbcTemplate)
        AuctionSearchTestFixtures.seedUncataloguedForeverListing(jdbcTemplate)
        val forever = "region=eu&realmSlug=forever-normal-alliance"

        mvcGet("/api/auctions/search?$forever&page=0&pageSize=10&sortBy=itemName&sortDirection=asc", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.page.totalItems").value(3))
            .andExpect(jsonPath("$.items[2].item.id").value(19999))
            .andExpect(jsonPath("$.items[2].item.name").value("Item #19999"))
            .andExpect(jsonPath("$.items[2].listingPrice").value(500))
        // Price sorts take the lightweight query path, which joins the catalogue separately.
        mvcGet("/api/auctions/search?$forever&page=0&pageSize=10&sortBy=selectedPrice&sortDirection=desc", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.items[1].item.name").value("Item #19999"))
        mvcGet("/api/auctions/items/detail?$forever&itemId=19999", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.item.name").value("Item #19999"))
        mvcGet("/api/auctions/items/detail?$forever&itemId=12345", actor = null).andExpect(status().isNotFound)
    }

    @Test
    fun `answers an unknown region with a problem detail without internal text`() {
        mvcGet("/api/auctions/search?region=xx&realmSlug=argent-dawn&page=0&pageSize=10", actor = null)
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.detail").value("Unsupported region: xx"))
    }

    @Test
    fun `answers an unknown realm with a not found problem detail`() {
        mvcGet("/api/auctions/search?region=eu&realmSlug=no-such-realm&page=0&pageSize=10", actor = user)
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.detail").value("Realm not found: eu/no-such-realm"))
    }
}
