package net.jonasmf.auctionengine.admin.monitoring

import net.jonasmf.auctionengine.generated.model.AdminPerformanceSample
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** A response holds at most this many points, whatever the range. */
const val MAX_POINTS = 720

private val RANGES = mapOf("1h" to Duration.ofHours(1), "6h" to Duration.ofHours(6), "24h" to Duration.ofHours(24))

/** Resolves the `range` query parameter; an unknown value is a 400. */
fun performanceRange(code: String): Duration =
    RANGES[code] ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown range: $code")

/** Bucket length for [range]: the sample interval, or longer so the range fits in [MAX_POINTS] points. */
fun bucketMs(
    range: Duration,
    sampleIntervalMs: Long,
): Long = maxOf(sampleIntervalMs, range.toMillis() / MAX_POINTS)

/**
 * Averages [samples] (oldest first) into buckets of [bucketMs] aligned to the epoch, so the same bucket has the same
 * start on every request and clients can replace the newest, still filling one. Counts and intervals are summed,
 * maxima and p95 values take the highest in the bucket, everything else is averaged.
 */
fun downsample(
    samples: List<AdminPerformanceSample>,
    bucketMs: Long,
): List<AdminPerformanceSample> =
    samples
        .groupBy { it.at.toInstant().toEpochMilli() / bucketMs }
        .map { (bucket, group) -> if (group.size == 1) group.single() else merge(bucket * bucketMs, group) }

private fun merge(
    startMs: Long,
    group: List<AdminPerformanceSample>,
): AdminPerformanceSample {
    fun avg(value: (AdminPerformanceSample) -> Long) = group.sumOf(value) / group.size

    fun avgOrNull(value: (AdminPerformanceSample) -> Number?) =
        group.mapNotNull(value).takeIf { it.isNotEmpty() }?.let { values -> values.sumOf { it.toDouble() } / values.size }

    return AdminPerformanceSample(
        at = Instant.ofEpochMilli(startMs).atOffset(ZoneOffset.UTC),
        intervalMs = group.sumOf { it.intervalMs },
        heapUsedMb = avg { it.heapUsedMb },
        heapCommittedMb = avg { it.heapCommittedMb },
        heapMaxMb = group.maxOf { it.heapMaxMb },
        nonHeapUsedMb = avg { it.nonHeapUsedMb },
        threads = avg { it.threads },
        gcCount = group.sumOf { it.gcCount },
        gcTimeMs = group.sumOf { it.gcTimeMs },
        poolActive = avg { it.poolActive },
        poolIdle = avg { it.poolIdle },
        poolTotal = avg { it.poolTotal },
        poolPending = group.maxOf { it.poolPending },
        poolMax = group.maxOf { it.poolMax },
        requestCount = group.sumOf { it.requestCount },
        requestServerErrors = group.sumOf { it.requestServerErrors },
        requestP50Ms = avg { it.requestP50Ms },
        requestP95Ms = group.maxOf { it.requestP95Ms },
        requestMaxMs = group.maxOf { it.requestMaxMs },
        queryCount = group.sumOf { it.queryCount },
        queryP95Ms = group.maxOf { it.queryP95Ms },
        queryMaxMs = group.maxOf { it.queryMaxMs },
        processCpuPercent = avgOrNull { it.processCpuPercent },
        systemCpuPercent = avgOrNull { it.systemCpuPercent },
        dbQueriesPerSecond = avgOrNull { it.dbQueriesPerSecond },
        dbBufferPoolHitPercent = avgOrNull { it.dbBufferPoolHitPercent },
        dbThreadsConnected = avgOrNull { it.dbThreadsConnected }?.toLong(),
        dbThreadsRunning = avgOrNull { it.dbThreadsRunning }?.toLong(),
    )
}
