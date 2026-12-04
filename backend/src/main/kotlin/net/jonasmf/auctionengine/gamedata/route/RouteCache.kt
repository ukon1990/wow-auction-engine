package net.jonasmf.auctionengine.gamedata.route

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * A small cache that keeps values for [ttl] and at most [maxSize] keys (expired, then oldest go first). Concurrent
 * callers of one key share one computation; a failed one is not kept.
 */
internal class RouteCache<K : Any, V>(
    private val ttl: Duration,
    private val maxSize: Int,
    private val clock: Clock,
) {
    private class Entry<V>(
        val at: Instant,
        val value: Lazy<V>,
    )

    private val entries = ConcurrentHashMap<K, Entry<V>>()

    fun get(
        key: K,
        compute: () -> V,
    ): V {
        val now = clock.instant()
        val entry = entries.compute(key) { _, old -> old?.takeIf { it.at.plus(ttl).isAfter(now) } ?: Entry(now, lazy(compute)) }!!
        if (entries.size > maxSize) trim(now)
        return try {
            entry.value.value
        } catch (e: RuntimeException) {
            entries.remove(key, entry)
            throw e
        }
    }

    private fun trim(now: Instant) {
        entries.entries.removeIf { !it.value.at.plus(ttl).isAfter(now) }
        val excess = entries.size - maxSize
        if (excess > 0) entries.entries.sortedBy { it.value.at }.take(excess).forEach { entries.remove(it.key, it.value) }
    }
}
