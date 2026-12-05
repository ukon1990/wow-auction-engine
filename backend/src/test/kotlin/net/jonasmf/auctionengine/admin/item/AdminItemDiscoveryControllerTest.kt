package net.jonasmf.auctionengine.admin.item

import net.jonasmf.auctionengine.config.MVCIntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class AdminItemDiscoveryControllerTest : MVCIntegrationTest() {
    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Test
    fun `discovery endpoints reject anonymous callers and callers outside the admin group`() {
        val calls: List<(Actor?) -> ResultActions> =
            listOf(
                { mvcGet("/api/admin/items/discovery?gameVersion=forever", it) },
                { mvcGet("/api/admin/items/discovery/progress", it) },
                { mvcPost("/api/admin/items/discovery/run", actor = it) },
                { mvcPost("/api/admin/items/discovery/retry?gameVersion=forever", emptyMap<String, Any>(), it) },
            )

        calls.forEach { call ->
            call(null).andExpect(status().isUnauthorized)
            call(user).andExpect(status().isForbidden)
        }
    }

    @Test
    fun `lists fetch failures of the game version and retries the given-up ones`() {
        jdbcTemplate.update(
            """
            INSERT INTO item_fetch_failure (item_id, game_version_id, failure_count, last_error_status, last_failed_at, manual_disabled)
            VALUES (1, 2, 10, '404', NOW(), TRUE), (2, 2, 1, '500', NOW(), FALSE), (3, 1, 10, '404', NOW(), TRUE)
            """.trimIndent(),
        )

        mvcGet("/api/admin/items/discovery?gameVersion=forever", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.gameVersion").value("forever"))
            .andExpect(jsonPath("$.sources.length()").value(4))
            .andExpect(jsonPath("$.pendingFailures").value(1))
            .andExpect(jsonPath("$.disabledFailures").value(1))
            .andExpect(jsonPath("$.failures.length()").value(2))

        mvcPost("/api/admin/items/discovery/retry?gameVersion=forever", emptyMap<String, Any>(), admin)
            .andExpect(status().isNoContent)
        mvcGet("/api/admin/items/discovery?gameVersion=forever", admin)
            .andExpect(jsonPath("$.disabledFailures").value(0))
            .andExpect(jsonPath("$.failures[0].itemId").value(2))
        mvcGet("/api/admin/items/discovery?gameVersion=retail", admin)
            .andExpect(jsonPath("$.disabledFailures").value(1))

        mvcGet("/api/admin/items/discovery/progress", admin).andExpect(status().isOk)
    }
}
