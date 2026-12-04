package net.jonasmf.auctionengine.schedules

import java.io.Closeable
import java.util.concurrent.Executor
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Order in which queued background work runs; auction updates have a lane of their own. */
enum class WorkPriority {
    AUCTION,
    STATS,
    MAINTENANCE,
}

/** Runs work after higher [WorkPriority] work that is already waiting. */
fun interface PriorityLane {
    fun execute(
        priority: WorkPriority,
        command: Runnable,
    )
}

/**
 * Runs queued work on a few threads, highest [WorkPriority] first and first in, first out within one. Plain
 * [execute] calls queue as [WorkPriority.MAINTENANCE]. On [close] queued work is dropped (schedules queue it again)
 * and running work gets [awaitSeconds] to finish.
 */
class PriorityWorkExecutor(
    threads: Int,
    threadNamePrefix: String,
    private val awaitSeconds: Long,
) : Executor,
    PriorityLane,
    Closeable {
    private val sequence = AtomicLong()
    private val threadNumber = AtomicInteger()
    private val queue = PriorityBlockingQueue<Runnable>()
    private val pool =
        ThreadPoolExecutor(threads, threads, 0, TimeUnit.MILLISECONDS, queue) { task ->
            Thread(task, threadNamePrefix + threadNumber.incrementAndGet())
        }

    override fun execute(command: Runnable) = execute(WorkPriority.MAINTENANCE, command)

    override fun execute(
        priority: WorkPriority,
        command: Runnable,
    ) = pool.execute(QueuedWork(priority, sequence.getAndIncrement(), command))

    override fun close() {
        queue.clear()
        pool.shutdown()
        pool.awaitTermination(awaitSeconds, TimeUnit.SECONDS)
    }

    private class QueuedWork(
        val priority: WorkPriority,
        val sequence: Long,
        val command: Runnable,
    ) : Runnable by command,
        Comparable<QueuedWork> {
        override fun compareTo(other: QueuedWork) = compareValuesBy(this, other, { it.priority }, { it.sequence })
    }
}
