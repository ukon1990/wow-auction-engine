package net.jonasmf.auctionengine.admin.monitoring

import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.LongAdder
import kotlin.math.ceil

/** Upper bucket bounds in milliseconds; the last bucket collects everything slower. */
private val BUCKET_UPPER_MS =
    longArrayOf(1, 2, 5, 10, 20, 50, 100, 200, 300, 500, 750, 1_000, 1_500, 2_000, 3_000, 5_000, 10_000, 30_000, 60_000)

/**
 * Lock-free, fixed-size latency histogram. [record] allocates nothing, so it is safe on every request and query.
 * Percentiles report the upper bound of the bucket that holds them, capped by the observed maximum.
 */
class LatencyHistogram {
    private val buckets = Array(BUCKET_UPPER_MS.size + 1) { LongAdder() }
    private val sumMs = LongAdder()
    private val maxMs = AtomicLong()

    fun record(durationMs: Long) {
        val value = durationMs.coerceAtLeast(0)
        buckets[bucketIndex(value)].increment()
        sumMs.add(value)
        if (value > maxMs.get()) maxMs.accumulateAndGet(value, ::maxOf)
    }

    fun snapshot(): LatencySnapshot =
        LatencySnapshot(LongArray(buckets.size) { buckets[it].sum() }, sumMs.sum(), maxMs.get())

    /** Concurrent records during the reset land in either the returned or the next snapshot. */
    fun snapshotAndReset(): LatencySnapshot =
        LatencySnapshot(
            LongArray(buckets.size) { buckets[it].sumThenReset() },
            sumMs.sumThenReset(),
            maxMs.getAndSet(0),
        )

    fun reset() {
        snapshotAndReset()
    }

    private fun bucketIndex(value: Long): Int {
        for (index in BUCKET_UPPER_MS.indices) {
            if (value <= BUCKET_UPPER_MS[index]) return index
        }
        return BUCKET_UPPER_MS.size
    }
}

class LatencySnapshot(
    private val counts: LongArray,
    val sumMs: Long,
    val maxMs: Long,
) {
    val count: Long = counts.sum()

    val averageMs: Long get() = if (count == 0L) 0 else sumMs / count

    fun percentileMs(percentile: Double): Long {
        if (count == 0L) return 0
        val rank = ceil(count * percentile).toLong().coerceAtLeast(1)
        var seen = 0L
        for (index in counts.indices) {
            seen += counts[index]
            if (seen >= rank) return BUCKET_UPPER_MS.getOrElse(index) { maxMs }.coerceAtMost(maxMs)
        }
        return maxMs
    }
}
