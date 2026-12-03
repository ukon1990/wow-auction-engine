package net.jonasmf.auctionengine.analytics

import net.jonasmf.auctionengine.generated.model.AdminPerformanceRoute
import net.jonasmf.auctionengine.generated.model.AdminServerMinute
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.LocalDateTime
import java.time.ZoneOffset

data class ServerMinuteRow(
    val minute: LocalDateTime,
    val samples: Int,
    val cpuAvgPercent: Double?,
    val cpuMaxPercent: Double?,
    val heapUsedMb: Long,
    val heapMaxMb: Long,
    val gcMs: Long,
    val threadsMax: Long,
    val poolActiveMax: Long,
    val poolMax: Long,
    val poolPendingMax: Long,
    val requests: Long,
    val serverErrors: Long,
    val requestP95Ms: Long,
    val queryP95Ms: Long,
    val dbThreadsRunningMax: Long?,
    val dbQpsAvg: Double?,
    val jobs: String?,
)

/** Server timing per route for a bucket, joined with browser round trips by the report. */
data class ServerRouteRow(
    val bucket: LocalDateTime?,
    val method: String?,
    val route: String?,
    val requests: Long,
    val errors: Long,
    val p50Ms: Long,
    val p95Ms: Long,
)

private const val MINUTE_COLUMNS =
    """CAST(minute AS DATETIME), SUM(requests), SUM(server_errors), MAX(request_p95_ms), MAX(cpu_max_percent),
       MAX(heap_used_mb), MAX(heap_max_mb), SUM(gc_ms), MAX(pool_active_max), MAX(pool_max), MAX(pool_pending_max),
       MAX(db_threads_running_max), GROUP_CONCAT(DISTINCT jobs)"""

@Repository
class ServerMetricsRepository(
    private val jdbcTemplate: JdbcTemplate,
    private val jdbcClient: JdbcClient,
) {
    fun upsertMinute(row: ServerMinuteRow) {
        jdbcTemplate.update(
            """
            REPLACE INTO server_metrics_minute (minute, samples, cpu_avg_percent, cpu_max_percent, heap_used_mb,
                heap_max_mb, gc_ms, threads_max, pool_active_max, pool_max, pool_pending_max, requests, server_errors,
                request_p95_ms, query_p95_ms, db_threads_running_max, db_qps_avg, jobs)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            row.minute, row.samples, row.cpuAvgPercent, row.cpuMaxPercent, row.heapUsedMb, row.heapMaxMb, row.gcMs,
            row.threadsMax, row.poolActiveMax, row.poolMax, row.poolPendingMax, row.requests, row.serverErrors,
            row.requestP95Ms, row.queryP95Ms, row.dbThreadsRunningMax, row.dbQpsAvg, row.jobs,
        )
    }

    fun insertRouteHour(
        hour: LocalDateTime,
        routes: List<AdminPerformanceRoute>,
    ) {
        if (routes.isEmpty()) return
        jdbcTemplate.batchUpdate(
            """
            INSERT INTO analytics_route_hourly (hour, method, route, requests, errors, p50_ms, p95_ms, max_ms)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE requests = requests + VALUES(requests), errors = errors + VALUES(errors),
                p50_ms = GREATEST(p50_ms, VALUES(p50_ms)), p95_ms = GREATEST(p95_ms, VALUES(p95_ms)),
                max_ms = GREATEST(max_ms, VALUES(max_ms))
            """.trimIndent(),
            routes.map { arrayOf<Any?>(hour, it.method, it.route.take(255), it.count, it.errorCount, it.p50Ms, it.p95Ms, it.maxMs) },
        )
    }

    /** Server load per [bucket]: sums for counts, the highest minute for everything else. */
    fun load(
        from: LocalDateTime,
        to: LocalDateTime,
        bucket: Bucket,
    ): List<AdminServerMinute> =
        jdbcClient
            .sql(
                MINUTE_COLUMNS.replace("CAST(minute AS DATETIME)", bucket.of("minute")).let { columns ->
                    "SELECT $columns FROM server_metrics_minute WHERE minute >= :from AND minute < :to GROUP BY 1 ORDER BY 1"
                },
            ).param("from", from)
            .param("to", to)
            .query { rs, _ -> rs.toServerMinute() }
            .list()

    fun slowestMinutes(
        from: LocalDateTime,
        to: LocalDateTime,
        limit: Int,
    ): List<AdminServerMinute> =
        jdbcClient
            .sql(
                """
                SELECT $MINUTE_COLUMNS FROM server_metrics_minute
                WHERE minute >= :from AND minute < :to AND requests > 0
                GROUP BY minute ORDER BY MAX(request_p95_ms) DESC LIMIT :limit
                """.trimIndent(),
            ).param("from", from)
            .param("to", to)
            .param("limit", limit)
            .query { rs, _ -> rs.toServerMinute() }
            .list()

    /** Per route (no bucket) or per bucket (no route); p50 is request-weighted, p95 the worst hour. */
    fun routeTimings(
        from: LocalDateTime,
        to: LocalDateTime,
        bucket: Bucket?,
    ): List<ServerRouteRow> {
        val group = if (bucket == null) "NULL, method, route" else "${bucket.of("hour")}, NULL, NULL"
        return jdbcClient
            .sql(
                """
                SELECT $group, SUM(requests), SUM(errors),
                       CAST(SUM(p50_ms * requests) / NULLIF(SUM(requests), 0) AS SIGNED), MAX(p95_ms)
                FROM analytics_route_hourly WHERE hour >= :from AND hour < :to
                GROUP BY 1, 2, 3
                """.trimIndent(),
            ).param("from", from)
            .param("to", to)
            .query { rs, _ ->
                ServerRouteRow(
                    rs.getTimestamp(1)?.toLocalDateTime(),
                    rs.getString(2),
                    rs.getString(3),
                    rs.getLong(4),
                    rs.getLong(5),
                    rs.getLong(6),
                    rs.getLong(7),
                )
            }.list()
    }

    fun deleteBefore(cutoff: LocalDateTime): Int =
        jdbcClient.sql("DELETE FROM server_metrics_minute WHERE minute < :cutoff").param("cutoff", cutoff).update() +
            jdbcClient.sql("DELETE FROM analytics_route_hourly WHERE hour < :cutoff").param("cutoff", cutoff).update()
}

private fun ResultSet.toServerMinute() =
    AdminServerMinute(
        at = getTimestamp(1).toLocalDateTime().atOffset(ZoneOffset.UTC),
        requests = getLong(2),
        serverErrors = getLong(3),
        requestP95Ms = getLong(4),
        cpuMaxPercent = nullableDouble(5) ?: 0.0,
        heapUsedMb = getLong(6),
        heapMaxMb = getLong(7),
        gcMs = getLong(8),
        poolActiveMax = getLong(9),
        poolMax = getLong(10),
        poolPendingMax = getLong(11),
        dbThreadsRunningMax = getLong(12).takeUnless { wasNull() },
        jobs = getString(13)?.split(',')?.map(String::trim)?.distinct()?.joinToString(", ")?.takeIf { it.isNotBlank() },
    )
