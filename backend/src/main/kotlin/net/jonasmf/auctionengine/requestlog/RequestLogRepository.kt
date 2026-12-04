package net.jonasmf.auctionengine.requestlog

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.LocalDateTime

@Repository
class RequestLogRepository(
    private val jdbcClient: JdbcClient,
    private val jdbcTemplate: JdbcTemplate,
) {
    fun insert(lines: List<RequestLogLine>) {
        jdbcTemplate.batchUpdate(
            "INSERT INTO request_log (correlation_id, logged_at, level, logger, message) VALUES (?, ?, ?, ?, ?)",
            lines.map { arrayOf(it.correlationId, Timestamp.valueOf(it.loggedAt), it.level, it.logger, it.message) },
        )
    }

    fun find(correlationId: String): List<RequestLogLine> =
        jdbcClient
            .sql(
                "SELECT correlation_id, logged_at, level, logger, message FROM request_log " +
                    "WHERE correlation_id = :id ORDER BY logged_at, id LIMIT 500",
            ).param("id", correlationId)
            .query { rs, _ -> rs.toLine() }
            .list()

    fun findBetween(
        from: LocalDateTime,
        to: LocalDateTime,
    ): List<RequestLogLine> =
        jdbcClient
            .sql(
                "SELECT correlation_id, logged_at, level, logger, message FROM request_log " +
                    "WHERE logged_at >= :from AND logged_at < :to ORDER BY logged_at, id LIMIT 500",
            ).param("from", from)
            .param("to", to)
            .query { rs, _ -> rs.toLine() }
            .list()

    fun deleteBefore(cutoff: LocalDateTime): Int =
        jdbcClient.sql("DELETE FROM request_log WHERE logged_at < :cutoff").param("cutoff", cutoff).update()

    /** Deletes the oldest rows beyond [maxRows], so a burst of failures can never fill the database. */
    fun trimTo(maxRows: Int): Int {
        val cutoffId =
            jdbcClient
                .sql("SELECT id FROM request_log ORDER BY id DESC LIMIT 1 OFFSET :offset")
                .param("offset", maxRows)
                .query(Long::class.java)
                .optional()
                .orElse(null) ?: return 0
        return jdbcClient.sql("DELETE FROM request_log WHERE id <= :id").param("id", cutoffId).update()
    }
}

private fun ResultSet.toLine() =
    RequestLogLine(getString(1), getTimestamp(2).toLocalDateTime(), getString(3), getString(4), getString(5))
