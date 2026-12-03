package net.jonasmf.auctionengine.analytics

import net.jonasmf.auctionengine.admin.monitoring.PerformanceSampler
import net.jonasmf.auctionengine.admin.monitoring.RequestMetrics
import net.jonasmf.auctionengine.config.IntegrationTestBase
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant
import java.time.temporal.ChronoUnit

class ServerMetricsRecorderTest : IntegrationTestBase() {
    @Autowired
    private lateinit var recorder: ServerMetricsRecorder

    @Autowired
    private lateinit var sampler: PerformanceSampler

    @Autowired
    private lateinit var requests: RequestMetrics

    @Autowired
    private lateinit var retention: AnalyticsRetentionSchedule

    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Test
    fun `rolls the minute's samples up into one row`() {
        requests.record("GET", "/items/{id}", 200, 40, null)
        sampler.sample()
        requests.record("GET", "/items/{id}", 500, 80, null)
        sampler.sample()

        recorder.recordMinute(Instant.now().truncatedTo(ChronoUnit.MINUTES))

        val row = jdbcTemplate.queryForMap("SELECT samples, requests, server_errors, heap_max_mb FROM server_metrics_minute")
        // Other tests in the same JVM may have sampled earlier in this minute, so these are lower bounds.
        assertThat(row["samples"] as Int).isGreaterThanOrEqualTo(2)
        assertThat(row["requests"] as Long).isGreaterThanOrEqualTo(2L)
        assertThat(row["server_errors"] as Long).isGreaterThanOrEqualTo(1L)
        assertThat(row["heap_max_mb"] as Long).isPositive()
    }

    @Test
    fun `persists per-route timings for the hour and drains them`() {
        requests.record("GET", "/realms", 200, 12, null)

        recorder.recordPreviousHour()
        recorder.recordPreviousHour()

        val realms = "SELECT SUM(requests) FROM analytics_route_hourly WHERE route = '/realms'"
        assertThat(jdbcTemplate.queryForObject(realms, Long::class.java)).isEqualTo(1L)
    }

    @Test
    fun `retention deletes old events and metrics only`() {
        jdbcTemplate.update(
            "INSERT INTO analytics_event (occurred_at, visitor_hash, type, name, role) VALUES " +
                "(UTC_TIMESTAMP() - INTERVAL 400 DAY, x'0102030405060708', 'pageview', '/', 'anonymous'), " +
                "(UTC_TIMESTAMP(), x'0102030405060708', 'pageview', '/', 'anonymous')",
        )
        jdbcTemplate.update(
            "INSERT INTO server_metrics_minute (minute, samples, heap_used_mb, heap_max_mb, gc_ms, threads_max, " +
                "pool_active_max, pool_max, pool_pending_max, requests, server_errors, request_p95_ms, query_p95_ms) " +
                "VALUES (UTC_TIMESTAMP() - INTERVAL 100 DAY, 1, 1, 1, 0, 1, 0, 10, 0, 0, 0, 0, 0)",
        )

        retention.deleteExpired()

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM analytics_event", Long::class.java)).isEqualTo(1)
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM server_metrics_minute", Long::class.java)).isZero()
    }
}
