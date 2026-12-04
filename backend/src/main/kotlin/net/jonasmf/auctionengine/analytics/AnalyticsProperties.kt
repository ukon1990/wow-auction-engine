package net.jonasmf.auctionengine.analytics

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/** Cookieless analytics (docs/analytics.md). */
@ConfigurationProperties(prefix = "app.analytics")
data class AnalyticsProperties(
    val enabled: Boolean = true,
    val retention: Duration = Duration.ofDays(395),
    val serverMetricsRetention: Duration = Duration.ofDays(90),
    /** Log lines of failed requests (`request_log`): kept this long and never more than [requestLogMaxRows]. */
    val requestLogRetention: Duration = Duration.ofDays(7),
    val requestLogMaxRows: Int = 200_000,
    /** Trace spans (`request_trace_span`) of failed, slow (over [traceSlowMs]) or sampled requests. */
    val traceRetention: Duration = Duration.ofDays(7),
    val traceMaxRows: Int = 300_000,
    val traceSlowMs: Long = 1_000,
    val traceSampleRate: Double = 0.01,
    val maxEventsPerMinute: Int = 120,
    /** Optional DB-IP / MaxMind country `.mmdb` file; without it the country is not recorded. */
    val geoIpDatabase: String? = null,
) {
    init {
        require(!retention.isNegative && !retention.isZero) { "Analytics retention must be positive" }
        require(!serverMetricsRetention.isNegative && !serverMetricsRetention.isZero) {
            "Server metrics retention must be positive"
        }
        require(requestLogMaxRows > 0) { "requestLogMaxRows must be positive" }
        require(traceMaxRows > 0) { "traceMaxRows must be positive" }
        require(maxEventsPerMinute > 0) { "maxEventsPerMinute must be positive" }
    }
}
