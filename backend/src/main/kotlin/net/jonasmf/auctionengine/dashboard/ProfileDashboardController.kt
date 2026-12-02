package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.config.authenticatedSubject
import net.jonasmf.auctionengine.generated.api.ProfileDashboardApi
import net.jonasmf.auctionengine.generated.model.Dashboard
import net.jonasmf.auctionengine.generated.model.DashboardHidden
import net.jonasmf.auctionengine.generated.model.DashboardOrder
import net.jonasmf.auctionengine.generated.model.DashboardRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

/** The signed-in caller's dashboards; every call is scoped to the JWT subject. */
@RestController
class ProfileDashboardController(
    private val service: SavedDashboardService,
) : ProfileDashboardApi {
    override suspend fun listProfileDashboards(): ResponseEntity<List<Dashboard>> = ResponseEntity.ok(service.list(owner()))

    override suspend fun createProfileDashboard(dashboardRequest: DashboardRequest): ResponseEntity<Dashboard> =
        ResponseEntity.status(HttpStatus.CREATED).body(service.create(owner(), dashboardRequest))

    override suspend fun updateProfileDashboard(
        id: Long,
        dashboardRequest: DashboardRequest,
    ): ResponseEntity<Dashboard> = ResponseEntity.ok(service.update(owner(), id, dashboardRequest))

    override suspend fun deleteProfileDashboard(id: Long): ResponseEntity<Unit> {
        service.delete(owner(), id)
        return ResponseEntity.noContent().build()
    }

    override suspend fun orderProfileDashboards(dashboardOrder: DashboardOrder): ResponseEntity<Unit> {
        service.reorder(owner(), dashboardOrder.ids)
        return ResponseEntity.noContent().build()
    }

    override suspend fun copyDashboard(id: Long): ResponseEntity<Dashboard> = ResponseEntity.status(HttpStatus.CREATED).body(service.copy(owner(), id))

    override suspend fun setDefaultDashboardHidden(
        id: Long,
        dashboardHidden: DashboardHidden,
    ): ResponseEntity<Unit> {
        service.setDefaultHidden(owner(), id, dashboardHidden.hidden)
        return ResponseEntity.noContent().build()
    }

    override suspend fun pullDashboardParent(id: Long): ResponseEntity<Dashboard> = ResponseEntity.ok(service.pullParent(owner(), id))
}

private fun owner() = DashboardScope.Owner(authenticatedSubject() ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED))
