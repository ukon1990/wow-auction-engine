package net.jonasmf.auctionengine.schedules

import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.net.InetAddress
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

private const val ERROR_LENGTH = 1000
private const val STALE_RUN_HOURS = 6

data class JobLastRuns(
    val succeededAt: Instant?,
    val startedAt: Instant?,
)

data class SyncJobRun(
    val jobName: String,
    val startedAt: Instant,
    val finishedAt: Instant?,
    val status: String,
    val changes: Int?,
    val error: String?,
)

/** Runs of background jobs in `sync_job_run`, written by [BackgroundWorkLauncher]. Times are UTC. */
@Repository
class SyncJobRunRepository(
    private val jdbc: JdbcClient,
) {
    private val instance = runCatching { InetAddress.getLocalHost().hostName }.getOrDefault("unknown")

    fun start(jobName: String): Long? =
        jdbc
            .sql("INSERT INTO sync_job_run (job_name, instance, started_at, status) VALUES (?, ?, UTC_TIMESTAMP(3), 'RUNNING') RETURNING id")
            .params(jobName.take(255), instance)
            .query(Long::class.java)
            .optional()
            .orElse(null)

    fun finish(
        id: Long,
        error: String?,
        changes: Int?,
    ) {
        jdbc
            .sql("UPDATE sync_job_run SET finished_at = UTC_TIMESTAMP(3), status = ?, changes = ?, error = ? WHERE id = ?")
            .params(listOf(if (error == null) "SUCCEEDED" else "FAILED", changes, error?.take(ERROR_LENGTH), id))
            .update()
    }

    /** When [jobName] last succeeded and last started (any outcome, any instance). */
    fun lastRuns(jobName: String): JobLastRuns =
        jdbc
            .sql(
                "SELECT MAX(CASE WHEN status = 'SUCCEEDED' THEN finished_at END), MAX(started_at) FROM sync_job_run WHERE job_name = ?",
            ).param(jobName)
            .query { rs, _ -> JobLastRuns(rs.utcInstant(1), rs.utcInstant(2)) }
            .single()

    /**
     * Runs this host left unfinished when it stopped, and runs of any host started over [STALE_RUN_HOURS] hours ago
     * (containers get a new hostname on every restart, so their old rows never match).
     */
    @EventListener(ApplicationReadyEvent::class)
    fun markInterrupted() {
        jdbc
            .sql("UPDATE sync_job_run SET status = 'INTERRUPTED', finished_at = UTC_TIMESTAMP(3) WHERE status = 'RUNNING' AND (instance = ? OR started_at < UTC_TIMESTAMP(3) - INTERVAL ? HOUR)")
            .params(instance, STALE_RUN_HOURS)
            .update()
    }

    /** The latest run of every job. */
    fun latest(): List<SyncJobRun> =
        jdbc
            .sql(
                """
                SELECT r.* FROM sync_job_run r
                JOIN (SELECT MAX(id) AS id FROM sync_job_run GROUP BY job_name) l ON l.id = r.id
                ORDER BY r.job_name
                """.trimIndent(),
            ).query { rs, _ -> rs.toRun() }
            .list()

    fun history(
        jobName: String,
        limit: Int,
    ): List<SyncJobRun> =
        jdbc
            .sql("SELECT * FROM sync_job_run WHERE job_name = ? ORDER BY id DESC LIMIT ?")
            .params(jobName, limit)
            .query { rs, _ -> rs.toRun() }
            .list()

    fun deleteBefore(cutoff: LocalDateTime): Int = jdbc.sql("DELETE FROM sync_job_run WHERE started_at < ?").param(cutoff).update()

    private fun ResultSet.toRun() =
        SyncJobRun(
            jobName = getString("job_name"),
            startedAt = getObject("started_at", LocalDateTime::class.java).toInstant(ZoneOffset.UTC),
            finishedAt = getObject("finished_at", LocalDateTime::class.java)?.toInstant(ZoneOffset.UTC),
            status = getString("status"),
            changes = getObject("changes") as Int?,
            error = getString("error"),
        )

    private fun ResultSet.utcInstant(column: Int) = getObject(column, LocalDateTime::class.java)?.toInstant(ZoneOffset.UTC)
}
