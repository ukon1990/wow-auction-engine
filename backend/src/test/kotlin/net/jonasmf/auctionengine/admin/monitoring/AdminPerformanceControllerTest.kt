package net.jonasmf.auctionengine.admin.monitoring

import net.jonasmf.auctionengine.config.MVCIntegrationTest
import org.hamcrest.Matchers.everyItem
import org.hamcrest.Matchers.hasItem
import org.hamcrest.Matchers.not
import org.hamcrest.Matchers.startsWith
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class AdminPerformanceControllerTest : MVCIntegrationTest() {
    @Autowired
    private lateinit var sampler: PerformanceSampler

    @Autowired
    private lateinit var monitor: PerformanceMonitorService

    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @BeforeEach
    fun resetStatistics() = monitor.reset()

    @Test
    fun `performance endpoints reject anonymous callers and callers outside the admin group`() {
        val calls: List<(Actor?) -> ResultActions> =
            listOf(
                { mvcGet("/api/admin/performance", it) },
                { mvcGet("/api/admin/performance/summary", it) },
                { mvcPost("/api/admin/performance/reset", actor = it) },
                { mvcGet("/api/admin/performance/database", it) },
            )

        calls.forEach { call ->
            call(null).andExpect(status().isUnauthorized)
            call(user).andExpect(status().isForbidden)
        }
    }

    @Test
    fun `reports server-side samples, routes and SQL statements`() {
        mvcGet("/api/realms", null)
        jdbcTemplate.queryForList("SELECT id FROM item WHERE id = 42 AND name_id = 'secret'")
        val sample = sampler.sample()

        mvcGet("/api/admin/performance", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.samples[-1].at").exists())
            .andExpect(jsonPath("$.samples[-1].heapUsedMb").isNumber)
            .andExpect(jsonPath("$.samples[-1].dbThreadsConnected").isNumber)
            .andExpect(jsonPath("$.thresholds.sampleIntervalMs").value(5_000))
            .andExpect(jsonPath("$.routes[*].route").value(hasItem("/realms")))
            .andExpect(jsonPath("$.routes[*].route").value(everyItem(not(startsWith("/admin/performance")))))
            .andExpect(jsonPath("$.queries[*].sql").value(hasItem("SELECT id FROM item WHERE id = ? AND name_id = ?")))

        mvcGet("/api/admin/performance?since=${sample.at}", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.samples.length()").value(1))
            .andExpect(jsonPath("$.bucketMs").value(5_000))
    }

    @Test
    fun `averages longer ranges into at most 720 buckets and rejects unknown ranges`() {
        sampler.sample()

        mvcGet("/api/admin/performance?range=24h", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.bucketMs").value(120_000))
            .andExpect(jsonPath("$.samples.length()").value(org.hamcrest.Matchers.greaterThan(0)))
        mvcGet("/api/admin/performance?range=2d", admin).andExpect(status().isBadRequest)
    }

    @Test
    fun `keeps the real values of slow reads so they can be explained`() {
        jdbcTemplate.queryForList("SELECT SLEEP(0.3) AS pause, ? AS item_id", 4242)

        mvcGet("/api/admin/performance", admin)
            .andExpect(jsonPath("$.recentSlowQueries[0].sql").value("SELECT SLEEP(?) AS pause, ? AS item_id"))
            .andExpect(
                jsonPath("$.recentSlowQueries[0].fullSql").value("SELECT SLEEP(0.3) AS pause, 4242 AS item_id"),
            )
    }

    @Test
    fun `reset clears routes and statements but keeps the samples`() {
        mvcGet("/api/realms", null)
        sampler.sample()

        mvcPost("/api/admin/performance/reset", actor = admin).andExpect(status().isNoContent)

        mvcGet("/api/admin/performance", admin)
            .andExpect(jsonPath("$.routes.length()").value(0))
            .andExpect(jsonPath("$.queries.length()").value(0))
            .andExpect(jsonPath("$.samples.length()").value(org.hamcrest.Matchers.greaterThan(0)))
    }

    @Test
    fun `summary returns the latest sample`() {
        sampler.sample()

        mvcGet("/api/admin/performance/summary", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.latest.threads").isNumber)
            .andExpect(jsonPath("$.warnings").isArray)
    }

    @Test
    fun `returns database storage and server counters`() {
        mvcGet("/api/admin/performance/database", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.version").isString)
            .andExpect(jsonPath("$.maxConnections").isNumber)
            .andExpect(jsonPath("$.tables[*].name").value(hasItem("item")))
            .andExpect(jsonPath("$.tables[?(@.name == 'auction_stats_hourly')].partitions").isNotEmpty)
            .andExpect(jsonPath("$.indexes").isArray)
    }
}
