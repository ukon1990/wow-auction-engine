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
import net.jonasmf.auctionengine.media.BlizzardMediaBackfillSchedule
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

@RestController
class AdminBackgroundController(
    private val maps: MapPictureService,
    private val mediaFailures: AdminMediaFailureRepository,
    private val mediaBackfill: BlizzardMediaBackfillSchedule,
    private val storage: StorageScanService,
) : AdminBackgroundApi {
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
