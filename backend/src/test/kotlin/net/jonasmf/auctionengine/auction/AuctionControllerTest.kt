package net.jonasmf.auctionengine.auction

import net.jonasmf.auctionengine.config.MVCIntegrationTest
import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class AuctionControllerTest : MVCIntegrationTest() {
    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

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
