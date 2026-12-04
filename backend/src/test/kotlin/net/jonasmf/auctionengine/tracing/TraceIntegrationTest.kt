package net.jonasmf.auctionengine.tracing

import io.micrometer.observation.Observation
import io.micrometer.observation.ObservationRegistry
import io.micrometer.tracing.Span
import io.micrometer.tracing.Tracer
import net.jonasmf.auctionengine.config.MVCIntegrationTest
import net.jonasmf.auctionengine.interceptor.CORRELATION_ID_MDC_KEY
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.slf4j.MDC
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.LocalDateTime
import java.util.UUID

class TraceIntegrationTest : MVCIntegrationTest() {
    @Autowired private lateinit var tracer: Tracer

    @Autowired private lateinit var observations: ObservationRegistry

    @Autowired private lateinit var capture: TraceCapture

    @Autowired private lateinit var repository: TraceSpanRepository

    @Autowired private lateinit var jdbc: JdbcTemplate

    /** A request root span with [status] and one traced SQL statement in an observed method inside it. */
    private fun request(status: String): String {
        val id = UUID.randomUUID().toString()
        MDC.put(CORRELATION_ID_MDC_KEY, id)
        try {
            val span = tracer.spanBuilder().name("http get /x").kind(Span.Kind.SERVER).start().tag("status", status)
            tracer.withSpan(span).use {
                Observation.createNotStarted("search", observations).observe { jdbc.queryForObject("SELECT 42", Int::class.java) }
            }
            span.end()
        } finally {
            MDC.remove(CORRELATION_ID_MDC_KEY)
        }
        capture.flush()
        return id
    }

    @Test
    fun `admin reads the spans of a failed request with the request as parent of its method and SQL`() {
        val id = request("500")

        mvcGet("/api/admin/analytics/traces/$id", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(3))
            .andExpect(jsonPath("$[0].parentId").doesNotExist())
            .andExpect(jsonPath("$[0].attributes").value("status=500"))
            .andExpect(jsonPath("$[2].name").value("sql"))
            .andExpect(jsonPath("$[2].attributes").value("sql=SELECT ?"))
        val spans = repository.find(id)
        assertThat(spans.map { it.parentId }).containsExactly(null, spans[0].spanId, spans[1].spanId)
    }

    @Test
    fun `drops a quick successful request`() {
        assertThat(repository.find(request("200"))).isEmpty()
    }

    @Test
    fun `minute drilldown lists the traces rooted in that minute`() {
        val at = LocalDateTime.parse("2026-12-04T07:28:15")
        repository.insert(
            listOf(
                TraceSpan("c", "t", "a", null, "http get /x", at, 1_500_000, "status=200"),
                TraceSpan("c", "t", "b", "a", "sql", at.plusSeconds(1), 1_000, "sql=SELECT ?"),
                TraceSpan("d", "u", "a", null, "http get /y", at.plusMinutes(1), 2_000_000, ""),
            ),
        )

        mvcGet("/api/admin/analytics/minutes/2026-12-04T07:28:00Z", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.spans.length()").value(2))
            .andExpect(jsonPath("$.spans[1].parentId").value("a"))
    }

    @Test
    fun `only admins read traces`() {
        val path = "/api/admin/analytics/traces/${UUID.randomUUID()}"
        mvcGet(path, null).andExpect(status().isUnauthorized)
        mvcGet(path, user).andExpect(status().isForbidden)
        mvcGet(path, admin).andExpect(status().isOk).andExpect(jsonPath("$.length()").value(0))
    }

    @Test
    fun `retention removes old spans and trims to the row cap`() {
        val now = LocalDateTime.now()
        repository.insert(
            listOf("old", "one", "two", "three").mapIndexed { index, name ->
                TraceSpan("b", "t", "s$index", null, name, if (index == 0) now.minusDays(10) else now, 1, "")
            },
        )

        assertThat(repository.deleteBefore(now.minusDays(7))).isEqualTo(1)
        assertThat(repository.trimTo(2)).isEqualTo(1)
        assertThat(repository.find("b").map { it.name }).containsExactly("two", "three")
    }
}
