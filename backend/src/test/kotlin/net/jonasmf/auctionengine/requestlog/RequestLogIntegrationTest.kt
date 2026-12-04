package net.jonasmf.auctionengine.requestlog

import net.jonasmf.auctionengine.config.MVCIntegrationTest
import net.jonasmf.auctionengine.interceptor.CORRELATION_ID_MDC_KEY
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.LocalDateTime
import java.util.UUID

class RequestLogIntegrationTest : MVCIntegrationTest() {
    @Autowired private lateinit var capture: RequestLogCapture

    @Autowired private lateinit var repository: RequestLogRepository

    private val log = LoggerFactory.getLogger("test.request")

    // Every Spring context a test run starts resets Logback, which drops the appender of this (cached) context.
    @BeforeEach
    fun attachAppender() = capture.attach()

    private fun request(
        status: Int,
        lines: () -> Unit,
    ): String {
        val id = UUID.randomUUID().toString()
        MDC.put(CORRELATION_ID_MDC_KEY, id)
        try {
            lines()
        } finally {
            MDC.remove(CORRELATION_ID_MDC_KEY)
        }
        capture.finish(id, status)
        capture.flush()
        return id
    }

    @Test
    fun `admin reads every line of a request that logged an error, with its stack trace`() {
        val id =
            request(200) {
                log.info("Loading prices")
                log.error("Price lookup failed", IllegalStateException("boom"))
            }

        mvcGet("/api/admin/analytics/request-logs/$id", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].message").value("Loading prices"))
            .andExpect(jsonPath("$[1].level").value("ERROR"))
            .andExpect(jsonPath("$[1].message").value(org.hamcrest.Matchers.containsString("IllegalStateException: boom")))
    }

    @Test
    fun `keeps a 5xx request and drops a quiet successful one`() {
        val failed = request(503) { log.info("Upstream timed out") }
        val quiet = request(200) { log.info("All good") }

        assertThat(repository.find(failed)).hasSize(1)
        assertThat(repository.find(quiet)).isEmpty()
    }

    @Test
    fun `minute drilldown lists the failed request lines logged in that minute`() {
        repository.insert(
            listOf(
                RequestLogLine("c", LocalDateTime.parse("2026-12-04T07:28:15"), "ERROR", "x", "pool exhausted"),
                RequestLogLine("d", LocalDateTime.parse("2026-12-04T07:29:01"), "WARN", "x", "next minute"),
            ),
        )

        mvcGet("/api/admin/analytics/minutes/2026-12-04T07:28:00Z", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.logs.length()").value(1))
            .andExpect(jsonPath("$.logs[0].correlationId").value("c"))
        mvcGet("/api/admin/analytics/minutes/2026-12-04T07:28:00Z", user).andExpect(status().isForbidden)
    }

    @Test
    fun `only admins read request logs`() {
        val path = "/api/admin/analytics/request-logs/${UUID.randomUUID()}"
        mvcGet(path, null).andExpect(status().isUnauthorized)
        mvcGet(path, user).andExpect(status().isForbidden)
        mvcGet(path, admin).andExpect(status().isOk).andExpect(jsonPath("$.length()").value(0))
    }

    @Test
    fun `retention removes old lines and trims to the row cap`() {
        val now = LocalDateTime.now()
        repository.insert(
            listOf(
                RequestLogLine("a", now.minusDays(10), "WARN", "x", "old"),
                RequestLogLine("b", now, "WARN", "x", "one"),
                RequestLogLine("b", now, "WARN", "x", "two"),
                RequestLogLine("b", now, "WARN", "x", "three"),
            ),
        )

        assertThat(repository.deleteBefore(now.minusDays(7))).isEqualTo(1)
        assertThat(repository.trimTo(2)).isEqualTo(1)
        assertThat(repository.find("b").map { it.message }).containsExactly("two", "three")
    }
}
