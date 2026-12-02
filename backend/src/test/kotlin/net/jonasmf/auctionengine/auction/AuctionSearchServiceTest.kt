package net.jonasmf.auctionengine.auction

import net.jonasmf.auctionengine.config.IntegrationTestBase
import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate

class AuctionSearchServiceTest : IntegrationTestBase() {
    @Autowired
    lateinit var service: AuctionSearchService

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    @Test
    fun `search derives locale and snapshots from selected realm and auction houses`() {
        seedAuctionData()

        val result =
            service.search(
                regionCode = "eu",
                realmSlug = "argent-dawn",
                localeOverride = null,
                page = 0,
                pageSize = 10,
                sortBy = "itemName",
                sortDirection = "asc",
                query = "potion",
                qualityIds = null,
                itemClassIds = null,
                itemSubclassIds = null,
                expansionIds = null,
                recipeOnly = null,
                minPrice = null,
                maxPrice = null,
                minQuantity = null,
                maxQuantity = null,
            )

        // The fixture lists the potion on the realm and on the commodity house: one row per listing.
        assertEquals(2, result.page.totalItems)
        val realmRow = result.items.single { it.preferredScope == "realm" }
        val commodityRow = result.items.single { it.preferredScope == "commodity" }
        assertEquals(
            "Healing Potion",
            realmRow
                .item.name,
        )
        assertEquals(
            "https://media.example/item.png",
            realmRow
                .item.mediaUrl,
        )
        assertEquals(
            2,
            realmRow
                .item.itemClass
                ?.id,
        )
        assertEquals(
            7,
            realmRow
                .item.itemSubclass
                ?.id,
        )
        assertEquals(
            7001,
            realmRow
                .item.recipe
                ?.id,
        )
        assertEquals(1, realmRow.item.recipe?.rank)
        assertEquals(
            1084,
            realmRow
                .selectedRealm
                ?.connectedRealmId,
        )
        assertEquals(
            11,
            realmRow
                .selectedRealm
                ?.hourOfDay,
        )
        assertEquals(
            1_000L,
            realmRow
                .selectedRealm
                ?.price,
        )
        assertEquals(
            950L,
            realmRow
                .selectedRealm
                ?.p25Price,
        )
        assertEquals(
            1_100L,
            realmRow
                .selectedRealm
                ?.p75Price,
        )
        assertEquals(
            -2,
            realmRow
                .commodity
                ?.connectedRealmId,
        )
        assertEquals(
            10,
            realmRow
                .commodity
                ?.hourOfDay,
        )
        assertEquals(900L, commodityRow.commodity?.price)
        assertEquals(850L, commodityRow.commodity?.p25Price)
        assertEquals(950L, commodityRow.commodity?.p75Price)
        assertEquals("realm", realmRow.preferredScope)
        assertEquals(1_000L, realmRow.listingPrice)
        assertEquals(4L, realmRow.listingQuantity)
        assertNull(realmRow.commodity?.price)
        assertEquals("commodity", commodityRow.preferredScope)
        assertEquals(900L, commodityRow.listingPrice)
        assertNull(commodityRow.selectedRealm?.price)
    }

    @Test
    fun `search returns every variant of an item as its own row`() {
        seedAuctionData()
        jdbcTemplate.update(
            """
            INSERT INTO auction (
                id, connected_realm_id, item_id, pet_species_id, modifier_key, bonus_key,
                buyout, p25, p75, quantity, first_seen, last_seen, update_history_id
            ) VALUES ('1084-current-19019-variant', 1084, 19019, -1, '9:2', '1:5', 5000, 4900, 5100, 2,
                      '2026-05-01 11:15:00', '2026-05-01 11:15:00', 1001)
            """.trimIndent(),
        )

        val realmRows = searchItems(query = "potion").filter { it.preferredScope == "realm" }

        assertEquals(listOf(1_000L, 5_000L), realmRows.map { it.listingPrice })
        assertEquals(listOf("", "1:5"), realmRows.map { it.listingKey?.bonusKey })
        assertEquals(listOf("", "9:2"), realmRows.map { it.listingKey?.modifierKey })
        assertEquals(listOf(4L, 2L), realmRows.map { it.listingQuantity })
        assertEquals(listOf(950L, 4_900L), realmRows.map { it.selectedRealm?.p25Price })
    }

    @Test
    fun `search returns the price and quantity change against the same hour one day earlier`() {
        seedAuctionData()
        jdbcTemplate.update(
            """
            INSERT INTO auction_stats_hourly (
                connected_realm_id, item_id, date, pet_species_id, modifier_key, bonus_key, price11, quantity11
            ) VALUES (1084, 19019, '2026-04-30', -1, '', '', 800, 8)
            """.trimIndent(),
        )

        val rows = searchItems(query = "potion")
        val realmRow = rows.first { it.preferredScope == "realm" }
        val commodityRow = rows.first { it.preferredScope == "commodity" }

        assertEquals(25.0, realmRow.priceChangePercent!!, 0.0000001)
        assertEquals(-50.0, realmRow.quantityChangePercent!!, 0.0000001)
        assertNull(commodityRow.priceChangePercent)
        assertNull(commodityRow.quantityChangePercent)
    }

    @Test
    fun `search returns TSM metrics and the vendor sell price for request region`() {
        seedAuctionData()
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate)
        jdbcTemplate.update("UPDATE tsm_region_metric SET market_value = 950, historical = 1000")
        jdbcTemplate.update("UPDATE item SET sell_price = 25 WHERE id = 19019")

        val result =
            service.search(
                regionCode = "eu",
                realmSlug = "argent-dawn",
                localeOverride = null,
                page = 0,
                pageSize = 10,
                sortBy = "itemName",
                sortDirection = "asc",
                query = "potion",
                qualityIds = null,
                itemClassIds = null,
                itemSubclassIds = null,
                expansionIds = null,
                recipeOnly = null,
                minPrice = null,
                maxPrice = null,
                minQuantity = null,
                maxQuantity = null,
            )

        val row = result.items.first()
        assertEquals(0.25, row.saleRate!!, 0.0000001)
        assertEquals(1.5, row.soldPerDay!!, 0.0000001)
        assertEquals(950L, row.tsmMarketValue)
        assertEquals(1000L, row.tsmHistorical)
        assertEquals(25L, row.vendorSellPrice)
    }

    @Test
    fun `search filters by minSaleRatePercent excluding rows below threshold`() {
        seedAuctionData()
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate, saleRate = "0.25000000")

        val matching =
            service.search(
                regionCode = "eu",
                realmSlug = "argent-dawn",
                localeOverride = null,
                page = 0,
                pageSize = 10,
                sortBy = "itemName",
                sortDirection = "asc",
                query = "potion",
                qualityIds = null,
                itemClassIds = null,
                itemSubclassIds = null,
                expansionIds = null,
                recipeOnly = null,
                minPrice = null,
                maxPrice = null,
                minQuantity = null,
                maxQuantity = null,
                minSaleRatePercent = 20.0,
            )
        assertEquals(2, matching.page.totalItems)

        val excluded =
            service.search(
                regionCode = "eu",
                realmSlug = "argent-dawn",
                localeOverride = null,
                page = 0,
                pageSize = 10,
                sortBy = "itemName",
                sortDirection = "asc",
                query = "potion",
                qualityIds = null,
                itemClassIds = null,
                itemSubclassIds = null,
                expansionIds = null,
                recipeOnly = null,
                minPrice = null,
                maxPrice = null,
                minQuantity = null,
                maxQuantity = null,
                minSaleRatePercent = 30.0,
            )
        assertEquals(0, excluded.page.totalItems)
    }

    @Test
    fun `search filters by minSoldPerDay excluding rows below threshold`() {
        seedAuctionData()
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate, soldPerDay = "1.50000000")

        val matching =
            service.search(
                regionCode = "eu",
                realmSlug = "argent-dawn",
                localeOverride = null,
                page = 0,
                pageSize = 10,
                sortBy = "itemName",
                sortDirection = "asc",
                query = "potion",
                qualityIds = null,
                itemClassIds = null,
                itemSubclassIds = null,
                expansionIds = null,
                recipeOnly = null,
                minPrice = null,
                maxPrice = null,
                minQuantity = null,
                maxQuantity = null,
                minSoldPerDay = 1.0,
            )
        assertEquals(2, matching.page.totalItems)

        val excluded =
            service.search(
                regionCode = "eu",
                realmSlug = "argent-dawn",
                localeOverride = null,
                page = 0,
                pageSize = 10,
                sortBy = "itemName",
                sortDirection = "asc",
                query = "potion",
                qualityIds = null,
                itemClassIds = null,
                itemSubclassIds = null,
                expansionIds = null,
                recipeOnly = null,
                minPrice = null,
                maxPrice = null,
                minQuantity = null,
                maxQuantity = null,
                minSoldPerDay = 2.0,
            )
        assertEquals(0, excluded.page.totalItems)
    }

    @Test
    fun `search includes commodity-only items in unfiltered results with default itemName sort`() {
        seedAuctionData()
        AuctionSearchTestFixtures.seedCommodityOnlyItem(jdbcTemplate)

        val result =
            service.search(
                regionCode = "eu",
                realmSlug = "argent-dawn",
                localeOverride = null,
                page = 0,
                pageSize = 10,
                sortBy = "itemName",
                sortDirection = "asc",
                query = null,
                qualityIds = null,
                itemClassIds = null,
                itemSubclassIds = null,
                expansionIds = null,
                recipeOnly = null,
                minPrice = null,
                maxPrice = null,
                minQuantity = null,
                maxQuantity = null,
            )

        assertEquals(3, result.page.totalItems)
        val commodityRow = result.items.single { it.item.id == 19020 }
        assertEquals("commodity", commodityRow.preferredScope)
        assertEquals(555L, commodityRow.listingPrice)
        assertEquals(true, commodityRow.commodityOnly)
    }

    @Test
    fun `search exposes the item rank only for the second and later items with the same name`() {
        seedAuctionData()
        AuctionSearchTestFixtures.seedCommodityOnlyItem(jdbcTemplate)
        jdbcTemplate.update("UPDATE item SET rank = 2 WHERE id = 19019")
        jdbcTemplate.update("UPDATE item SET rank = 1 WHERE id = 19020")

        val unfiltered = searchItems(query = null).associate { it.item.id to it.item.rank }
        val byName = searchItems(query = "potion").first()

        assertEquals(mapOf(19019 to 2, 19020 to null), unfiltered)
        assertEquals(2, byName.item.rank)
    }

    @Test
    fun `search sorts by selectedPrice using unified listing copper`() {
        seedAuctionData()
        AuctionSearchTestFixtures.seedCommodityOnlyItem(jdbcTemplate)

        val asc =
            service.search(
                regionCode = "eu",
                realmSlug = "argent-dawn",
                localeOverride = null,
                page = 0,
                pageSize = 10,
                sortBy = "selectedPrice",
                sortDirection = "asc",
                query = null,
                qualityIds = null,
                itemClassIds = null,
                itemSubclassIds = null,
                expansionIds = null,
                recipeOnly = null,
                minPrice = null,
                maxPrice = null,
                minQuantity = null,
                maxQuantity = null,
            )
        assertEquals(3, asc.page.totalItems)
        assertEquals(listOf(19020, 19019, 19019), asc.items.map { it.item.id })

        val desc =
            service.search(
                regionCode = "eu",
                realmSlug = "argent-dawn",
                localeOverride = null,
                page = 0,
                pageSize = 10,
                sortBy = "selectedPrice",
                sortDirection = "desc",
                query = null,
                qualityIds = null,
                itemClassIds = null,
                itemSubclassIds = null,
                expansionIds = null,
                recipeOnly = null,
                minPrice = null,
                maxPrice = null,
                minQuantity = null,
                maxQuantity = null,
            )
        assertEquals(listOf(19019, 19019, 19020), desc.items.map { it.item.id })
    }

    @Test
    fun `search sorts unfiltered results by TSM sale rate and sold per day`() {
        seedAuctionData()
        AuctionSearchTestFixtures.seedCommodityOnlyItem(jdbcTemplate)
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate, itemId = 19019, saleRate = "0.25000000", soldPerDay = "1.50000000")
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate, itemId = 19020, saleRate = "0.50000000", soldPerDay = "0.50000000")

        assertEquals(listOf(19020, 19019, 19019), searchItemIdsSortedBy("saleRate", "desc"))
        assertEquals(listOf(19019, 19019, 19020), searchItemIdsSortedBy("saleRate", "asc"))
        assertEquals(listOf(19019, 19019, 19020), searchItemIdsSortedBy("soldPerDay", "desc"))
        assertEquals(listOf(19020, 19019, 19019), searchItemIdsSortedBy("soldPerDay", "asc"))
    }

    @Test
    fun `search uses the snapshot sale estimate for items without a TSM metric`() {
        seedAuctionData()
        AuctionSearchTestFixtures.seedCommodityOnlyItem(jdbcTemplate)
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate, itemId = 19019, saleRate = "0.25000000", soldPerDay = "1.50000000")
        // 28 of 40 ended units sold in 14 days: sale rate 0.7 and 2 sold per day, used for item 19020 only.
        AuctionSearchTestFixtures.seedSales(jdbcTemplate, sold = 28, unsold = 12)

        assertEquals(listOf(19020, 19019, 19019), searchItemIdsSortedBy("saleRate", "desc"))
        assertEquals(listOf(19020, 19019, 19019), searchItemIdsSortedBy("soldPerDay", "desc"))
    }

    @Test
    fun `search sorted by sale rate keeps items without TSM metrics last`() {
        seedAuctionData()
        AuctionSearchTestFixtures.seedCommodityOnlyItem(jdbcTemplate)
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate, itemId = 19020)

        assertEquals(listOf(19020, 19019, 19019), searchItemIdsSortedBy("saleRate", "desc"))
        assertEquals(listOf(19020, 19019, 19019), searchItemIdsSortedBy("saleRate", "asc"))
    }

    @Test
    fun `search includes commodity-only items with null selected realm price`() {
        seedAuctionData()
        AuctionSearchTestFixtures.seedCommodityOnlyItem(jdbcTemplate)

        val result =
            service.search(
                regionCode = "eu",
                realmSlug = "argent-dawn",
                localeOverride = null,
                page = 0,
                pageSize = 10,
                sortBy = "itemName",
                sortDirection = "asc",
                query = "copper dust",
                qualityIds = null,
                itemClassIds = null,
                itemSubclassIds = null,
                expansionIds = null,
                recipeOnly = null,
                minPrice = null,
                maxPrice = null,
                minQuantity = null,
                maxQuantity = null,
            )

        val row = result.items.single { it.item.id == 19020 }
        assertNull(row.selectedRealm?.price)
        assertNull(row.selectedRealm?.quantity)
        assertEquals(555L, row.commodity?.price)
        assertEquals(99L, row.commodity?.quantity)
        assertEquals("commodity", row.preferredScope)
        assertEquals(555L, row.listingPrice)
        assertEquals(99L, row.listingQuantity)
        assertEquals(true, row.commodityOnly)
    }

    @Test
    fun `empty localized item names fall back to English`() {
        seedAuctionData()
        jdbcTemplate.update("UPDATE locale SET de_de = '' WHERE id = 1")

        listOf("itemName", "price").forEach { sortBy ->
            val result =
                service.search(
                    regionCode = "eu",
                    realmSlug = "argent-dawn",
                    localeOverride = "de_DE",
                    page = 0,
                    pageSize = 10,
                    sortBy = sortBy,
                    sortDirection = "asc",
                    query = null,
                    qualityIds = null,
                    itemClassIds = null,
                    itemSubclassIds = null,
                    expansionIds = null,
                    recipeOnly = null,
                    minPrice = null,
                    maxPrice = null,
                    minQuantity = null,
                    maxQuantity = null,
                )

            assertEquals(setOf("Healing Potion"), result.items.filter { it.item.id == 19019 }.map { it.item.name }.toSet())
        }
    }

    @Test
    fun `search supports explicit locale override filters and pagination totals`() {
        seedAuctionData()

        val result =
            service.search(
                regionCode = "eu",
                realmSlug = "argent-dawn",
                localeOverride = "de_DE",
                page = 0,
                pageSize = 10,
                sortBy = "itemName",
                sortDirection = "asc",
                query = "heiltrank",
                qualityIds = listOf(3),
                itemClassIds = listOf(2),
                itemSubclassIds = listOf(7),
                expansionIds = null,
                recipeOnly = true,
                minPrice = 500,
                maxPrice = 1_500,
                minQuantity = 1,
                maxQuantity = 10,
            )

        assertEquals(2, result.page.totalItems)
        assertEquals(
            "Heiltrank",
            result.items.first()
                .item.name,
        )
        assertEquals(1, result.page.totalPages)
    }

    @Test
    fun `filters are derived from database values`() {
        seedAuctionData()
        jdbcTemplate.update("UPDATE item SET expansion_id = 1 WHERE id = 19019")

        // en_US gives this test its own filters cache key, unaffected by responses cached by other tests.
        val result = service.filters("eu", "argent-dawn", "en_US")

        val quality = result.filters.single { it.id == "qualityIds" }
        assertTrue(quality.options.orEmpty().any { it.id == "3" && it.label == "Rare" })
        val itemSubclass = result.filters.single { it.id == "itemSubclassIds" }
        assertTrue(itemSubclass.options.orEmpty().any { it.id == "7" && it.parentId == "2" })
        val priceFilter = result.filters.single { it.id == "price" }
        assertEquals(null, priceFilter.min)
        assertEquals(null, priceFilter.max)
        val quantityFilter = result.filters.single { it.id == "quantity" }
        assertEquals(null, quantityFilter.min)
        assertEquals(null, quantityFilter.max)
        val saleRateFilter = result.filters.single { it.id == "saleRatePercent" }
        assertEquals("Sale rate %", saleRateFilter.label)
        val soldPerDayFilter = result.filters.single { it.id == "soldPerDay" }
        assertEquals("Avg sold/day", soldPerDayFilter.label)
        val expansion = result.filters.single { it.id == "expansionIds" }
        assertEquals(listOf("1" to "Vanilla"), expansion.options.orEmpty().map { it.id to it.label })
    }

    @Test
    fun `search filters by expansion id`() {
        seedAuctionData()
        jdbcTemplate.update("UPDATE item SET expansion_id = 1 WHERE id = 19019")

        val matching =
            service.search(
                regionCode = "eu",
                realmSlug = "argent-dawn",
                localeOverride = null,
                page = 0,
                pageSize = 10,
                sortBy = "itemName",
                sortDirection = "asc",
                query = null,
                qualityIds = null,
                itemClassIds = null,
                itemSubclassIds = null,
                expansionIds = listOf(1),
                recipeOnly = null,
                minPrice = null,
                maxPrice = null,
                minQuantity = null,
                maxQuantity = null,
            )
        assertEquals(2, matching.page.totalItems)

        val nonMatching =
            service.search(
                regionCode = "eu",
                realmSlug = "argent-dawn",
                localeOverride = null,
                page = 0,
                pageSize = 10,
                sortBy = "itemName",
                sortDirection = "asc",
                query = null,
                qualityIds = null,
                itemClassIds = null,
                itemSubclassIds = null,
                expansionIds = listOf(2),
                recipeOnly = null,
                minPrice = null,
                maxPrice = null,
                minQuantity = null,
                maxQuantity = null,
            )
        assertEquals(0, nonMatching.page.totalItems)
    }

    @Test
    fun `quality filter options are sorted from common to artifact without duplicates`() {
        seedAuctionData()
        val commonName = insertLocale(30, "Common", "Gewoehnlich", "ITEM_QUALITY", "COMMON", "name")
        val uncommonName = insertLocale(31, "Uncommon", "Ungewoehnlich", "ITEM_QUALITY", "UNCOMMON", "name")
        val epicName = insertLocale(32, "Epic", "Episch", "ITEM_QUALITY", "EPIC", "name")
        val legendaryName = insertLocale(33, "Legendary", "Legendär", "ITEM_QUALITY", "LEGENDARY", "name")
        val artifactName = insertLocale(34, "Artifact", "Artefakt", "ITEM_QUALITY", "ARTIFACT", "name")
        jdbcTemplate.update("INSERT INTO item_quality (internal_id, type, name_id) VALUES (1, 'COMMON', ?)", commonName)
        jdbcTemplate.update("INSERT INTO item_quality (internal_id, type, name_id) VALUES (2, 'UNCOMMON', ?)", uncommonName)
        jdbcTemplate.update("INSERT INTO item_quality (internal_id, type, name_id) VALUES (4, 'EPIC', ?)", epicName)
        jdbcTemplate.update("INSERT INTO item_quality (internal_id, type, name_id) VALUES (5, 'LEGENDARY', ?)", legendaryName)
        jdbcTemplate.update("INSERT INTO item_quality (internal_id, type, name_id) VALUES (6, 'ARTIFACT', ?)", artifactName)

        val result = service.filters("eu", "argent-dawn", null)
        val quality = result.filters.single { it.id == "qualityIds" }
        val options = quality.options.orEmpty()

        assertEquals(listOf("1", "2", "3", "4", "5", "6"), options.map { it.id })
        assertEquals(
            listOf("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "ARTIFACT"),
            options.map { it.qualityType },
        )
        assertEquals(options.map { it.qualityType }.toSet().size, options.size)
    }

    @Test
    fun `filters include lookup values not present in current market result set`() {
        seedAuctionData()
        val extraQualityName = insertLocale(20, "Epic", "Episch", "ITEM_QUALITY", "EPIC", "name")
        val extraClassName = insertLocale(21, "Armor", "Ruestung", "ITEM_CLASS", "4", "name")
        val extraSubclassName = insertLocale(22, "Mail", "Kette", "ITEM_SUBCLASS", "4:3", "displayName")
        jdbcTemplate.update("INSERT INTO item_quality (internal_id, type, name_id) VALUES (4, 'EPIC', ?)", extraQualityName)
        jdbcTemplate.update("INSERT INTO item_class (id, name_id) VALUES (4, ?)", extraClassName)
        jdbcTemplate.update(
            """
            INSERT INTO item_subclass (
                internal_id, class_id, hide_subclass_in_tooltips, subclass_id, display_name_id, item_class_owner_id
            ) VALUES (610, 4, 0, 3, ?, 4)
            """.trimIndent(),
            extraSubclassName,
        )

        val result = service.filters("eu", "argent-dawn", "de_DE")

        val quality = result.filters.single { it.id == "qualityIds" }
        assertTrue(quality.options.orEmpty().any { it.id == "4" && it.label == "Episch" })
        val itemClass = result.filters.single { it.id == "itemClassIds" }
        assertTrue(itemClass.options.orEmpty().any { it.id == "4" && it.label == "Ruestung" })
        val itemSubclass = result.filters.single { it.id == "itemSubclassIds" }
        assertTrue(itemSubclass.options.orEmpty().any { it.id == "3" && it.label == "Kette" && it.parentId == "4" })
    }

    private fun searchItemIdsSortedBy(
        sortBy: String,
        sortDirection: String,
    ): List<Int> =
        service
            .search(
                regionCode = "eu",
                realmSlug = "argent-dawn",
                localeOverride = null,
                page = 0,
                pageSize = 10,
                sortBy = sortBy,
                sortDirection = sortDirection,
                query = null,
                qualityIds = null,
                itemClassIds = null,
                itemSubclassIds = null,
                expansionIds = null,
                recipeOnly = null,
                minPrice = null,
                maxPrice = null,
                minQuantity = null,
                maxQuantity = null,
            ).items
            .map { it.item.id }

    private fun searchItems(query: String?) =
        service
            .search(
                regionCode = "eu",
                realmSlug = "argent-dawn",
                localeOverride = null,
                page = 0,
                pageSize = 10,
                sortBy = "itemName",
                sortDirection = "asc",
                query = query,
                qualityIds = null,
                itemClassIds = null,
                itemSubclassIds = null,
                expansionIds = null,
                recipeOnly = null,
                minPrice = null,
                maxPrice = null,
                minQuantity = null,
                maxQuantity = null,
            ).items

    private fun seedAuctionData() {
        AuctionSearchTestFixtures.seedAuctionData(jdbcTemplate)
    }

    private fun insertLocale(
        id: Long,
        enGb: String,
        deDe: String,
        sourceType: String,
        sourceKey: String,
        sourceField: String,
    ): Long {
        jdbcTemplate.update(
            """
            INSERT INTO locale (id, en_gb, en_us, de_de, source_type, source_key, source_field)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            id,
            enGb,
            enGb,
            deDe,
            sourceType,
            sourceKey,
            sourceField,
        )
        return id
    }
}
