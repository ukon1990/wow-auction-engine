package net.jonasmf.auctionengine.schedules

import io.micrometer.observation.Observation
import io.micrometer.observation.ObservationRegistry
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Starts scheduled work on its lane: [WorkPriority.AUCTION] on [auctionLane], the rest queued by priority on
 * [workLane]. A task asked for while it runs runs once more afterwards, however often it was asked; asking while it is
 * only queued changes nothing.
 */
@Component
class BackgroundWorkLauncher(
    @Qualifier("auctionWorkExecutor") private val auctionLane: Executor,
    @Qualifier("backgroundWorkExecutor") private val workLane: PriorityLane,
    private val observations: ObservationRegistry = ObservationRegistry.NOOP,
) {
    private val log = LoggerFactory.getLogger(BackgroundWorkLauncher::class.java)
    private val activeTasks = ConcurrentHashMap.newKeySet<String>()
    private val finishedTasks = ConcurrentHashMap.newKeySet<String>()
    private val rerunRequested = ConcurrentHashMap.newKeySet<String>()

    /** Tasks running now or finished since the previous call, so a minute of server load can name its jobs. */
    fun drainTaskNames(): Set<String> {
        val names = activeTasks + finishedTasks
        finishedTasks.removeAll(names)
        return names.toSortedSet()
    }

    /** Queues [block] unless it is already queued or running (then false; a running one runs once more afterwards). */
    fun launchSingleFlight(
        running: AtomicBoolean,
        taskName: String,
        priority: WorkPriority,
        block: () -> Unit,
    ): Boolean {
        if (!running.compareAndSet(false, true)) {
            if (taskName !in activeTasks) return false
            rerunRequested.add(taskName)
            // The run may have finished just before the request was recorded; then start it here.
            if (!running.compareAndSet(false, true)) {
                log.info("{} is running; it runs once more afterwards.", taskName)
                return false
            }
            rerunRequested.remove(taskName)
        }
        submit(running, taskName, priority, block)
        return true
    }

    private fun submit(
        running: AtomicBoolean,
        taskName: String,
        priority: WorkPriority,
        block: () -> Unit,
    ) {
        val work =
            Runnable {
                activeTasks.add(taskName)
                try {
                    // A `job` trace root, kept only when the job fails (TraceCapture).
                    Observation.createNotStarted("job", observations).contextualName(taskName).highCardinalityKeyValue("job", taskName).observe(Runnable { block() })
                } catch (error: Exception) {
                    log.error("Background task {} failed.", taskName, error)
                } finally {
                    activeTasks.remove(taskName)
                    finishedTasks.add(taskName)
                    // A rerun queues behind waiting maintenance, so stats that keep coming due cannot starve it.
                    val rerun = if (priority == WorkPriority.AUCTION) priority else WorkPriority.MAINTENANCE
                    if (rerunRequested.remove(taskName)) submit(running, taskName, rerun, block) else running.set(false)
                }
            }
        try {
            if (priority == WorkPriority.AUCTION) auctionLane.execute(work) else workLane.execute(priority, work)
        } catch (rejected: RejectedExecutionException) {
            running.set(false)
            log.warn("Background task {} was not queued: {}", taskName, rejected.message)
        }
    }
}
