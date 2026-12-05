package net.jonasmf.auctionengine.health

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.LocalDateTime

/** Calls of the status window per region and area; failures are server errors, timeouts and rate limits. */
data class BlizzardCallWindow(
    val region: String,
    val area: String,
    val ok: Int,
    val failures: Int,
    val clientErrors: Int,
)

@Repository
class BlizzardApiStatusRepository(
    private val jdbc: JdbcClient,
) {
    /** Adds to the minute's row, so several backend instances can write the same minute. */
    fun add(
        key: BlizzardCallKey,
        counts: BlizzardCallCounts,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO blizzard_api_status_minute (minute, region, area, ok, client_errors, server_errors, rate_limited, max_ms)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE ok = ok + VALUES(ok), client_errors = client_errors + VALUES(client_errors),
                    server_errors = server_errors + VALUES(server_errors), rate_limited = rate_limited + VALUES(rate_limited),
                    max_ms = GREATEST(max_ms, VALUES(max_ms))
                """.trimIndent(),
            ).params(key.minute, key.region, key.area, counts.ok, counts.clientErrors, counts.serverErrors, counts.rateLimited, counts.maxMs)
            .update()
    }

    fun windows(since: LocalDateTime): List<BlizzardCallWindow> =
        jdbc
            .sql(
                """
                SELECT region, area, SUM(ok) AS ok, SUM(server_errors + rate_limited) AS failures, SUM(client_errors) AS client_errors
                FROM blizzard_api_status_minute WHERE minute >= ? GROUP BY region, area
                """.trimIndent(),
            ).param(since)
            .query { rs, _ -> BlizzardCallWindow(rs.getString("region"), rs.getString("area"), rs.getInt("ok"), rs.getInt("failures"), rs.getInt("client_errors")) }
            .list()

    /** The last minute with a successful call per region and area. */
    fun lastSuccess(since: LocalDateTime): Map<Pair<String, String>, LocalDateTime> =
        jdbc
            .sql("SELECT region, area, MAX(minute) AS last_ok FROM blizzard_api_status_minute WHERE minute >= ? AND ok > 0 GROUP BY region, area")
            .param(since)
            .query { rs, _ -> (rs.getString("region") to rs.getString("area")) to rs.getObject("last_ok", LocalDateTime::class.java) }
            .list()
            .toMap()

    fun deleteBefore(cutoff: LocalDateTime): Int = jdbc.sql("DELETE FROM blizzard_api_status_minute WHERE minute < ?").param(cutoff).update()
}
