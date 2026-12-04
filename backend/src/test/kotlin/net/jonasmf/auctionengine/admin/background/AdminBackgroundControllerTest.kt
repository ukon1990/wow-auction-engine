package net.jonasmf.auctionengine.admin.background

import net.jonasmf.auctionengine.config.MVCIntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class AdminBackgroundControllerTest : MVCIntegrationTest() {
    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Test
    fun `background endpoints reject anonymous callers and callers outside the admin group`() {
        val calls: List<(Actor?) -> ResultActions> =
            listOf(
                { mvcGet("/api/admin/background/maps", it) },
                { mvcPost("/api/admin/background/maps/build", mapOf("gameVersion" to "retail", "rebuild" to false), it) },
                { mvcGet("/api/admin/background/media-failures", it) },
                { mvcPost("/api/admin/background/media-failures/retry", mapOf("runNow" to false), it) },
                { mvcGet("/api/admin/background/storage", it) },
                { mvcPost("/api/admin/background/storage/scan", actor = it) },
            )

        calls.forEach { call ->
            call(null).andExpect(status().isUnauthorized)
            call(user).andExpect(status().isForbidden)
        }
    }

    @Test
    fun `lists map builds and storage for admins`() {
        mvcGet("/api/admin/background/maps", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.builds").isArray)
            .andExpect(jsonPath("$.withoutPicture").isNumber)
        mvcGet("/api/admin/background/storage", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.scanning").value(false))
    }

    @Test
    fun `lists failed media fetches and clears the chosen ones so the backfill retries them`() {
        insertFailure("ITEM_APPEARANCE", 1, disabled = true)
        insertFailure("ITEM_APPEARANCE", 2, disabled = false)
        insertFailure("NPC_PORTRAIT", 3, disabled = true)

        mvcGet("/api/admin/background/media-failures?disabledOnly=true", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.counts[?(@.kind == 'ITEM_APPEARANCE')].disabled").value(1))
            .andExpect(jsonPath("$.counts[?(@.kind == 'ITEM_APPEARANCE')].coolingDown").value(1))
        mvcGet("/api/admin/background/media-failures?kind=NPC_PORTRAIT", admin)
            .andExpect(jsonPath("$.rows[0].entityId").value(3))
            .andExpect(jsonPath("$.rows[0].gameVersion").value("retail"))
            .andExpect(jsonPath("$.rows[0].disabled").value(true))

        val one = mapOf("kind" to "NPC_PORTRAIT", "entityId" to 3, "gameVersion" to "retail")
        mvcPost("/api/admin/background/media-failures/retry", mapOf("entities" to listOf(one), "runNow" to false), admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.cleared").value(1))
            .andExpect(jsonPath("$.backfillStarted").value(false))
        mvcPost("/api/admin/background/media-failures/retry", mapOf("kind" to "ITEM_APPEARANCE", "disabledOnly" to true, "runNow" to false), admin)
            .andExpect(jsonPath("$.cleared").value(1))

        mvcGet("/api/admin/background/media-failures", admin)
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.rows[0].entityId").value(2))
    }

    private fun insertFailure(
        kind: String,
        id: Int,
        disabled: Boolean,
    ) {
        jdbcTemplate.update(
            """
            INSERT INTO blizzard_media_fetch_failure
                (entity_kind, entity_id, game_version_id, failure_count, last_failed_at, next_retry_at, manual_disabled)
            VALUES (?, ?, 1, 3, UTC_TIMESTAMP(), UTC_TIMESTAMP() + INTERVAL 1 HOUR, ?)
            """.trimIndent(),
            kind,
            id,
            disabled,
        )
    }
}
