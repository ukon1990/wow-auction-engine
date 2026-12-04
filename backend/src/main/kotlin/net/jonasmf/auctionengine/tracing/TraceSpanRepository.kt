package net.jonasmf.auctionengine.tracing

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.LocalDateTime

private const val COLUMNS = "correlation_id, trace_id, span_id, parent_id, name, started_at, duration_us, attributes"

@Repository
class TraceSpanRepository(
    private val jdbcClient: JdbcClient,
    private val jdbcTemplate: JdbcTemplate,
) {
    fun insert(spans: List<TraceSpan>) {
        jdbcTemplate.batchUpdate(
            "INSERT INTO request_trace_span ($COLUMNS) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            spans.map {
                arrayOf<Any?>(
                    it.correlationId,
                    it.traceId,
                    it.spanId,
                    it.parentId,
                    it.name,
                    Timestamp.valueOf(it.startedAt),
                    it.durationMicros,
                    it.attributes,
                )
            },
        )
    }

    fun find(correlationId: String): List<TraceSpan> =
        jdbcClient
            .sql("SELECT $COLUMNS FROM request_trace_span WHERE correlation_id = :id ORDER BY started_at, id LIMIT 500")
            .param("id", correlationId)
            .query { rs, _ -> rs.toSpan() }
            .list()

    /** All spans of the traces whose root span started in [from, to). */
    fun findRootedBetween(
        from: LocalDateTime,
        to: LocalDateTime,
    ): List<TraceSpan> =
        jdbcClient
            .sql(
                "SELECT $COLUMNS FROM request_trace_span WHERE correlation_id IN (" +
                    "SELECT correlation_id FROM request_trace_span " +
                    "WHERE started_at >= :from AND started_at < :to AND parent_id IS NULL) " +
                    "ORDER BY correlation_id, started_at, id LIMIT 2000",
            ).param("from", from)
            .param("to", to)
            .query { rs, _ -> rs.toSpan() }
            .list()

    fun deleteBefore(cutoff: LocalDateTime): Int =
        jdbcClient.sql("DELETE FROM request_trace_span WHERE started_at < :cutoff").param("cutoff", cutoff).update()

    /** Deletes the oldest rows beyond [maxRows], so a burst of slow requests can never fill the database. */
    fun trimTo(maxRows: Int): Int {
        val cutoffId =
            jdbcClient
                .sql("SELECT id FROM request_trace_span ORDER BY id DESC LIMIT 1 OFFSET :offset")
                .param("offset", maxRows)
                .query(Long::class.java)
                .optional()
                .orElse(null) ?: return 0
        return jdbcClient.sql("DELETE FROM request_trace_span WHERE id <= :id").param("id", cutoffId).update()
    }
}

private fun ResultSet.toSpan() =
    TraceSpan(
        correlationId = getString(1),
        traceId = getString(2),
        spanId = getString(3),
        parentId = getString(4),
        name = getString(5),
        startedAt = getTimestamp(6).toLocalDateTime(),
        durationMicros = getLong(7),
        attributes = getString(8),
    )
