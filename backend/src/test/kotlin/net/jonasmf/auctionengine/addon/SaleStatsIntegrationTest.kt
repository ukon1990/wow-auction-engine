package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.gamedata.ContributionMvcTest
import net.jonasmf.auctionengine.gamedata.contribution
import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant

private const val ITEM = 100
private const val SETTINGS = "/api/profile/addon-data/settings"

class SaleStatsIntegrationTest : ContributionMvcTest() {
    private val hourAgoMs = Instant.now().minusSeconds(3600).toEpochMilli()
    private val players = (1..3).map { Actor(subject = "player-$it") }

    private fun stats(
        gameVersion: String = "forever",
        actor: Actor? = null,
    ) = mvcGet("/api/items/$ITEM/sale-stats?gameVersion=$gameVersion&region=eu", actor).andExpect(status().isOk)

    /** [sold] sales at [price] and [unsold] expired auctions of the item, each of [quantity]. */
    private fun sell(
        actor: Actor,
        sold: Int,
        unsold: Int,
        price: Long = 100,
        gameVersion: String = "forever",
        quantity: Int = 1,
    ) {
        val sales =
            List(sold) { sale("sell", it, price, quantity) } + List(unsold) { sale("expired", it, null, quantity) }
        upload(contribution("sales" to sales), actor, collectorId = "collector-${actor.subject}", gameVersion = gameVersion)
    }

    private fun sale(
        kind: String,
        offset: Int,
        price: Long?,
        quantity: Int,
    ) = mapOf("ts" to hourAgoMs + offset, "itemId" to ITEM, "kind" to kind, "quantity" to quantity, "unitCopper" to price)

    @Test
    fun `community values appear only from the minimum number of players, with the count`() {
        sell(players[0], sold = 1, unsold = 1, price = 100)
        sell(players[1], sold = 3, unsold = 1, price = 300)

        stats()
            .andExpect(jsonPath("$.source").value("none"))
            .andExpect(jsonPath("$.saleRate").doesNotExist())
            .andExpect(jsonPath("$.minPlayers").value(3))
            .andExpect(jsonPath("$.community.players").value(2))
            .andExpect(jsonPath("$.community.posts").value(6))
            .andExpect(jsonPath("$.community.saleRate").doesNotExist())

        sell(players[2], sold = 1, unsold = 3, price = 200)

        stats()
            .andExpect(jsonPath("$.source").value("community"))
            .andExpect(jsonPath("$.saleRate").value(0.5))
            .andExpect(jsonPath("$.avgSalePrice").value(200))
            .andExpect(jsonPath("$.community.players").value(3))
    }

    @Test
    fun `the price needs the minimum number of selling players and posts count auctions`() {
        sell(players[0], sold = 1, unsold = 1, quantity = 5)
        sell(players[1], sold = 1, unsold = 1)
        sell(players[2], sold = 0, unsold = 2)

        stats()
            .andExpect(jsonPath("$.source").value("community"))
            .andExpect(jsonPath("$.saleRate").value(0.5))
            .andExpect(jsonPath("$.avgSalePrice").doesNotExist())
            .andExpect(jsonPath("$.community.posts").value(6))
    }

    @Test
    fun `blocking a contributor refreshes the community values`() {
        players.forEach { sell(it, sold = 1, unsold = 1) }
        stats().andExpect(jsonPath("$.source").value("community"))

        mvcPost("/api/admin/addon-contributors/${jdbcTemplate.queryForObject("SELECT id FROM addon_collector WHERE owner_subject = ?", Long::class.java, players[0].subject)}/block", actor = admin).andExpect(status().isNoContent)

        stats().andExpect(jsonPath("$.source").value("none")).andExpect(jsonPath("$.community.players").value(2))
    }

    @Test
    fun `retail falls back to TSM when contributions are thin`() {
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate, itemId = ITEM, saleRate = "0.25000000")
        sell(players[0], sold = 1, unsold = 0, gameVersion = "retail")

        stats("retail").andExpect(jsonPath("$.source").value("tsm")).andExpect(jsonPath("$.saleRate").value(0.25))
        stats("forever").andExpect(jsonPath("$.source").value("none"))
    }

    @Test
    fun `own values are used from 10 posts while the setting is on`() {
        players.forEach { sell(it, sold = 1, unsold = 1) }
        uploadLedger(sold = 3, unsold = 7)

        stats(actor = user)
            .andExpect(jsonPath("$.source").value("own"))
            .andExpect(jsonPath("$.saleRate").value(0.3))
            .andExpect(jsonPath("$.own.posts").value(10))
            .andExpect(jsonPath("$.community.saleRate").value(0.5))
        stats(actor = null).andExpect(jsonPath("$.source").value("community")).andExpect(jsonPath("$.own").doesNotExist())

        mvcPut(SETTINGS, mapOf("preferOwnSaleRates" to false)).andExpect(jsonPath("$.preferOwnSaleRates").value(false))

        stats(actor = user).andExpect(jsonPath("$.source").value("community")).andExpect(jsonPath("$.own.posts").value(10))
    }

    @Test
    fun `fewer than 10 own auctions do not replace the community values, whatever their quantity`() {
        players.forEach { sell(it, sold = 1, unsold = 1) }
        uploadLedger(sold = 3, unsold = 6, firstQuantity = 5)

        stats(actor = user).andExpect(jsonPath("$.source").value("community")).andExpect(jsonPath("$.own.posts").value(9))
    }

    @Test
    fun `settings are the caller's own and default to preferring own sale rates`() {
        mvcGet(SETTINGS, actor = null).andExpect(status().isUnauthorized)
        mvcPut(SETTINGS, mapOf("preferOwnSaleRates" to false), actor = null).andExpect(status().isUnauthorized)

        mvcPut(SETTINGS, mapOf("preferOwnSaleRates" to false)).andExpect(status().isOk)

        mvcGet(SETTINGS).andExpect(jsonPath("$.preferOwnSaleRates").value(false))
        mvcGet(SETTINGS, admin).andExpect(jsonPath("$.preferOwnSaleRates").value(true))
    }

    @Test
    fun `world professions are the caller's own, kept by a save without them`() {
        mvcPut(SETTINGS, mapOf("preferOwnSaleRates" to true, "worldProfessions" to listOf("skinning")), actor = null)
            .andExpect(status().isUnauthorized)

        mvcGet(SETTINGS).andExpect(jsonPath("$.worldProfessions").value(nullValue()))
        mvcPut(SETTINGS, mapOf("preferOwnSaleRates" to true, "worldProfessions" to listOf("skinning", "enchanting", "skinning")))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.worldProfessions", contains("skinning", "enchanting")))
        mvcPut(SETTINGS, mapOf("preferOwnSaleRates" to false)).andExpect(jsonPath("$.worldProfessions", contains("skinning", "enchanting")))
        mvcGet(SETTINGS, otherUser).andExpect(jsonPath("$.worldProfessions").value(nullValue()))
        mvcPut(SETTINGS, mapOf("preferOwnSaleRates" to true, "worldProfessions" to emptyList<String>()), admin)
            .andExpect(jsonPath("$.worldProfessions", hasSize<Any>(0)))

        mvcGet(SETTINGS).andExpect(jsonPath("$.worldProfessions", contains("skinning", "enchanting")))
        mvcPut(SETTINGS, mapOf("preferOwnSaleRates" to true, "worldProfessions" to listOf("fishing"))).andExpect(status().isBadRequest)
    }

    @Test
    fun `classic and unknown regions are rejected`() {
        mvcGet("/api/items/$ITEM/sale-stats?gameVersion=classic&region=eu", actor = null).andExpect(status().isBadRequest)
        mvcGet("/api/items/$ITEM/sale-stats?gameVersion=retail&region=xx", actor = null).andExpect(status().isBadRequest)
    }

    @Test
    fun `the median ignores a player far off the rest`() {
        assertThat(robustMedian(listOf(0.5, 0.5, 0.6, 0.6, 10.0))).isCloseTo(0.55, within(1e-9))
        assertThat(robustMedian(listOf(0.2, 0.4, 0.6))).isEqualTo(0.4)
        assertThat(robustMedian(emptyList())).isNull()
    }

    /** The user's personal Forever import with [sold] sales and [unsold] expired posts of the item. */
    private fun uploadLedger(
        sold: Int,
        unsold: Int,
        firstQuantity: Int = 1,
    ) {
        val character = mapOf("name" to "Crafter", "realm" to "ArgentDawn", "faction" to "horde", "foreverRuleset" to "pvp")
        val request =
            mapOf(
                "gameVersion" to "forever",
                "region" to "eu",
                "addonVersion" to "1.2.0",
                "formats" to mapOf("personal" to 1),
                "personal" to true,
                "contribute" to false,
                "characters" to listOf(character),
            )
        mvcPost("/api/profile/addon-imports", request).andExpect(status().isCreated)
        val id = jdbcTemplate.queryForObject("SELECT MAX(id) FROM addon_import", Long::class.java)!!
        val events =
            (List(sold) { "sell" } + List(unsold) { "expired" }).mapIndexed { index, kind ->
                mapOf("character" to "Crafter-ArgentDawn", "ts" to hourAgoMs + index, "kind" to kind, "itemId" to ITEM, "quantity" to if (index == 0) firstQuantity else 1, "totalCopper" to 50)
            }
        val section = mapOf("holdings" to emptyList<Any>(), "warbandBank" to emptyList<Any>(), "ledgerEvents" to events, "income" to emptyList<Any>())
        mvcPut("/api/profile/addon-imports/$id/personal", section).andExpect(status().isNoContent)
        mvcPost("/api/profile/addon-imports/$id/complete").andExpect(status().isOk)
    }
}
