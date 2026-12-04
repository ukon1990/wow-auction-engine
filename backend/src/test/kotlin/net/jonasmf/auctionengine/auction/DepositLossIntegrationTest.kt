package net.jonasmf.auctionengine.auction

import com.jayway.jsonpath.JsonPath
import net.jonasmf.auctionengine.auction.repository.depositLossSql
import net.jonasmf.auctionengine.auction.repository.expectedDepositLoss
import net.jonasmf.auctionengine.gamedata.ContributionMvcTest
import net.jonasmf.auctionengine.gamedata.contribution
import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant

private const val CRAFTED = 19019
private const val REALM = "region=eu&realmSlug=argent-dawn"

/** Crafting profit minus the expected auction deposit loss, as the Tradewright addon computes it. */
class DepositLossIntegrationTest : ContributionMvcTest() {
    @BeforeEach
    fun seed() {
        AuctionSearchTestFixtures.seedAuctionData(jdbcTemplate)
        AuctionSearchTestFixtures.addCraftingData(jdbcTemplate)
        jdbcTemplate.update("UPDATE recipe SET crafted_quantity = 2 WHERE id = 7001")
    }

    @Test
    fun `the loss matches the addon's ExpectedDepositLoss at the sale rate`() {
        fun loss(
            deposit: String,
            saleRate: String,
        ) = jdbcTemplate.queryForObject("SELECT ${depositLossSql(deposit, saleRate)}", Long::class.java)

        assertThat(loss("100", "0.25")).isEqualTo(300)
        assertThat(loss("100", "NULL")).describedAs("no sale rate counts as 0.5").isEqualTo(100)
        assertThat(loss("100", "0")).describedAs("a sale rate of 0 counts as unknown").isEqualTo(100)
        assertThat(loss("100", "1.5")).describedAs("sale rate at most 1").isEqualTo(0)
        assertThat(loss("NULL", "0.25")).describedAs("no deposit, no loss").isEqualTo(0)
        assertThat(expectedDepositLoss(100.0, 2, 0.25)).isEqualTo(600)
        assertThat(expectedDepositLoss(100.0, 1, null)).isEqualTo(100)
        assertThat(expectedDepositLoss(100.0, 1, 1.5)).isEqualTo(0)
        assertThat(expectedDepositLoss(null, 2, 0.25)).isEqualTo(0)
    }

    @Test
    fun `profit drops by the median deposit times the units crafted at the row's sale rate`() {
        val before = profit(crafting(null))
        listOf(10.0, 20.0, 90.0).forEachIndexed { index, deposit ->
            upload(contribution("itemDeposits" to listOf(mapOf("itemId" to CRAFTED, "deposit" to deposit))), Actor("player-$index"), "collector-$index")
        }

        // Median 20 per unit, 2 units, at whatever sale rate the row shows (0.5 without one).
        val row = JsonPath.read<Map<String, Any?>>(crafting(null).andReturn().response.contentAsString, "$.items[0]")
        val loss = expectedDepositLoss(20.0, 2, (row["saleRate"] as Number?)?.toDouble())
        assertThat(row["depositPerUnit"]).isEqualTo(20.0)
        assertThat((row["depositLoss"] as Number).toLong()).isEqualTo(loss)
        assertThat((row["profitCopper"] as Number).toLong()).isEqualTo(before - loss)

        jdbcTemplate.update("INSERT INTO contrib_sale_stat (game_version_id, item_id, sale_rate, players, posts) VALUES (1, $CRAFTED, 0.25, 3, 12)")
        uploadLedger(sold = 8, unsold = 2)

        // Community 0.25: 40 × 0.75 ÷ 0.25 = 120.
        listOf(null, admin).forEach { actor ->
            crafting(actor)
                .andExpect(jsonPath("$.items[0].saleRateSource").value("community"))
                .andExpect(jsonPath("$.items[0].depositLoss").value(120))
                .andExpect(jsonPath("$.items[0].profitCopper").value(before - 120))
        }
        // Own: 8 of 10 sold, 40 × 0.2 ÷ 0.8 = 10.
        crafting(user)
            .andExpect(jsonPath("$.items[0].saleRateSource").value("own"))
            .andExpect(jsonPath("$.items[0].saleRate").value(0.8))
            .andExpect(jsonPath("$.items[0].depositLoss").value(10))
        detail(user)
            .andExpect(jsonPath("$.craftings[0].saleRateSource").value("own"))
            .andExpect(jsonPath("$.craftings[0].depositLoss").value(10))
        detail(null)
            .andExpect(jsonPath("$.craftings[0].saleRateSource").value("community"))
            .andExpect(jsonPath("$.craftings[0].depositPerUnit").value(20.0))
            .andExpect(jsonPath("$.craftings[0].depositLoss").value(120))
    }

    @Test
    fun `the item detail profit and ROI include the loss`() {
        val before = JsonPath.read<Int>(detail(null).andReturn().response.contentAsString, "$.craftings[0].profit")
        upload(contribution("itemDeposits" to listOf(mapOf("itemId" to CRAFTED, "deposit" to 25.0))))

        val row = JsonPath.read<Map<String, Any?>>(detail(null).andReturn().response.contentAsString, "$.craftings[0]")
        val loss = expectedDepositLoss(25.0, 2, (row["saleRate"] as Number?)?.toDouble())
        assertThat(loss).isPositive()
        assertThat((row["depositLoss"] as Number).toLong()).isEqualTo(loss)
        assertThat((row["profit"] as Number).toLong()).isEqualTo(before - loss)
        assertThat(row["roiPercent"] as Double).isEqualTo(100.0 * (before - loss) / (row["reagentCost"] as Int))
    }

    @Test
    fun `a newer upload replaces the collector's deposit`() {
        upload(contribution("itemDeposits" to listOf(mapOf("itemId" to CRAFTED, "deposit" to 25.0))))
        upload(contribution("itemDeposits" to listOf(mapOf("itemId" to CRAFTED, "deposit" to 30.0))))

        crafting(null).andExpect(jsonPath("$.items[0].depositPerUnit").value(30.0))
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM contrib_item_deposit", Int::class.java)).isOne()
    }

    private fun profit(result: ResultActions) =
        JsonPath.read<Int>(result.andReturn().response.contentAsString, "$.items[0].profitCopper")

    private fun crafting(actor: Actor?) = mvcGet("/api/crafting/search?$REALM&includeUnlisted=true", actor).andExpect(status().isOk)

    private fun detail(actor: Actor?) =
        mvcGet("/api/auctions/items/detail?$REALM&itemId=$CRAFTED&preferredRecipeId=7001", actor).andExpect(status().isOk)

    /** The user's personal retail import with [sold] sales and [unsold] expired posts of the crafted item. */
    private fun uploadLedger(
        sold: Int,
        unsold: Int,
    ) {
        val character = mapOf("name" to "Crafter", "realm" to "ArgentDawn", "faction" to "horde")
        val request =
            mapOf(
                "gameVersion" to "retail",
                "region" to "eu",
                "addonVersion" to "1.2.0",
                "formats" to mapOf("personal" to 1),
                "personal" to true,
                "contribute" to false,
                "characters" to listOf(character),
            )
        mvcPost("/api/profile/addon-imports", request).andExpect(status().isCreated)
        val id = jdbcTemplate.queryForObject("SELECT MAX(id) FROM addon_import", Long::class.java)!!
        val ts = Instant.now().minusSeconds(3600).toEpochMilli()
        val events =
            (List(sold) { "sell" } + List(unsold) { "expired" }).mapIndexed { index, kind ->
                mapOf("character" to "Crafter-ArgentDawn", "ts" to ts + index, "kind" to kind, "itemId" to CRAFTED, "quantity" to 1, "totalCopper" to 50)
            }
        val section = mapOf("holdings" to emptyList<Any>(), "warbandBank" to emptyList<Any>(), "ledgerEvents" to events, "income" to emptyList<Any>())
        mvcPut("/api/profile/addon-imports/$id/personal", section).andExpect(status().isNoContent)
        mvcPost("/api/profile/addon-imports/$id/complete").andExpect(status().isOk)
    }
}
