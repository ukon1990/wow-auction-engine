package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.config.MVCIntegrationTest
import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private const val RETAIL_HOUSE = 1084
private const val EU_COMMODITY = -2
private const val FOREVER_PVP_HORDE = 2_000_113
private const val CRAFTER = "Crafter-ArgentDawn"
private const val PIGMENT = 39151
private val PRIVATE_TABLES =
    listOf("addon_character", "addon_holding", "addon_warband_holding", "addon_ledger_event", "addon_income", "addon_salvage_event", "addon_salvage_result")

class AddonPersonalDataControllerIntegrationTest : MVCIntegrationTest() {
    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    private val imports = "/api/profile/addon-imports"
    private val data = "/api/profile/addon-data"
    private val hourAgo = Instant.now().epochSecond - 3600
    private val hourAgoMs = hourAgo * 1000
    private val today = LocalDate.now(ZoneOffset.UTC).toEpochDay().toInt()

    @Test
    fun `anonymous callers are rejected`() {
        mvcPut("$imports/1/personal", section(), actor = null).andExpect(status().isUnauthorized)
        listOf("inventory", "ledger", "profit", "items/100").forEach {
            mvcGet("$data/$it?gameVersion=retail", actor = null).andExpect(status().isUnauthorized)
        }
        mvcDelete(data, actor = null).andExpect(status().isUnauthorized)
    }

    @Test
    fun `inventory values retail holdings at the realm house, else the commodity house`() {
        seedRetailRealm()
        house(RETAIL_HOUSE)
        house(EU_COMMODITY)
        listing(RETAIL_HOUSE, itemId = 100, buyout = 50)
        listing(EU_COMMODITY, itemId = 100, buyout = 999)
        listing(EU_COMMODITY, itemId = 200, buyout = 7)
        uploadComplete(section(holdings = listOf(holding(CRAFTER, 100 to 2, 200 to 10, 300 to 1)), warband = listOf(100 to 1)))

        mvcGet("$data/inventory?gameVersion=retail")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.characters[0].key").value(CRAFTER))
            .andExpect(jsonPath("$.characters[0].money").value(12345))
            .andExpect(jsonPath("$.money").value(12345))
            .andExpect(jsonPath("$.items[?(@.itemId == 100)].warband").value(1))
            .andExpect(jsonPath("$.items[?(@.itemId == 100)].value").value(150))
            .andExpect(jsonPath("$.items[?(@.itemId == 200)].unitPrice").value(7))
            .andExpect(jsonPath("$.totalValue").value(220))
            .andExpect(jsonPath("$.itemCount").value(3))
            .andExpect(jsonPath("$.unpricedCount").value(1))
    }

    @Test
    fun `a forever character is valued at its forever house price`() {
        seedRetailRealm()
        house(RETAIL_HOUSE)
        house(FOREVER_PVP_HORDE)
        listing(RETAIL_HOUSE, itemId = 100, buyout = 50)
        listing(FOREVER_PVP_HORDE, itemId = 100, buyout = 80)
        uploadComplete(section(holdings = listOf(holding(CRAFTER, 100 to 1))))
        uploadComplete(section(holdings = listOf(holding(CRAFTER, 100 to 1))), gameVersion = "forever")

        mvcGet("$data/inventory?gameVersion=retail").andExpect(jsonPath("$.totalValue").value(50))
        mvcGet("$data/inventory?gameVersion=forever").andExpect(jsonPath("$.totalValue").value(80))
    }

    @Test
    fun `only the newest complete import's holdings are shown`() {
        uploadComplete(section(holdings = listOf(holding(CRAFTER, 100 to 1))))
        uploadComplete(section(holdings = listOf(holding(CRAFTER, 200 to 1))))

        mvcGet("$data/inventory?gameVersion=retail")
            .andExpect(jsonPath("$.items", hasSize<Any>(1)))
            .andExpect(jsonPath("$.items[0].itemId").value(200))
    }

    @Test
    fun `re-uploading the same ledger does not duplicate events`() {
        val events = listOf(event("sell", itemId = 100, quantity = 2, total = 200), event("buy", itemId = 100, quantity = 1, total = 60))
        uploadComplete(section(ledger = events))
        val second = uploadComplete(section(ledger = events))

        mvcGet("$data/ledger?gameVersion=retail").andExpect(jsonPath("$.total").value(2))
        assertThat(jdbcTemplate.queryForObject("SELECT JSON_EXTRACT(counts, '$.ledgerEvents') FROM addon_import WHERE id = ?", Int::class.java, second)).isZero()
    }

    @Test
    fun `same-second trades at different prices and repeated identical events are all kept`() {
        val repeat = event("sell", itemId = 100, total = 50)
        val events = listOf(repeat, repeat, event("sell", itemId = 100, total = 60))
        uploadComplete(section(ledger = events))
        uploadComplete(section(ledger = events))

        mvcGet("$data/ledger?gameVersion=retail").andExpect(jsonPath("$.total").value(3))
    }

    @Test
    fun `deleting the older import keeps events the newer import carries`() {
        val events = listOf(event("sell", itemId = 100, total = 50))
        val older = uploadComplete(section(ledger = events))
        uploadComplete(section(ledger = events))

        mvcDelete("$imports/$older").andExpect(status().isNoContent)

        mvcGet("$data/ledger?gameVersion=retail").andExpect(jsonPath("$.total").value(1))
    }

    @Test
    fun `deleting the newest import keeps every event under the previous one`() {
        val first = event("sell", itemId = 100, total = 50)
        val previous = uploadComplete(section(ledger = listOf(first)))
        val newest = uploadComplete(section(ledger = listOf(first, event("buy", itemId = 200, total = 10))))

        mvcDelete("$imports/$newest").andExpect(status().isNoContent)

        mvcGet("$data/ledger?gameVersion=retail").andExpect(jsonPath("$.total").value(2))
        assertThat(jdbcTemplate.queryForList("SELECT DISTINCT import_id FROM addon_ledger_event", Long::class.java)).containsExactly(previous)
    }

    @Test
    fun `a failed upload leaves older events readable and intact`() {
        val first = event("sell", itemId = 100, total = 50)
        val complete = uploadComplete(section(ledger = listOf(first)))
        val failed = createImport()
        mvcPut("$imports/$failed/personal", section(ledger = listOf(first, event("buy", itemId = 200)))).andExpect(status().isNoContent)

        mvcDelete("$imports/$failed").andExpect(status().isNoContent)

        mvcGet("$data/ledger?gameVersion=retail").andExpect(jsonPath("$.total").value(1))
        assertThat(jdbcTemplate.queryForList("SELECT import_id FROM addon_ledger_event", Long::class.java)).containsExactly(complete)
    }

    @Test
    fun `deleting the newest import falls back to the replaced one`() {
        uploadComplete(section(holdings = listOf(holding(CRAFTER, 100 to 1))))
        val newest = uploadComplete(section(holdings = listOf(holding(CRAFTER, 200 to 1))))

        mvcDelete("$imports/$newest").andExpect(status().isNoContent)

        mvcGet("$data/inventory?gameVersion=retail").andExpect(jsonPath("$.items[0].itemId").value(100))
        mvcGet("$data/items/100?gameVersion=retail").andExpect(jsonPath("$.inStock").value(1))
    }

    @Test
    fun `events of an upload in progress are not shown`() {
        val id = createImport()
        mvcPut("$imports/$id/personal", section(ledger = listOf(event("sell", itemId = 100)))).andExpect(status().isNoContent)

        mvcGet("$data/ledger?gameVersion=retail").andExpect(jsonPath("$.total").value(0))
    }

    @Test
    fun `ledger filters by kind, counts every kind and pages newest first`() {
        uploadComplete(
            section(
                ledger =
                    listOf(
                        event("sell", itemId = 100, ts = hourAgoMs - 10),
                        event("sell", itemId = 100, quantity = 3),
                        event("expired", itemId = 100),
                        event("buy", itemId = 200),
                    ),
            ),
        )

        mvcGet("$data/ledger?gameVersion=retail&kind=sell&pageSize=1&page=0")
            .andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.events", hasSize<Any>(1)))
            .andExpect(jsonPath("$.events[0].character").value(CRAFTER))
            .andExpect(jsonPath("$.characters[0]").value(CRAFTER))
            .andExpect(jsonPath("$.events[0].quantity").value(3))
            .andExpect(jsonPath("$.kindCounts.sell").value(2))
            .andExpect(jsonPath("$.kindCounts.buy").value(1))
        mvcGet("$data/ledger?gameVersion=retail&itemId=200").andExpect(jsonPath("$.total").value(1))
        mvcGet("$data/ledger?gameVersion=retail&kind=nope").andExpect(status().isBadRequest)
    }

    @Test
    fun `profit sums income by source and day and trades per item`() {
        uploadComplete(
            section(
                ledger =
                    listOf(
                        event("sell", itemId = 100, quantity = 2, total = 200, net = 190),
                        event("cancel", itemId = 100, quantity = 2),
                        event("buy", itemId = 100, quantity = 1, total = 60),
                    ),
                income = listOf(income("auction", gain = 190, spend = 60), income("vendor", gain = 10, spend = 0)),
            ),
        )

        mvcGet("$data/profit?gameVersion=retail&days=7")
            .andExpect(jsonPath("$.income").value(200))
            .andExpect(jsonPath("$.spent").value(60))
            .andExpect(jsonPath("$.profit").value(140))
            .andExpect(jsonPath("$.incomeBySource.auction").value(190))
            .andExpect(jsonPath("$.days[0].day").value(LocalDate.ofEpochDay(today.toLong()).toString()))
            .andExpect(jsonPath("$.items[0].sold").value(2))
            .andExpect(jsonPath("$.items[0].posted").value(4))
            .andExpect(jsonPath("$.items[0].saleRate").value(0.5))
            .andExpect(jsonPath("$.items[0].avgSale").value(100))
            .andExpect(jsonPath("$.items[0].profit").value(130))
    }

    @Test
    fun `item summary shows stock and recent sales, averaging over priced sales only`() {
        uploadComplete(
            section(
                holdings = listOf(holding(CRAFTER, 100 to 3)),
                warband = listOf(100 to 2),
                ledger = listOf(event("sell", itemId = 100, total = 40), event("sell", itemId = 100), event("expired", itemId = 100)),
            ),
        )

        mvcGet("$data/items/100?gameVersion=retail")
            .andExpect(jsonPath("$.inStock").value(5))
            .andExpect(jsonPath("$.characters").value(1))
            .andExpect(jsonPath("$.sold").value(2))
            .andExpect(jsonPath("$.saleRate").value(2.0 / 3))
            .andExpect(jsonPath("$.avgSale").value(40))
    }

    @Test
    fun `other users see nothing and cannot store into the import`() {
        val id = uploadComplete(section(holdings = listOf(holding(CRAFTER, 100 to 1)), ledger = listOf(event("sell", itemId = 100))))
        val uploading = createImport()

        mvcPut("$imports/$uploading/personal", section(), otherUser).andExpect(status().isNotFound)
        mvcPut("$imports/$id/personal", section(), otherUser).andExpect(status().isNotFound)
        listOf(otherUser, admin).forEach {
            mvcGet("$data/inventory?gameVersion=retail", it).andExpect(jsonPath("$.items", hasSize<Any>(0)))
            mvcGet("$data/ledger?gameVersion=retail", it).andExpect(jsonPath("$.total").value(0))
            mvcGet("$data/items/100?gameVersion=retail", it).andExpect(jsonPath("$.inStock").value(0))
        }
    }

    @Test
    fun `admin stores and reads their own data like any user`() {
        uploadComplete(section(holdings = listOf(holding(CRAFTER, 100 to 1))), actor = admin)

        mvcGet("$data/inventory?gameVersion=retail", admin).andExpect(jsonPath("$.items", hasSize<Any>(1)))
    }

    @Test
    fun `invalid personal sections are rejected`() {
        val uploading = createImport()
        val contributed = createImport(personal = false)

        mvcPut("$imports/$uploading/personal", section(holdings = listOf(holding("Stranger-Realm", 100 to 1)))).andExpect(status().isBadRequest)
        mvcPut("$imports/$contributed/personal", section()).andExpect(status().isBadRequest)
        mvcPost("$imports/$uploading/complete").andExpect(status().isOk)
        mvcPut("$imports/$uploading/personal", section()).andExpect(status().isConflict)
        mvcGet("$data/inventory?gameVersion=classic").andExpect(status().isBadRequest)
    }

    @Test
    fun `deleting the only import deletes its personal rows and events, and a contributing one stays unlinked`() {
        listOf(false, true).forEach { contribute ->
            val id = uploadComplete(everything(), contribute = contribute)

            mvcDelete("$imports/$id").andExpect(status().isNoContent)

            PRIVATE_TABLES.forEach { assertThat(rows(it)).describedAs(it).isZero() }
            mvcGet(imports).andExpect(jsonPath("$", hasSize<Any>(0)))
        }
        assertThat(jdbcTemplate.queryForList("SELECT owner_subject FROM addon_import WHERE NOT personal", String::class.java))
            .singleElement()
            .matches { it!!.startsWith("anonymous:") }
    }

    @Test
    fun `deleting all personal data removes every private row and setting of the caller only, for every game version`() {
        uploadComplete(everything(), actor = otherUser)
        val others = PRIVATE_TABLES.associateWith { rows(it) }
        uploadComplete(everything())
        uploadComplete(everything(), contribute = true)
        uploadComplete(everything(), gameVersion = "forever")
        listOf(user, otherUser).forEach { mvcPut("$data/settings", mapOf("preferOwnSaleRates" to false), it).andExpect(status().isOk) }

        mvcDelete(data).andExpect(status().isNoContent)
        mvcDelete(data, admin).andExpect(status().isNoContent)

        assertThat(PRIVATE_TABLES.associateWith { rows(it) }).isEqualTo(others)
        mvcGet(imports).andExpect(jsonPath("$", hasSize<Any>(0)))
        mvcGet(imports, otherUser).andExpect(jsonPath("$", hasSize<Any>(1)))
        mvcGet("$data/settings").andExpect(jsonPath("$.preferOwnSaleRates").value(true))
        mvcGet("$data/settings", otherUser).andExpect(jsonPath("$.preferOwnSaleRates").value(false))
        val owners = jdbcTemplate.queryForList("SELECT owner_subject FROM addon_import ORDER BY id", String::class.java)
        assertThat(owners).hasSize(2).startsWith(otherUser.subject)
        assertThat(owners[1]).startsWith("anonymous:")
    }

    @Test
    fun `the salvage log is kept by natural key, repeats survive and a re-upload updates the worths`() {
        val entries = listOf(salvage(worth = 10), salvage(worth = 10), salvage(action = "disenchant", itemId = 2000))
        uploadComplete(section(salvage = entries))
        val second = uploadComplete(section(salvage = entries.map { it + ("itemWorth" to 20) }))

        assertThat(jdbcTemplate.queryForObject("SELECT JSON_EXTRACT(counts, '$.salvageLog') FROM addon_import WHERE id = ?", Int::class.java, second)).isZero()
        assertThat(jdbcTemplate.queryForList("SELECT item_worth FROM addon_salvage_event", Long::class.java)).containsOnly(20L)
        assertThat(jdbcTemplate.queryForList("SELECT DISTINCT import_id FROM addon_salvage_event", Long::class.java)).containsExactly(second)
        assertThat(jdbcTemplate.queryForList("SELECT CONCAT(item_id, 'x', quantity, '@', worth) FROM addon_salvage_result", String::class.java))
            .containsOnly("${PIGMENT}x5@3")
            .hasSize(3)
    }

    @Test
    fun `salvage logs belong to their owner and their characters only`() {
        val uploading = createImport()
        mvcPut("$imports/$uploading/personal", section(salvage = listOf(salvage() + ("character" to "Stranger-Realm")))).andExpect(status().isBadRequest)

        uploadComplete(section(salvage = listOf(salvage())))
        uploadComplete(section(salvage = listOf(salvage())), actor = otherUser)

        assertThat(jdbcTemplate.queryForList("SELECT owner_subject FROM addon_salvage_event ORDER BY 1", String::class.java))
            .containsExactly(otherUser.subject, user.subject)
    }

    @Test
    fun `item summary lists the owner's destroys of the item, newest first, to the owner only`() {
        uploadComplete(section(salvage = listOf(salvage(worth = 10), salvage(itemId = 2450), salvage(ts = hourAgoMs + 1))))

        mvcGet("$data/items/2449?gameVersion=retail")
            .andExpect(jsonPath("$.salvage", hasSize<Any>(2)))
            .andExpect(jsonPath("$.salvage[0].itemWorth").doesNotExist())
            .andExpect(jsonPath("$.salvage[1].action").value("mill"))
            .andExpect(jsonPath("$.salvage[1].inputs").value(5))
            .andExpect(jsonPath("$.salvage[1].itemWorth").value(10))
            .andExpect(jsonPath("$.salvage[1].resultsWorth").value(15))
            .andExpect(jsonPath("$.salvage[1].results[0].itemId").value(PIGMENT))
            .andExpect(jsonPath("$.salvage[1].results[0].quantity").value(5))
        listOf(otherUser, admin).forEach { mvcGet("$data/items/2449?gameVersion=retail", it).andExpect(jsonPath("$.salvage", hasSize<Any>(0))) }
    }

    private fun rows(table: String) = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM $table", Int::class.java)!!

    private fun everything() =
        section(
            holdings = listOf(holding(CRAFTER, 100 to 1)),
            warband = listOf(100 to 1),
            ledger = listOf(event("sell", itemId = 100)),
            income = listOf(income("auction", gain = 1, spend = 0)),
            salvage = listOf(salvage()),
        )

    private fun createImport(
        gameVersion: String = "retail",
        personal: Boolean = true,
        actor: Actor = user,
        contribute: Boolean = !personal,
    ): Long {
        val character = mapOf("name" to "Crafter", "realm" to "ArgentDawn", "faction" to "horde")
        val upload =
            mapOf(
                "gameVersion" to gameVersion,
                "region" to "eu",
                "addonVersion" to "1.2.0",
                "formats" to mapOf("personal" to 1),
                "personal" to personal,
                "contribute" to contribute,
                "characters" to listOf(if (gameVersion == "forever") character + ("foreverRuleset" to "pvp") else character),
            )
        mvcPost(imports, upload, actor).andExpect(status().isCreated)
        return jdbcTemplate.queryForObject("SELECT MAX(id) FROM addon_import", Long::class.java)!!
    }

    private fun uploadComplete(
        section: Map<String, Any>,
        gameVersion: String = "retail",
        actor: Actor = user,
        contribute: Boolean = false,
    ): Long {
        val id = createImport(gameVersion, actor = actor, contribute = contribute)
        mvcPut("$imports/$id/personal", section, actor).andExpect(status().isNoContent)
        mvcPost("$imports/$id/complete", actor = actor).andExpect(status().isOk)
        return id
    }

    private fun section(
        holdings: List<Map<String, Any>> = emptyList(),
        warband: List<Pair<Int, Int>> = emptyList(),
        ledger: List<Map<String, Any?>> = emptyList(),
        income: List<Map<String, Any>> = emptyList(),
        salvage: List<Map<String, Any?>> = emptyList(),
    ) = mapOf(
        "holdings" to holdings,
        "warbandBank" to warband.map { (itemId, count) -> mapOf("itemId" to itemId, "count" to count) },
        "ledgerEvents" to ledger,
        "income" to income,
        "salvageLog" to salvage,
    )

    private fun salvage(
        action: String = "mill",
        itemId: Int = 2449,
        worth: Long? = null,
        ts: Long = hourAgoMs,
    ) = mapOf(
        "character" to CRAFTER,
        "ts" to ts,
        "action" to action,
        "itemId" to itemId,
        "inputs" to 5,
        "casts" to 1,
        "itemWorth" to worth,
        "scanAt" to hourAgo,
        "results" to listOf(mapOf("itemId" to PIGMENT, "quantity" to 5, "worth" to 3)),
    )

    private fun holding(
        character: String,
        vararg bags: Pair<Int, Int>,
    ) = mapOf(
        "character" to character,
        "money" to 12345,
        "seenAt" to hourAgo,
        "items" to bags.map { (itemId, count) -> mapOf("itemId" to itemId, "bags" to count, "bank" to 0) },
    )

    private fun event(
        kind: String,
        itemId: Int,
        quantity: Int = 1,
        total: Long? = null,
        net: Long? = null,
        ts: Long = hourAgoMs,
    ) = mapOf("character" to CRAFTER, "ts" to ts, "kind" to kind, "itemId" to itemId, "quantity" to quantity, "totalCopper" to total, "netCopper" to net)

    private fun income(
        source: String,
        gain: Long,
        spend: Long,
    ) = mapOf("character" to CRAFTER, "day" to today, "source" to source, "gain" to gain, "spend" to spend)

    private fun seedRetailRealm() {
        jdbcTemplate.update("INSERT INTO region (id, name, type) VALUES (2, 'Europe', 1)")
        house(RETAIL_HOUSE)
        jdbcTemplate.update("INSERT INTO realm (id, name, slug, region_id) VALUES (200, 'Argent Dawn', 'argent-dawn', 2)")
        jdbcTemplate.update("INSERT INTO connected_realm_realms (connected_realm_id, realms_id) VALUES (?, 200)", RETAIL_HOUSE)
    }

    /** A house with one (latest) snapshot that [listing] adds auctions to. */
    private fun house(id: Int) {
        if (jdbcTemplate.update("INSERT IGNORE INTO connected_realm (id) VALUES (?)", id) == 0) return
        jdbcTemplate.update("INSERT INTO connected_realm_update_history (auction_count, connected_realm_id) VALUES (0, ?)", id)
    }

    private fun listing(
        houseId: Int,
        itemId: Int,
        buyout: Long,
    ) {
        jdbcTemplate.update(
            """
            INSERT INTO auction (id, connected_realm_id, item_id, buyout, quantity, update_history_id)
            SELECT ?, ?, ?, ?, 1, MAX(id) FROM connected_realm_update_history WHERE connected_realm_id = ?
            """.trimIndent(),
            "$houseId-$itemId",
            houseId,
            itemId,
            buyout,
            houseId,
        )
    }
}
