package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.config.authenticatedSubject
import net.jonasmf.auctionengine.generated.api.DashboardApi
import net.jonasmf.auctionengine.generated.model.DashboardField
import net.jonasmf.auctionengine.generated.model.DashboardPreviewRequest
import net.jonasmf.auctionengine.generated.model.DashboardRows
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController

@RestController
class DashboardController(
    private val dashboardService: DashboardService,
    private val previewRateLimiter: DashboardPreviewRateLimiter,
) : DashboardApi {
    override suspend fun listDashboardFields(
        source: String,
        gameVersion: String,
        locale: String?,
    ): ResponseEntity<List<DashboardField>> = ResponseEntity.ok(dashboardService.fields(source, gameVersion, locale))

    override suspend fun previewDashboard(dashboardPreviewRequest: DashboardPreviewRequest): ResponseEntity<DashboardRows> {
        val viewer = authenticatedSubject()
        previewRateLimiter.acquire(viewer)
        return with(dashboardPreviewRequest) {
            ResponseEntity.ok(dashboardService.rows(definition, region.value, realmSlug, locale, page ?: 0, viewer))
        }
    }

    override suspend fun getDashboardRows(
        id: Long,
        region: String,
        realmSlug: String,
        locale: String?,
        page: Int,
    ): ResponseEntity<DashboardRows> {
        val viewer = authenticatedSubject()
        previewRateLimiter.acquire(viewer)
        return ResponseEntity.ok(dashboardService.savedRows(id, region, realmSlug, locale, page, viewer))
    }
}
