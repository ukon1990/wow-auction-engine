package net.jonasmf.auctionengine.admin.monitoring

import com.zaxxer.hikari.HikariDataSource
import net.jonasmf.auctionengine.generated.model.AdminPerformanceSample
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.lang.management.ManagementFactory
import java.time.Instant
import java.time.ZoneOffset
import javax.sql.DataSource

private const val P50 = 0.50
private const val P95 = 0.95
private const val PERCENT = 100.0
private const val MILLIS_PER_SECOND = 1_000.0
private const val BYTES_PER_MB = 1024L * 1024L
private val DB_STATUS =
    listOf("Threads_connected", "Threads_running", "Questions", "Innodb_buffer_pool_read_requests", "Innodb_buffer_pool_reads")

/**
 * Samples JVM, connection pool, interval latency and a few MariaDB counters into a fixed-size ring, so the admin
 * status page has history without any client polling. One cheap `SHOW GLOBAL STATUS` per sample is the only query.
 */
@Component
class PerformanceSampler(
    private val config: MonitoringProperties,
    private val requests: RequestMetrics,
    private val queries: QueryMetrics,
    private val database: DatabaseStatsReader,
    dataSource: DataSource,
) {
    private val history = BoundedRing<AdminPerformanceSample>(config.historySize)
    private val pool: HikariDataSource? = runCatching { dataSource.unwrap(HikariDataSource::class.java) }.getOrNull()
    private val memory = ManagementFactory.getMemoryMXBean()
    private val threads = ManagementFactory.getThreadMXBean()
    private val os = ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean
    private var lastGc = gcTotals()
    private var lastDb: Map<String, Long>? = null
    private var lastSampleAt = Instant.now()

    @Scheduled(
        fixedDelayString = "\${app.monitoring.sample-interval-ms:5000}",
        initialDelayString = "\${app.monitoring.sample-interval-ms:5000}",
    )
    fun scheduledSample() {
        if (config.enabled) sample()
    }

    @Synchronized
    fun sample(): AdminPerformanceSample {
        val now = Instant.now()
        val intervalMs = now.toEpochMilli() - lastSampleAt.toEpochMilli()
        val heap = memory.heapMemoryUsage
        val gc = gcTotals()
        val request = requests.intervalSnapshotAndReset()
        val query = queries.intervalSnapshotAndReset()
        val poolBean = pool?.takeIf { it.isRunning }?.hikariPoolMXBean
        val db = runCatching { database.globalStatus(DB_STATUS) }.getOrNull()
        val delta = { name: String -> lastDb?.get(name)?.let { previous -> db?.get(name)?.minus(previous) } }
        val sample =
            AdminPerformanceSample(
                at = now.atOffset(ZoneOffset.UTC),
                intervalMs = intervalMs,
                heapUsedMb = heap.used / BYTES_PER_MB,
                heapCommittedMb = heap.committed / BYTES_PER_MB,
                heapMaxMb = (heap.max.takeIf { it > 0 } ?: heap.committed) / BYTES_PER_MB,
                nonHeapUsedMb = memory.nonHeapMemoryUsage.used / BYTES_PER_MB,
                processCpuPercent = os?.processCpuLoad.toPercent(),
                systemCpuPercent = os?.cpuLoad.toPercent(),
                threads = threads.threadCount.toLong(),
                gcCount = gc.first - lastGc.first,
                gcTimeMs = gc.second - lastGc.second,
                poolActive = (poolBean?.activeConnections ?: 0).toLong(),
                poolIdle = (poolBean?.idleConnections ?: 0).toLong(),
                poolTotal = (poolBean?.totalConnections ?: 0).toLong(),
                poolPending = (poolBean?.threadsAwaitingConnection ?: 0).toLong(),
                poolMax = (pool?.maximumPoolSize ?: 0).toLong(),
                requestCount = request.latency.count,
                requestServerErrors = request.serverErrors,
                requestP50Ms = request.latency.percentileMs(P50),
                requestP95Ms = request.latency.percentileMs(P95),
                requestMaxMs = request.latency.maxMs,
                queryCount = query.count,
                queryP95Ms = query.percentileMs(P95),
                queryMaxMs = query.maxMs,
                dbThreadsConnected = db?.get("Threads_connected"),
                dbThreadsRunning = db?.get("Threads_running"),
                dbQueriesPerSecond =
                    delta("Questions")?.takeIf { intervalMs > 0 }?.let { it * MILLIS_PER_SECOND / intervalMs },
                dbBufferPoolHitPercent =
                    delta("Innodb_buffer_pool_read_requests")?.let { requests ->
                        bufferPoolHitPercent(requests, delta("Innodb_buffer_pool_reads") ?: 0) ?: PERCENT
                    },
            )
        lastGc = gc
        lastDb = db
        lastSampleAt = now
        history.add(sample)
        return sample
    }

    /** Oldest first; only samples taken at or after [from]. */
    fun samples(from: Instant = Instant.EPOCH): List<AdminPerformanceSample> =
        history.toList().filter { !it.at.toInstant().isBefore(from) }

    fun latest(): AdminPerformanceSample? = history.toList().lastOrNull()

    private fun gcTotals(): Pair<Long, Long> {
        val beans = ManagementFactory.getGarbageCollectorMXBeans()
        return beans.sumOf { it.collectionCount.coerceAtLeast(0) } to beans.sumOf { it.collectionTime.coerceAtLeast(0) }
    }

    private fun Double?.toPercent(): Double? = this?.takeIf { it >= 0 }?.times(PERCENT)
}
