package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.config.MVCIntegrationTest
import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class AddonDataControllerIntegrationTest : MVCIntegrationTest() {
    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    private val path = "/api/profile/addon-imports"

    @Test
    fun `anonymous callers are rejected`() {
        mvcGet(path, actor = null).andExpect(status().isUnauthorized)
        mvcPost(path, upload(), actor = null).andExpect(status().isUnauthorized)
        mvcDelete("$path/1", actor = null).andExpect(status().isUnauthorized)
    }

    @Test
    fun `user creates lists completes and deletes an import`() {
        mvcPost(path, upload())
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.status").value("uploading"))
            .andExpect(jsonPath("$.characterCount").value(1))
            .andExpect(jsonPath("$.counts").isEmpty)
        val id = importIds().single()

        mvcGet(path).andExpect(status().isOk).andExpect(jsonPath("$", hasSize<Any>(1)))
        mvcPost("$path/$id/complete").andExpect(status().isOk).andExpect(jsonPath("$.status").value("complete"))
        mvcPost("$path/$id/complete").andExpect(status().isConflict)
        mvcDelete("$path/$id").andExpect(status().isNoContent)

        assertThat(importIds()).isEmpty()
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM addon_character", Int::class.java)).isZero()
    }

    @Test
    fun `admin uses the endpoints like any user`() {
        mvcPost(path, upload(), admin).andExpect(status().isCreated)
        mvcGet(path, admin).andExpect(jsonPath("$", hasSize<Any>(1)))
        mvcGet(path).andExpect(jsonPath("$", hasSize<Any>(0)))
    }

    @Test
    fun `other users cannot see complete or delete an import`() {
        mvcPost(path, upload()).andExpect(status().isCreated)
        val id = importIds().single()

        mvcGet(path, otherUser).andExpect(jsonPath("$", hasSize<Any>(0)))
        mvcPost("$path/$id/complete", actor = otherUser).andExpect(status().isNotFound)
        mvcDelete("$path/$id", otherUser).andExpect(status().isNotFound)
    }

    @Test
    fun `invalid uploads answer with a problem detail`() {
        val forever = character().minus("foreverRuleset")
        listOf(
            upload(personal = false, contribute = false),
            upload(gameVersion = "forever", characters = listOf(forever)),
            upload(characters = listOf(character() + ("foreverRuleset" to "pvp"))),
        ).forEach {
            mvcPost(path, it)
                .andExpect(status().isBadRequest)
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        }
    }

    @Test
    fun `imports keep the uploading device, browser uploads have none`() {
        mvcPost(path, upload() + mapOf("deviceId" to "desk-01", "deviceName" to "Gaming PC"))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.deviceId").value("desk-01"))
            .andExpect(jsonPath("$.deviceName").value("Gaming PC"))
        mvcPost(path, upload()).andExpect(status().isCreated)

        mvcGet(path)
            .andExpect(jsonPath("$[*].deviceId", containsInAnyOrder("desk-01", null)))
            .andExpect(jsonPath("$[*].deviceName", containsInAnyOrder("Gaming PC", null)))
    }

    @Test
    fun `invalid device fields are rejected`() {
        listOf(mapOf("deviceName" to "x".repeat(65)), mapOf("deviceId" to "x".repeat(65)), mapOf("deviceId" to "my pc")).forEach {
            mvcPost(path, upload() + it)
                .andExpect(status().isBadRequest)
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        }
        assertThat(importIds()).isEmpty()
    }

    @Test
    fun `characters are stored only for personal imports`() {
        mvcPost(path, upload(personal = false, contribute = true)).andExpect(jsonPath("$.characterCount").value(0))
    }

    @Test
    fun `a blocked collector cannot contribute`() {
        mvcPost(path, upload(contribute = true)).andExpect(status().isCreated)
        jdbcTemplate.update("UPDATE addon_collector SET blocked = TRUE")

        mvcPost(path, upload(contribute = true)).andExpect(status().isForbidden)
        mvcPost(path, upload(contribute = true, collectorId = "collector-2")).andExpect(status().isForbidden)
        mvcPost(path, upload(contribute = true, collectorId = null)).andExpect(status().isForbidden)
        mvcPost(path, upload(contribute = false)).andExpect(status().isCreated)
    }

    @Test
    fun `a collector owned by another account is refused`() {
        mvcPost(path, upload(contribute = true), otherUser).andExpect(status().isCreated)

        mvcPost(path, upload(contribute = true))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.detail").value("This addon data is already contributed from another account"))
        assertThat(importIds()).hasSize(1)
    }

    @Test
    fun `completing a personal import replaces the earlier one of the same game version`() {
        mvcPost(path, upload())
        mvcPost(path, upload(gameVersion = "forever", characters = listOf(character() + ("foreverRuleset" to "pvp"))))
        mvcPost(path, upload())
        val (first, forever, second) = importIds()
        listOf(first, forever, second).forEach { mvcPost("$path/$it/complete").andExpect(status().isOk) }

        mvcGet(path)
            .andExpect(jsonPath("$[?(@.id == $first)].status").value("replaced"))
            .andExpect(jsonPath("$[?(@.id == $forever)].status").value("complete"))
            .andExpect(jsonPath("$[?(@.id == $second)].status").value("complete"))
    }

    @Test
    fun `completing an older import after a newer one leaves the newer one complete`() {
        mvcPost(path, upload())
        mvcPost(path, upload())
        val (older, newer) = importIds()
        mvcPost("$path/$newer/complete").andExpect(status().isOk)

        mvcPost("$path/$older/complete").andExpect(status().isOk).andExpect(jsonPath("$.status").value("replaced"))
        mvcGet(path).andExpect(jsonPath("$[?(@.id == $newer)].status").value("complete"))
    }

    @Test
    fun `an import against the newest complete one completes`() {
        mvcPost(path, upload() + ("expectedImportId" to 0)).andExpect(status().isCreated)
        val baseline = importIds().single()
        mvcPost("$path/$baseline/complete").andExpect(status().isOk)
        mvcPost(path, upload() + ("expectedImportId" to baseline))
        val next = importIds().last()

        mvcPost("$path/$next/complete").andExpect(status().isOk).andExpect(jsonPath("$.status").value("complete"))
        mvcGet(path).andExpect(jsonPath("$[?(@.id == $baseline)].status").value("replaced"))
    }

    @Test
    fun `a stale baseline answers a sync conflict and replaces nothing`() {
        mvcPost(path, upload())
        val current = importIds().single()
        mvcPost("$path/$current/complete").andExpect(status().isOk)
        listOf(current + 1000, 0L).forEach { expected ->
            mvcPost(path, upload() + ("expectedImportId" to expected))
            val stale = importIds().last()

            mvcPost("$path/$stale/complete")
                .andExpect(status().isConflict)
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("sync-conflict"))
                .andExpect(jsonPath("$.currentImportId").value(current))
            mvcGet(path)
                .andExpect(jsonPath("$[?(@.id == $current)].status").value("complete"))
                .andExpect(jsonPath("$[?(@.id == $stale)].status").value("uploading"))
        }
    }

    @Test
    fun `of two uploads against the same baseline the second to complete conflicts`() {
        mvcPost(path, upload() + ("expectedImportId" to 0))
        mvcPost(path, upload() + ("expectedImportId" to 0))
        val (first, second) = importIds()

        mvcPost("$path/$first/complete").andExpect(status().isOk)
        mvcPost("$path/$second/complete").andExpect(status().isConflict).andExpect(jsonPath("$.currentImportId").value(first))
        mvcGet(path).andExpect(jsonPath("$[?(@.id == $first)].status").value("complete"))
    }

    @Test
    fun `anonymous callers cannot complete an import`() {
        mvcPost("$path/1/complete", actor = null).andExpect(status().isUnauthorized)
    }

    @Test
    fun `retail characters match their connected realm and profile character`() {
        jdbcTemplate.update("INSERT INTO region (id, name, type) VALUES (2, 'Europe', 1)")
        jdbcTemplate.update("INSERT INTO connected_realm (id) VALUES (1084)")
        jdbcTemplate.update("INSERT INTO realm (id, name, slug, region_id) VALUES (200, 'Argent Dawn', 'argent-dawn', 2)")
        jdbcTemplate.update("INSERT INTO connected_realm_realms (connected_realm_id, realms_id) VALUES (1084, 200)")
        jdbcTemplate.update("INSERT INTO user_character (owner_subject, region, realm_name, character_name) VALUES ('test-user', 'eu', 'Argent Dawn', 'Crafter')")

        mvcPost(path, upload()).andExpect(status().isCreated)

        val row = jdbcTemplate.queryForMap("SELECT house_id, user_character_id FROM addon_character")
        assertThat(row["house_id"]).isEqualTo(1084)
        assertThat(row["user_character_id"]).isNotNull()
    }

    @Test
    fun `forever characters map to their synthetic auction house`() {
        mvcPost(path, upload(gameVersion = "forever", characters = listOf(character() + ("foreverRuleset" to "pvp"))))

        // EU region row 2, PvP Horde house 113
        assertThat(jdbcTemplate.queryForObject("SELECT house_id FROM addon_character", Int::class.java)).isEqualTo(2_000_113)
    }

    private fun importIds(): List<Long> = jdbcTemplate.query("SELECT id FROM addon_import ORDER BY id") { rs, _ -> rs.getLong("id") }

    private fun character() = mapOf("name" to "Crafter", "realm" to "ArgentDawn", "faction" to "horde")

    private fun upload(
        gameVersion: String = "retail",
        personal: Boolean = true,
        contribute: Boolean = false,
        characters: List<Map<String, String>> = listOf(character()),
        collectorId: String? = "collector-1",
    ) = mapOf(
        "gameVersion" to gameVersion,
        "region" to "eu",
        "addonVersion" to "1.2.0",
        "formats" to mapOf("auctionData" to 1),
        "personal" to personal,
        "contribute" to contribute,
        "collectorId" to collectorId,
        "characters" to characters,
    ).filterValues { it != null }
}
