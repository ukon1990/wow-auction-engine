package net.jonasmf.auctionengine.admin.monitoring

import net.jonasmf.auctionengine.generated.model.AdminPerformanceQuery
import net.jonasmf.auctionengine.generated.model.AdminPerformanceSlowQuery
import net.ttddyy.dsproxy.ExecutionInfo
import net.ttddyy.dsproxy.QueryInfo
import net.ttddyy.dsproxy.listener.QueryExecutionListener
import org.springframework.stereotype.Component
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import org.springframework.web.servlet.HandlerMapping
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.LongAdder

const val BACKGROUND_ROUTE = "background"
private const val MAX_FINGERPRINT_LENGTH = 1_000

// Bulk statements run to megabytes; masking only their head keeps the work per statement small.
private const val MAX_SCANNED_SQL_LENGTH = 20_000
private const val NANOS_PER_MICRO = 1_000L
private const val MICROS_PER_MILLI = 1_000L
private const val MICROS_PER_MILLI_DOUBLE = 1_000.0
private const val P95 = 0.95
private val whitespace = Regex("\\s+")
// Possessive, so long scripts (Flyway migrations) cannot overflow the stack by backtracking.
private val stringLiteral = Regex("'[^']*+(?:''[^']*+)*+'")

// A number not glued to an identifier (`v2`, `t1.col` keep their digits).
private val numberLiteral = Regex("(?<![\\w$.])-?\\d+(?:\\.\\d+)?(?![\\w.])")
// The list patterns repeat a character class, not a group: Java recurses once per group repetition, so a bulk
// statement with thousands of placeholders or rows would overflow the stack.
private val placeholderList = Regex("\\(\\s*\\?\\s*,[\\s,?]*\\?\\s*\\)")

// Multi-row VALUES: every batch size would otherwise be its own statement.
private val repeatedRows = Regex("\\(\\?(?:, …)?\\)\\s*,[\\s,?()…]*[?…]\\)")

/**
 * Collapses whitespace, masks string and number literals and lists of placeholders, and truncates, so stored SQL
 * never carries user-entered values and statements that differ only in values share one fingerprint.
 */
fun sqlFingerprint(sql: String): String =
    sql
        .take(MAX_SCANNED_SQL_LENGTH)
        .replace(stringLiteral, "?")
        .replace(numberLiteral, "?")
        .replace(whitespace, " ")
        .replace(placeholderList, "(?, …)")
        .replace(repeatedRows, "(?, …), …")
        .trim()
        .take(MAX_FINGERPRINT_LENGTH)

private class QueryAccumulator {
    val latency = LatencyHistogram()
    val totalMicros = LongAdder()
    val maxMicros = AtomicLong()
    val slow = LongAdder()
    val errors = LongAdder()

    @Volatile var lastSeen: Instant = Instant.EPOCH

    @Volatile var lastRoute: String = BACKGROUND_ROUTE
}

/**
 * Times every JDBC statement through datasource-proxy, per fingerprint and per sample interval. Executions at or
 * above `slowQueryMs` are also kept as recent slow queries. Statistics only ever hold masked SQL; the real values are
 * read only for a slow read outside user requests, and kept only in the recent slow query list ([inlineParameters]).
 */
@Component
class QueryMetrics(
    private val config: MonitoringProperties,
) : QueryExecutionListener {
    private val interval = LatencyHistogram()
    private val statements = ConcurrentHashMap<String, QueryAccumulator>()
    private val slow = BoundedRing<AdminPerformanceSlowQuery>(config.recentSlowSize)
    private val started = ThreadLocal<Long>()

    override fun beforeQuery(
        execInfo: ExecutionInfo,
        queryInfoList: List<QueryInfo>,
    ) {
        started.set(System.nanoTime())
    }

    override fun afterQuery(
        execInfo: ExecutionInfo,
        queryInfoList: List<QueryInfo>,
    ) {
        val start = started.get()
        started.remove()
        val (pattern, route) = currentRoute()
        if (queryInfoList.isEmpty() || isMonitoringRoute(pattern)) return
        val micros = start?.let { (System.nanoTime() - it) / NANOS_PER_MICRO } ?: (execInfo.elapsedTime * MICROS_PER_MILLI)
        val first = queryInfoList.first().query
        val sql = if (queryInfoList.size == 1) first else "$first /* +${queryInfoList.size - 1} more */"
        interval.record(micros / MICROS_PER_MILLI)
        val fullSql = {
            queryInfoList
                .singleOrNull()
                ?.takeIf { keepsFullSql(it.query, pattern) }
                ?.let { inlineParameters(it.query, it.parametersList.firstOrNull().orEmpty()) }
        }
        record(sql, micros, route, failed = !execInfo.isSuccess, fullSql = fullSql)
    }

    /**
     * Adds one execution of [sql] taking [micros] to the statistics. [fullSql] is only called for slow executions and
     * gives the statement with its real values, or null when they must not be kept.
     */
    fun record(
        sql: String,
        micros: Long,
        route: String,
        failed: Boolean = false,
        fullSql: () -> String? = { null },
    ) {
        val fingerprint = sqlFingerprint(sql)
        val stat = statements[fingerprint] ?: insert(fingerprint)
        val value = micros.coerceAtLeast(0)
        val durationMs = value / MICROS_PER_MILLI
        stat.latency.record(durationMs)
        stat.totalMicros.add(value)
        if (value > stat.maxMicros.get()) stat.maxMicros.accumulateAndGet(value, ::maxOf)
        if (failed) stat.errors.increment()
        stat.lastSeen = Instant.now()
        stat.lastRoute = route
        if (durationMs >= config.slowQueryMs) {
            stat.slow.increment()
            val at = stat.lastSeen.atOffset(ZoneOffset.UTC)
            slow.add(AdminPerformanceSlowQuery(at, fingerprint, route, durationMs, fullSql()))
        }
    }

    fun intervalSnapshotAndReset(): LatencySnapshot = interval.snapshotAndReset()

    /** Every statement since the last reset, unordered. */
    fun statements(): List<AdminPerformanceQuery> =
        statements.map { (sql, stat) ->
            val latency = stat.latency.snapshot()
            val totalMs = stat.totalMicros.sum() / MICROS_PER_MILLI_DOUBLE
            AdminPerformanceQuery(
                sql = sql,
                count = latency.count,
                p95Ms = latency.percentileMs(P95),
                slowCount = stat.slow.sum(),
                errorCount = stat.errors.sum(),
                totalMs = totalMs,
                averageMs = if (latency.count == 0L) 0.0 else totalMs / latency.count,
                maxMs = stat.maxMicros.get() / MICROS_PER_MILLI_DOUBLE,
                lastSeen = stat.lastSeen.atOffset(ZoneOffset.UTC),
                lastRoute = stat.lastRoute,
            )
        }

    /** Newest first. */
    fun slowQueries(): List<AdminPerformanceSlowQuery> = slow.toList().asReversed()

    fun reset() {
        statements.clear()
        slow.clear()
    }

    private fun insert(fingerprint: String): QueryAccumulator =
        synchronized(statements) {
            statements[fingerprint]?.let { return it }
            if (statements.size >= config.maxQueryFingerprints) {
                statements.entries.minByOrNull { it.value.lastSeen }?.let { statements.remove(it.key) }
            }
            QueryAccumulator().also { statements[fingerprint] = it }
        }

    /** The route pattern, if any, and the label stored with the query. */
    private fun currentRoute(): Pair<String?, String> {
        val request =
            (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request
                ?: return null to BACKGROUND_ROUTE
        val pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE) as? String
        return pattern to "${request.method} ${pattern ?: UNMATCHED_ROUTE}"
    }
}
