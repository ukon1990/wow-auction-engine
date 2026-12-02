package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.config.authenticatedSubject
import net.jonasmf.auctionengine.generated.api.DashboardApi
import net.jonasmf.auctionengine.generated.model.Dashboard
import net.jonasmf.auctionengine.generated.model.DashboardField
import net.jonasmf.auctionengine.generated.model.DashboardPage
import net.jonasmf.auctionengine.generated.model.DashboardPreviewRequest
import net.jonasmf.auctionengine.generated.model.DashboardRows
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController

@RestController
class DashboardController(
    private val dashboardService: DashboardService,
    private val savedDashboardService: SavedDashboardService,
    private val rateLimiter: DashboardRateLimiter,
) : DashboardApi {
    override suspend fun listDashboardFields(
        source: String,
        gameVersion: String,
        locale: String?,
    ): ResponseEntity<List<DashboardField>> = ResponseEntity.ok(dashboardService.fields(source, gameVersion, locale))

    override suspend fun previewDashboard(dashboardPreviewRequest: DashboardPreviewRequest): ResponseEntity<DashboardRows> {
        val viewer = authenticatedSubject()
        rateLimiter.acquirePreview(viewer)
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
        rateLimiter.acquireRows(viewer)
        return ResponseEntity.ok(dashboardService.savedRows(id, region, realmSlug, locale, page, viewer))
    }

    override suspend fun listDefaultDashboards(): ResponseEntity<List<Dashboard>> = ResponseEntity.ok(savedDashboardService.publishedDefaults(authenticatedSubject()))

    override suspend fun searchPublicDashboards(
        query: String?,
        tag: String?,
        source: String?,
        page: Int,
    ): ResponseEntity<DashboardPage> {
        val viewer = authenticatedSubject()
        rateLimiter.acquireSearch(viewer)
        return ResponseEntity.ok(savedDashboardService.searchPublic(query, tag, source, page, viewer))
    }

    override suspend fun getDashboard(id: Long): ResponseEntity<Dashboard> = ResponseEntity.ok(savedDashboardService.visible(id, authenticatedSubject()))
}
