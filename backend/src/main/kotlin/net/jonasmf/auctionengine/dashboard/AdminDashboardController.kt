package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.generated.api.AdminDashboardApi
import net.jonasmf.auctionengine.generated.model.Dashboard
import net.jonasmf.auctionengine.generated.model.DashboardOrder
import net.jonasmf.auctionengine.generated.model.DashboardRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.RestController

/** Default dashboards; `isPublic` publishes them. */
@RestController
class AdminDashboardController(
    private val service: SavedDashboardService,
) : AdminDashboardApi {
    @PreAuthorize("hasAuthority('admin')")
    override suspend fun listAdminDashboards(): ResponseEntity<List<Dashboard>> = ResponseEntity.ok(service.list(DashboardScope.Defaults))

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun createAdminDashboard(dashboardRequest: DashboardRequest): ResponseEntity<Dashboard> =
        ResponseEntity.status(HttpStatus.CREATED).body(service.create(DashboardScope.Defaults, dashboardRequest))

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun updateAdminDashboard(
        id: Long,
        dashboardRequest: DashboardRequest,
    ): ResponseEntity<Dashboard> = ResponseEntity.ok(service.update(DashboardScope.Defaults, id, dashboardRequest))

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun deleteAdminDashboard(id: Long): ResponseEntity<Unit> {
        service.delete(DashboardScope.Defaults, id)
        return ResponseEntity.noContent().build()
    }

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun orderAdminDashboards(dashboardOrder: DashboardOrder): ResponseEntity<Unit> {
        service.reorder(DashboardScope.Defaults, dashboardOrder.ids)
        return ResponseEntity.noContent().build()
    }
}
