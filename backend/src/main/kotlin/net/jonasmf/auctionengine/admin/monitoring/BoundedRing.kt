package net.jonasmf.auctionengine.admin.monitoring

/** Pre-allocated ring that keeps the newest [capacity] items and drops the oldest. */
class BoundedRing<T : Any>(
    val capacity: Int,
) {
    private val items = arrayOfNulls<Any>(capacity.coerceAtLeast(1))
    private var next = 0
    private var size = 0

    @Synchronized
    fun add(item: T) {
        items[next] = item
        next = (next + 1) % items.size
        if (size < items.size) size++
    }

    /** Oldest first. */
    @Suppress("UNCHECKED_CAST")
    @Synchronized
    fun toList(): List<T> {
        val start = (next - size + items.size) % items.size
        return List(size) { items[(start + it) % items.size] as T }
    }

    @Synchronized
    fun clear() {
        items.fill(null)
        next = 0
        size = 0
    }
}
