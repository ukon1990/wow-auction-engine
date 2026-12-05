package net.jonasmf.auctionengine.admin.background

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.gamedata.map.MapPictureService
import net.jonasmf.auctionengine.generated.api.AdminBackgroundApi
import net.jonasmf.auctionengine.generated.model.AdminMapBuildQueued
import net.jonasmf.auctionengine.generated.model.AdminMapBuildRequest
import net.jonasmf.auctionengine.generated.model.AdminMapBuilds
import net.jonasmf.auctionengine.generated.model.AdminMediaFailurePage
import net.jonasmf.auctionengine.generated.model.AdminMediaKind
import net.jonasmf.auctionengine.generated.model.AdminMediaRetryRequest
import net.jonasmf.auctionengine.generated.model.AdminMediaRetryResult
import net.jonasmf.auctionengine.generated.model.AdminStorageReport
import net.jonasmf.auctionengine.generated.model.AdminSyncJobRun
import net.jonasmf.auctionengine.generated.model.AdminSyncJobStarted
import net.jonasmf.auctionengine.schedules.BackgroundWorkLauncher
import net.jonasmf.auctionengine.generated.model.BlizzardRegionStatus
import net.jonasmf.auctionengine.health.BlizzardApiStatusTracker
import net.jonasmf.auctionengine.media.BlizzardMediaBackfillSchedule
import net.jonasmf.auctionengine.schedules.SyncJobRunRepository
import java.time.ZoneOffset
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

private const val SYNC_JOB_HISTORY = 50

@RestController
class AdminBackgroundController(
    private val maps: MapPictureService,
    private val mediaFailures: AdminMediaFailureRepository,
    private val mediaBackfill: BlizzardMediaBackfillSchedule,
    private val storage: StorageScanService,
    private val syncJobRuns: SyncJobRunRepository,
    private val blizzardApiStatus: BlizzardApiStatusTracker,
    private val launcher: BackgroundWorkLauncher,
) : AdminBackgroundApi {
    @PreAuthorize("hasAuthority('admin')")
    override suspend fun runAdminSyncJob(job: String): ResponseEntity<AdminSyncJobStarted> {
        val started = launcher.runNow(job) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown job")
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(AdminSyncJobStarted(started))
    }

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun getAdminBlizzardApiStatus(): ResponseEntity<List<BlizzardRegionStatus>> = ResponseEntity.ok(blizzardApiStatus.statuses())

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun getAdminSyncJobs(job: String?): ResponseEntity<List<AdminSyncJobRun>> =
        ResponseEntity.ok(
            (if (job == null) syncJobRuns.latest() else syncJobRuns.history(job, SYNC_JOB_HISTORY)).map {
                AdminSyncJobRun(
                    jobName = it.jobName,
                    startedAt = it.startedAt.atOffset(ZoneOffset.UTC),
                    status = AdminSyncJobRun.Status.valueOf(it.status),
                    finishedAt = it.finishedAt?.atOffset(ZoneOffset.UTC),
                    changes = it.changes,
                    error = it.error,
                )
            },
        )

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun getAdminMapBuilds(): ResponseEntity<AdminMapBuilds> = ResponseEntity.ok(maps.status())

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun requestAdminMapBuilds(adminMapBuildRequest: AdminMapBuildRequest): ResponseEntity<AdminMapBuildQueued> {
        val version = GameVersion.fromCode(adminMapBuildRequest.gameVersion.value) ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST)
        val queued =
            try {
                maps.requestBuilds(version, adminMapBuildRequest.uiMapIds, adminMapBuildRequest.rebuild)
            } catch (unavailable: IllegalStateException) {
                throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, unavailable.message)
            }
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(queued)
    }

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun getAdminMediaFailures(
        kind: AdminMediaKind?,
        disabledOnly: Boolean,
        page: Int,
        size: Int,
    ): ResponseEntity<AdminMediaFailurePage> =
        ResponseEntity.ok(
            AdminMediaFailurePage(
                counts = mediaFailures.counts(),
                rows = mediaFailures.page(kind, disabledOnly, page, size),
                total = mediaFailures.count(kind, disabledOnly),
                page = page,
                propertySize = size,
            ),
        )

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun retryAdminMediaFailures(adminMediaRetryRequest: AdminMediaRetryRequest): ResponseEntity<AdminMediaRetryResult> {
        val request = adminMediaRetryRequest
        val cleared = mediaFailures.delete(request.kind, request.disabledOnly == true, request.entities)
        return ResponseEntity.ok(AdminMediaRetryResult(cleared, request.runNow && mediaBackfill.backfillMedia()))
    }

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun getAdminStorage(): ResponseEntity<AdminStorageReport> = ResponseEntity.ok(storage.report())

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun scanAdminStorage(): ResponseEntity<AdminStorageReport> = ResponseEntity.status(HttpStatus.ACCEPTED).body(storage.scan())
}
