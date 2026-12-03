package net.jonasmf.auctionengine.admin.monitoring

import org.springframework.boot.context.properties.ConfigurationProperties

/** In-memory performance monitoring for the admin status page; 17 280 samples every 5 s keep 24 hours (about 8 MB). */
@ConfigurationProperties(prefix = "app.monitoring")
data class MonitoringProperties(
    val enabled: Boolean = true,
    val sampleIntervalMs: Long = 5_000,
    val historySize: Int = 17_280,
    val slowRequestMs: Long = 1_000,
    val slowQueryMs: Long = 250,
    val maxRoutes: Int = 200,
    val maxQueryFingerprints: Int = 500,
    val recentSlowSize: Int = 50,
)

const val UNMATCHED_ROUTE = "unmatched"

/** The monitoring and analytics endpoints poll or beacon themselves; counting them would drown out real traffic. */
private val MONITORING_ROUTE_PREFIXES =
    listOf("/admin/performance", "/admin/status", "/admin/analytics", "/analytics/events", "/health")

fun isMonitoringRoute(routePattern: String?): Boolean =
    routePattern != null && MONITORING_ROUTE_PREFIXES.any(routePattern::startsWith)
