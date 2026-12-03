package net.jonasmf.auctionengine.auction

import net.jonasmf.auctionengine.config.IntegrationTestBase
import net.jonasmf.auctionengine.generated.model.AuctionMarketItemCraftingReagent.PriceSource
import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures
import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures.FOREVER_HOUSE
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant

private const val RETAIL = 1
private const val FOREVER = 2
private const val HERB = 19050
private const val DAY = 24 * 3600L

/** Reagent prices from contributed scans and vendor prices when the AH has none or a vendor is cheaper (#144). */
class ContributedReagentPriceTest : IntegrationTestBase() {
    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    lateinit var craftingSearchService: CraftingSearchService

    @Autowired
    lateinit var itemDetailService: AuctionItemDetailService

    private var importId = 0L

    @BeforeEach
    fun seed() {
        AuctionSearchTestFixtures.seedAuctionData(jdbcTemplate)
        AuctionSearchTestFixtures.addCraftingData(jdbcTemplate)
        jdbcTemplate.update("INSERT INTO addon_collector (id, owner_subject, hash) VALUES (1, 'user', REPEAT('a', 64)), (2, 'other', REPEAT('b', 64))")
        jdbcTemplate.update(
            """
            INSERT INTO addon_import (owner_subject, game_version_id, region, addon_version, format_versions, personal,
                contribute, collector_id, status)
            VALUES ('user', 1, 'eu', '1', '{}', FALSE, TRUE, 1, 'complete')
            """.trimIndent(),
        )
        importId = jdbcTemplate.queryForObject("SELECT MAX(id) FROM addon_import", Long::class.java)!!
    }

    @Test
    fun `a recipe whose reagents only a vendor sells has a complete cost`() {
        removeAhPrices()
        vendorPrice(RETAIL, 30.25)

        val row = search().single()
        assertEquals(62L, row.reagentCostCopper, "fractional vendor prices are rounded up to whole copper")
        assertTrue(row.reagentsFullyPriced)
        assertEquals(mapOf("ah" to 0, "scan" to 0, "vendor" to 1), row.reagentPriceSources)
        val crafting = itemDetailCrafting()
        assertTrue(crafting.reagentsFullyPriced)
        assertEquals(62L, crafting.reagentCost)
        assertEquals(31L, crafting.reagents.single().unitPrice)
        assertEquals(PriceSource.VENDOR, crafting.reagents.single().priceSource)
    }

    @Test
    fun `a vendor cheaper than the AH wins, a dearer one does not`() {
        vendorPrice(RETAIL, 80.0)
        assertEquals(100L, search().single().reagentCostCopper)
        assertEquals(PriceSource.AH, itemDetailCrafting().reagents.single().priceSource)

        jdbcTemplate.update("UPDATE contrib_vendor_item SET price = 20")
        assertEquals(40L, search().single().reagentCostCopper)
        assertEquals(mapOf("ah" to 0, "scan" to 0, "vendor" to 1), search().single().reagentPriceSources)
        assertEquals(20L, itemDetailCrafting().reagents.single().unitPrice)
    }

    @Test
    fun `a scan prices a reagent only without an AH price and only when at most 3 days old`() {
        scanPrice(RETAIL, 1084, 10, ageSeconds = DAY)
        assertEquals(mapOf("ah" to 1, "scan" to 0, "vendor" to 0), search().single().reagentPriceSources)
        assertEquals(100L, search().single().reagentCostCopper)

        removeAhPrices()
        assertEquals(20L, search().single().reagentCostCopper)
        assertEquals(mapOf("ah" to 0, "scan" to 1, "vendor" to 0), search().single().reagentPriceSources)
        assertEquals(PriceSource.SCAN, itemDetailCrafting().reagents.single().priceSource)

        jdbcTemplate.update("UPDATE contrib_auction_price SET seen_at = UNIX_TIMESTAMP() - ${4 * DAY}")
        val stale = search().single()
        assertNull(stale.reagentCostCopper)
        assertFalse(stale.reagentsFullyPriced)
        assertNull(itemDetailCrafting().reagents.single().priceSource)
    }

    @Test
    fun `a lowball report from another contributor never wins`() {
        removeAhPrices()
        scanPrice(RETAIL, 1084, 40)
        scanPrice(RETAIL, 1084, 1, collectorId = 2)
        assertEquals(80L, search().single().reagentCostCopper)

        vendorPrice(RETAIL, 30.0)
        vendorPrice(RETAIL, 1.0, collectorId = 2)
        assertEquals(60L, search().single().reagentCostCopper)
        assertEquals(PriceSource.VENDOR, itemDetailCrafting().reagents.single().priceSource)
    }

    @Test
    fun `retail and forever contributions never price each other`() {
        AuctionSearchTestFixtures.seedForeverHouse(jdbcTemplate)
        jdbcTemplate.update("DELETE FROM auction WHERE item_id = $HERB")
        jdbcTemplate.update("DELETE FROM auction_stats_hourly WHERE item_id = $HERB")
        vendorPrice(RETAIL, 5.0)
        scanPrice(RETAIL, -FOREVER_HOUSE, 7)

        assertNull(search("forever-normal-alliance").single().reagentCostCopper)

        scanPrice(FOREVER, -FOREVER_HOUSE, 40)
        assertEquals(80L, search("forever-normal-alliance").single().reagentCostCopper)
        assertEquals(10L, search().single().reagentCostCopper)
    }

    @Test
    fun `an AH price above 3 times the TSM market value is capped, one within it is not`() {
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate, itemId = HERB, marketValue = 20)
        assertEquals(100L, search().single().reagentCostCopper)
        assertEquals(false, itemDetailCrafting().reagents.single().priceCapped)

        jdbcTemplate.update("UPDATE tsm_region_metric SET market_value = 10")
        assertEquals(60L, search().single().reagentCostCopper)
        val reagent = itemDetailCrafting().reagents.single()
        assertEquals(30L, reagent.unitPrice)
        assertEquals(PriceSource.AH, reagent.priceSource)
        assertEquals(true, reagent.priceCapped)
    }

    @Test
    fun `without TSM the usual price is the median daily average of the last 7 days`() {
        // 8 days ago is outside the window; the median of 10, 12 and 900 is 12, capping the AH price of 50 at 36.
        mapOf(1 to 10, 2 to 12, 3 to 900, 8 to 1).forEach { (daysAgo, average) ->
            val day = jdbcTemplate.queryForObject("SELECT CURDATE() - INTERVAL $daysAgo DAY", java.time.LocalDate::class.java)!!
            jdbcTemplate.update(
                "INSERT INTO auction_stats_daily (connected_realm_id, date, item_id, pet_species_id, modifier_key, bonus_key, " +
                    "avg%02d) VALUES (1084, ?, $HERB, -1, '', '', ?)".format(day.dayOfMonth),
                day,
                average,
            )
        }

        assertEquals(72L, search().single().reagentCostCopper)
        assertEquals(true, itemDetailCrafting().reagents.single().priceCapped)
    }

    private fun removeAhPrices() {
        jdbcTemplate.update("UPDATE auction SET buyout = NULL WHERE item_id = $HERB")
        jdbcTemplate.update("DELETE FROM auction_stats_hourly WHERE item_id = $HERB")
    }

    private fun vendorPrice(
        gameVersionId: Int,
        price: Double,
        collectorId: Int = 1,
    ) = jdbcTemplate.update(
        """
        INSERT INTO contrib_vendor_item (collector_id, game_version_id, npc_id, item_id, price, seen_at, import_id)
        VALUES (?, ?, 1, $HERB, ?, 1, ?)
        """.trimIndent(),
        collectorId,
        gameVersionId,
        price,
        importId,
    )

    private fun scanPrice(
        gameVersionId: Int,
        houseId: Int,
        price: Long,
        ageSeconds: Long = 0,
        collectorId: Int = 1,
    ) = jdbcTemplate.update(
        """
        INSERT INTO contrib_auction_price (collector_id, game_version_id, house_id, item_id, price, seen_at, import_id)
        VALUES (?, ?, ?, $HERB, ?, ?, ?)
        """.trimIndent(),
        collectorId,
        gameVersionId,
        houseId,
        price,
        Instant.now().epochSecond - ageSeconds,
        importId,
    )

    private fun itemDetailCrafting() =
        itemDetailService
            .itemDetail("eu", "argent-dawn", 19019, "", "", 0, "realm", null, preferredRecipeId = 7001)
            .craftings
            .single { it.recipeId == 7001 }

    private fun search(realmSlug: String = "argent-dawn") =
        craftingSearchService
            .search(
                regionCode = "eu",
                realmSlug = realmSlug,
                localeOverride = null,
                page = 0,
                pageSize = 10,
                sortBy = "itemName",
                sortDirection = "asc",
                query = null,
                professionIds = null,
                expansionIds = null,
                qualityIds = null,
                minProfit = null,
                maxProfit = null,
                minRoiPercent = null,
                maxRoiPercent = null,
                minReagentCost = null,
                maxReagentCost = null,
                minOutputPrice = null,
                maxOutputPrice = null,
                minOutputPriceChangePercent = null,
                maxOutputPriceChangePercent = null,
                requireCompleteReagentPricing = false,
            ).items
}
