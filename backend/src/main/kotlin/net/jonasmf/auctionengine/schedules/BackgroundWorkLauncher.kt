package net.jonasmf.auctionengine.schedules

import io.micrometer.observation.Observation
import io.micrometer.observation.ObservationRegistry
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Starts scheduled work on its lane: [WorkPriority.AUCTION] on [auctionLane], the rest queued by priority on
 * [workLane]. A task asked for while it runs runs once more afterwards, however often it was asked; asking while it is
 * only queued changes nothing. Every run is recorded in `sync_job_run` ([SyncJobRunRepository]).
 */
@Component
class BackgroundWorkLauncher(
    @Qualifier("auctionWorkExecutor") private val auctionLane: Executor,
    @Qualifier("backgroundWorkExecutor") private val workLane: PriorityLane,
    private val observations: ObservationRegistry = ObservationRegistry.NOOP,
    private val runs: SyncJobRunRepository? = null,
    @Value("\${app.scheduling.startup-catch-up:true}") private val startupCatchUp: Boolean = true,
) {
    private val log = LoggerFactory.getLogger(BackgroundWorkLauncher::class.java)
    private val activeTasks = ConcurrentHashMap.newKeySet<String>()
    private val finishedTasks = ConcurrentHashMap.newKeySet<String>()
    private val rerunRequested = ConcurrentHashMap.newKeySet<String>()
    private val knownJobs = ConcurrentHashMap<String, KnownJob>()

    /** Tasks running now or finished since the previous call, so a minute of server load can name its jobs. */
    fun drainTaskNames(): Set<String> {
        val names = activeTasks + finishedTasks
        finishedTasks.removeAll(names)
        return names.toSortedSet()
    }

    /** Sets how many rows the current run changed, stored with its `sync_job_run` row. */
    fun reportChanges(changes: Int) = runChanges.set(changes)

    /** Starts a known job now, whatever its last run (null when this process has no such job). */
    fun runNow(taskName: String): Boolean? =
        knownJobs[taskName]?.let { job ->
            log.info("Admin started {} now.", taskName)
            launchSingleFlight(job.running, taskName, job.priority, block = job.block)
        }

    /**
     * Startup catch-up check for [launchSingleFlight] with `dueAfter`: due only when [taskName] has no successful run
     * within [dueAfter] and no attempt at all within [STARTUP_BACKOFF] (and `app.scheduling.startup-catch-up` is on). A
     * restart does not repeat syncs that just ran, and a job that crashes the server or keeps failing starts at most
     * once per backoff instead of on every restart. Admins can still start it with [runNow].
     */
    private fun isDue(
        taskName: String,
        dueAfter: Duration,
    ): Boolean {
        val last = runCatching { runs?.lastRuns(taskName) }.getOrNull()
        val now = Instant.now()
        val skip =
            when {
                !startupCatchUp -> "startup catch-up is off"
                last?.succeededAt?.isAfter(now.minus(dueAfter)) == true -> "last success ${last.succeededAt}"
                last?.startedAt?.isAfter(now.minus(STARTUP_BACKOFF)) == true -> "last attempt ${last.startedAt} did not succeed; backing off"
                else -> null
            }
        skip?.let { log.info("Skipping startup run of {}: not due ({}).", taskName, it) }
        return skip == null
    }

    /**
     * Queues [block] unless it is already queued or running (then false; a running one runs once more afterwards). With
     * [dueAfter] (startup runs) it is also skipped when not due, see [isDue].
     */
    fun launchSingleFlight(
        running: AtomicBoolean,
        taskName: String,
        priority: WorkPriority,
        dueAfter: Duration? = null,
        block: () -> Unit,
    ): Boolean {
        knownJobs[taskName] = KnownJob(running, priority, block)
        if (dueAfter != null && !isDue(taskName, dueAfter)) return false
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
                val runId = record { runs?.start(taskName) }
                var failure: Exception? = null
                try {
                    // A `job` trace root, kept only when the job fails (TraceCapture).
                    Observation.createNotStarted("job", observations).contextualName(taskName).highCardinalityKeyValue("job", taskName).observe(Runnable { block() })
                } catch (error: Exception) {
                    failure = error
                    log.error("Background task {} failed.", taskName, error)
                } finally {
                    val changes = runChanges.get().also { runChanges.remove() }
                    if (runId != null) record { runs?.finish(runId, failure?.let { it.message ?: it.javaClass.simpleName }, changes) }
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

    /** Recording a run never stops the job. */
    private fun <T> record(write: () -> T?): T? =
        runCatching(write).onFailure { log.warn("Could not record a background job run: {}", it.message) }.getOrNull()

    private class KnownJob(
        val running: AtomicBoolean,
        val priority: WorkPriority,
        val block: () -> Unit,
    )

    private companion object {
        val runChanges = ThreadLocal<Int?>()
        val STARTUP_BACKOFF: Duration = Duration.ofMinutes(15)
    }
}
