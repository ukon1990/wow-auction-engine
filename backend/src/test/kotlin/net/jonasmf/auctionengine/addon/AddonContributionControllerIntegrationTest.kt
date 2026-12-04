package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.config.MVCIntegrationTest
import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures
import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers.hasLength
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant

private val TABLES = CONTRIB_TABLES

class AddonContributionControllerIntegrationTest : MVCIntegrationTest() {
    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    private val imports = "/api/profile/addon-imports"
    private val contributors = "/api/admin/addon-contributors"

    @Test
    fun `anonymous callers are rejected`() {
        mvcPut("$imports/1/contribution", section(), actor = null).andExpect(status().isUnauthorized)
        mvcDelete("/api/profile/addon-data", actor = null).andExpect(status().isUnauthorized)
        mvcGet(contributors, actor = null).andExpect(status().isUnauthorized)
        mvcPost("$contributors/1/block", actor = null).andExpect(status().isUnauthorized)
    }

    @Test
    fun `a contribution stores every part and its counts`() {
        val id = upload(section())

        TABLES.forEach { assertThat(rows(it)).describedAs(it).isPositive() }
        assertThat(rows("contrib_place")).describedAs("a sighting on a loot place is kept too").isEqualTo(4)
        assertThat(int("SELECT COUNT(*) FROM contrib_place WHERE seen AND kind = 'npc'")).isEqualTo(2)
        assertThat(rows("contrib_sale")).describedAs("identical sales are kept").isEqualTo(2)
        assertThat(int("SELECT JSON_EXTRACT(counts, '$.sales') FROM addon_import WHERE id = $id")).isEqualTo(2)
    }

    @Test
    fun `uploading the same section twice changes nothing`() {
        upload(section())
        val before = TABLES.associateWith { rows(it) }
        val second = upload(section())

        assertThat(TABLES.associateWith { rows(it) }).isEqualTo(before)
        assertThat(int("SELECT SUM(opened) FROM contrib_loot_source")).isEqualTo(10)
        assertThat(importIds("contrib_loot_item")).containsExactly(second)
    }

    @Test
    fun `a bigger count of the open epoch replaces the smaller one and an older price does not win`() {
        upload(section(opened = 10, held = 4, vendorSeenAt = 200, price = 50.0))
        upload(section(opened = 25, held = 9, vendorSeenAt = 100, price = 99.0))

        assertThat(int("SELECT opened FROM contrib_loot_source")).isEqualTo(25)
        assertThat(int("SELECT held FROM contrib_loot_item")).isEqualTo(9)
        assertThat(int("SELECT price FROM contrib_vendor_item")).isEqualTo(50)
    }

    @Test
    fun `an older backup with smaller counts does not lower them`() {
        upload(section(opened = 25, held = 9))
        upload(section(opened = 10, held = 4))

        assertThat(int("SELECT opened FROM contrib_loot_source")).isEqualTo(25)
        assertThat(int("SELECT held FROM contrib_loot_item")).isEqualTo(9)
        assertThat(int("SELECT runs FROM contrib_dungeon_run")).isEqualTo(25)
        assertThat(int("SELECT looted FROM contrib_dungeon_npc")).isEqualTo(9)
    }

    @Test
    fun `a failed upload leaves older contributed rows in place`() {
        val complete = upload(section())
        val failed = createImport()
        mvcPut("$imports/$failed/contribution", section(opened = 30)).andExpect(status().isNoContent)

        mvcDelete("$imports/$failed").andExpect(status().isNoContent)

        TABLES.forEach { assertThat(importIds(it)).describedAs(it).containsExactly(complete) }
    }

    @Test
    fun `deleting imports, even the last one, keeps what they contributed and the collector`() {
        val previous = upload(section())
        val newest = upload(section())
        val before = TABLES.associateWith { rows(it) }

        mvcDelete("$imports/$newest").andExpect(status().isNoContent)
        mvcDelete("$imports/$previous").andExpect(status().isNoContent)

        assertThat(TABLES.associateWith { rows(it) }).isEqualTo(before)
        TABLES.forEach { assertThat(importIds(it)).describedAs(it).containsExactly(newest) }
        mvcGet(imports).andExpect(jsonPath("$", hasSize<Any>(0)))
        assertThat(jdbcTemplate.queryForList("SELECT owner_subject FROM addon_collector", String::class.java)).containsExactly(user.subject)
    }

    @Test
    fun `retail and forever rows with colliding ids stay separate`() {
        upload(section(opened = 10))
        upload(section(opened = 3), gameVersion = "forever")

        TABLES.forEach {
            assertThat(int("SELECT COUNT(DISTINCT game_version_id) FROM $it")).describedAs(it).isEqualTo(2)
        }
        assertThat(int("SELECT SUM(opened) FROM contrib_loot_source")).isEqualTo(13)
    }

    @Test
    fun `deleting all personal data keeps every contribution, unlinked from the account, with the same player count`() {
        upload(section())
        upload(section(), gameVersion = "forever", collectorId = "second-collector")
        upload(section(), actor = otherUser, collectorId = "other-collector")
        val before = TABLES.associateWith { rows(it) }

        mvcDelete("/api/profile/addon-data").andExpect(status().isNoContent)

        assertThat(TABLES.associateWith { rows(it) }).isEqualTo(before)
        assertThat(int("SELECT COUNT(DISTINCT owner_subject) FROM addon_collector")).isEqualTo(2)
        assertThat(int("SELECT COUNT(*) FROM addon_import WHERE owner_subject = '${user.subject}'")).isZero()
        val collectors =
            jdbcTemplate.query("SELECT owner_subject, hash FROM addon_collector ORDER BY id") { rs, _ -> rs.getString(1) to rs.getString(2) }
        assertThat(collectors.take(2).map { it.first }.distinct()).singleElement().matches { it!!.startsWith("anonymous:") }
        assertThat(collectors.take(2).map { it.second }).doesNotContain(sha256("collector"), sha256("second-collector"))
        assertThat(collectors[2]).isEqualTo(otherUser.subject to sha256("other-collector"))

        upload(section(opened = 30))

        assertThat(int("SELECT COUNT(*) FROM addon_collector WHERE owner_subject = '${user.subject}'")).isOne()
        mvcGet(imports).andExpect(jsonPath("$", hasSize<Any>(1)))
    }

    @Test
    fun `admin lists and blocks a contributor's account, removing its rows and further contributions`() {
        upload(section())
        upload(section(), gameVersion = "forever", collectorId = "second-collector")
        upload(section(), actor = otherUser, collectorId = "other-collector")
        val collector = jdbcTemplate.queryForObject("SELECT MIN(id) FROM addon_collector", Long::class.java)!!
        val uploading = createImport()
        val others = TABLES.associateWith { rows(it) / 3 }

        mvcGet(contributors).andExpect(status().isForbidden)
        mvcPost("$contributors/$collector/block").andExpect(status().isForbidden)
        mvcGet(contributors, admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$", hasSize<Any>(3)))
            .andExpect(jsonPath("$[2].id").value(collector))
            .andExpect(jsonPath("$[2].hash").value(hasLength(12)))
            .andExpect(jsonPath("$[2].owner").value(user.subject))
            .andExpect(jsonPath("$[2].rows").value(TABLES.sumOf { rows(it) } / 3))
            .andExpect(jsonPath("$[2].lastUpload").exists())
        mvcPost("$contributors/$collector/block", actor = admin).andExpect(status().isNoContent)
        mvcPost("$contributors/999/block", actor = admin).andExpect(status().isNotFound)

        assertThat(TABLES.associateWith { rows(it) }).isEqualTo(others)
        val blocked =
            jdbcTemplate.queryForList("SELECT owner_subject FROM addon_collector WHERE blocked", String::class.java)
        assertThat(blocked).containsExactly(user.subject, user.subject)
        mvcPut("$imports/$uploading/contribution", section()).andExpect(status().isForbidden)
    }

    @Test
    fun `scans are stored per house and only when recent`() {
        AuctionSearchTestFixtures.seedAuctionData(jdbcTemplate)
        val old = Instant.now().epochSecond - 15 * 24 * 3600
        val future = Instant.now().epochSecond + 2 * 24 * 3600
        val retail =
            listOf(scan(realmId = 200, price = 10), scan(price = 20), scan(realmId = 999), scan(seenAt = old), scan(seenAt = future))
        upload(section(scans = mapOf("rows" to retail)))
        upload(section(scans = mapOf("rows" to retail)), gameVersion = "forever")
        upload(
            section(scans = mapOf("foreverHouse" to "normal-alliance", "rows" to listOf(scan(realmId = 5, price = 30), scan(price = 40)))),
            gameVersion = "forever",
            collectorId = "second-collector",
        )

        val prices =
            jdbcTemplate.query("SELECT house_id, price FROM contrib_auction_price ORDER BY game_version_id, price") { rs, _ ->
                rs.getInt(1) to rs.getInt(2)
            }
        assertThat(prices).containsExactly(1084 to 10, -2 to 20, 2_000_111 to 30, -2_000_111 to 40)
    }

    @Test
    fun `forever scans go to the auction house of each row`() {
        val rows =
            listOf(scan(realmId = 0, price = 10, house = 113), scan(price = 20, house = 113), scan(realmId = 0, price = 30, house = 122))
        upload(section(scans = mapOf("rows" to rows + scan(realmId = 0, price = 40))), gameVersion = "forever")
        upload(
            section(scans = mapOf("foreverHouse" to "normal-alliance", "rows" to rows + scan(realmId = 0, price = 50))),
            gameVersion = "forever",
            collectorId = "second-collector",
        )

        val prices =
            jdbcTemplate.query("SELECT house_id, price FROM contrib_auction_price ORDER BY price, house_id") { rs, _ ->
                rs.getInt(1) to rs.getInt(2)
            }
        assertThat(prices).containsExactly(2_000_113 to 10, 2_000_113 to 10, -2_000_113 to 20, -2_000_113 to 20, 2_000_111 to 50)
    }

    @Test
    fun `sightings more than a day in the future are ignored`() {
        upload(section(vendorSeenAt = Instant.now().epochSecond + 2 * 24 * 3600))

        assertThat(rows("contrib_vendor_item")).isZero()
        assertThat(rows("contrib_trainer")).isOne()
    }

    @Test
    fun `invalid uploads are rejected`() {
        val personalOnly = createImport(contribute = false)
        val noCollector = createImport(collectorId = null)
        val complete = createImport()
        mvcPost("$imports/$complete/complete").andExpect(status().isOk)

        mvcPut("$imports/$personalOnly/contribution", section()).andExpect(status().isBadRequest)
        mvcPut("$imports/$noCollector/contribution", section()).andExpect(status().isBadRequest)
        mvcPut("$imports/$complete/contribution", section()).andExpect(status().isConflict)
        mvcPut("$imports/${createImport()}/contribution", section(), otherUser).andExpect(status().isNotFound)
        TABLES.forEach { assertThat(rows(it)).describedAs(it).isZero() }
    }

    private fun rows(table: String) = int("SELECT COUNT(*) FROM $table")

    private fun sha256(value: String) = jdbcTemplate.queryForObject("SELECT SHA2(?, 256)", String::class.java, value)!!

    private fun int(sql: String) = jdbcTemplate.queryForObject(sql, Int::class.java)!!

    private fun importIds(table: String) =
        jdbcTemplate.queryForList("SELECT DISTINCT import_id FROM $table", Long::class.java)

    private fun createImport(
        gameVersion: String = "retail",
        contribute: Boolean = true,
        collectorId: String? = "collector",
        actor: Actor = user,
    ): Long {
        val upload =
            mapOf(
                "gameVersion" to gameVersion,
                "region" to "eu",
                "addonVersion" to "1.2.0",
                "formats" to mapOf("contribute" to 1),
                "personal" to !contribute,
                "contribute" to contribute,
                "collectorId" to collectorId,
                "characters" to emptyList<Any>(),
            )
        mvcPost(imports, upload, actor).andExpect(status().isCreated)
        return jdbcTemplate.queryForObject("SELECT MAX(id) FROM addon_import", Long::class.java)!!
    }

    private fun upload(
        section: Map<String, Any>,
        gameVersion: String = "retail",
        actor: Actor = user,
        collectorId: String = "collector",
    ): Long {
        val id = createImport(gameVersion, collectorId = collectorId, actor = actor)
        mvcPut("$imports/$id/contribution", section, actor).andExpect(status().isNoContent)
        mvcPost("$imports/$id/complete", actor = actor).andExpect(status().isOk)
        return id
    }

    private fun section(
        opened: Int = 10,
        held: Int = 4,
        vendorSeenAt: Long = 100,
        price: Double = 12.5,
        scans: Map<String, Any> = mapOf("foreverHouse" to "normal-alliance", "rows" to listOf(scan())),
    ): Map<String, Any> {
        val places = listOf(mapOf("mapId" to 2112, "x" to 0.4512, "y" to 0.3001))
        val seen = places + mapOf("mapId" to 2112, "x" to 0.5, "y" to 0.5)
        val sale = mapOf("ts" to 1_700_000_000_000, "itemId" to 100, "kind" to "sell", "quantity" to 1)
        return mapOf(
            "npcs" to listOf(mapOf("npcId" to 7, "name" to "Vendor", "faction" to "neutral", "places" to places, "seenPlaces" to seen)),
            "objects" to listOf(mapOf("objectId" to 7, "name" to "Ore vein", "places" to places)),
            "vendorItems" to
                listOf(mapOf("npcId" to 7, "itemId" to 100, "price" to price, "seenAt" to vendorSeenAt)),
            "trainers" to
                listOf(
                    mapOf("npcId" to 7, "skillLineId" to 164, "service" to "Rank 1", "kind" to "rank", "seenAt" to 100),
                ),
            "recipeItems" to listOf(mapOf("recipeName" to "Copper Bar", "itemId" to 100)),
            "loot" to
                listOf(
                    mapOf(
                        "epoch" to 3,
                        "sourceKind" to "kill",
                        "sourceId" to 7,
                        "opened" to opened,
                        "coin" to 99,
                        "items" to listOf(mapOf("itemId" to 100, "held" to held, "amount" to held * 2)),
                    ),
                ),
            "yields" to
                listOf(
                    mapOf(
                        "epoch" to 3,
                        "key" to "p:7",
                        "casts" to 5,
                        "inputs" to 25,
                        "items" to listOf(mapOf("itemId" to 100, "amount" to 6, "hits" to 4)),
                    ),
                ),
            "epochBuilds" to listOf(mapOf("epoch" to 3, "build" to 71139, "version" to "1.60.1")),
            "dungeons" to listOf(mapOf("epoch" to 3, "instanceId" to 189, "runs" to opened, "npcs" to listOf(mapOf("npcId" to 7, "seen" to 2, "looted" to held)))),
            "instances" to listOf(mapOf("instanceId" to 189, "name" to "Scarlet Monastery")),
            "sales" to listOf(sale, sale),
            "scans" to scans,
            "itemDeposits" to listOf(mapOf("itemId" to 100, "deposit" to 1.5)),
            "recipes" to
                listOf(
                    mapOf(
                        "recipeId" to 7,
                        "name" to "Copper Bar",
                        "learned" to true,
                        "outputItemId" to 100,
                        "reagentSlots" to emptyList<Any>(),
                        "qualityThresholds" to emptyList<Any>(),
                        "qualityOutputItemIds" to emptyList<Any>(),
                        "maxQualityRequiredReagents" to emptyList<Any>(),
                    ),
                ),
        )
    }

    private fun scan(
        realmId: Int? = null,
        price: Int = 500,
        seenAt: Long = Instant.now().epochSecond,
        house: Int? = null,
    ) = mapOf("realmId" to realmId, "foreverAuctionHouseId" to house, "itemId" to 100, "price" to price, "seenAt" to seenAt)
        .filterValues { it != null }
}
