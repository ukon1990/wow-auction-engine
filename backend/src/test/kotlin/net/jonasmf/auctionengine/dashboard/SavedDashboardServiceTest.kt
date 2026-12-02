package net.jonasmf.auctionengine.dashboard

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.jonasmf.auctionengine.generated.model.Dashboard
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.dao.PessimisticLockingFailureException
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException

class SavedDashboardServiceTest {
    private val repository = mockk<DashboardRepository>()
    private val service = SavedDashboardService(repository)
    private val dashboard = mockk<Dashboard>()
    private val deadlock = PessimisticLockingFailureException("Deadlock found")

    @Test
    fun `an insert that hits a lock conflict once is retried`() {
        every { repository.insert(DashboardScope.Defaults, any()) } throws deadlock andThen 1L
        every { repository.find(DashboardScope.Defaults, 1L) } returns dashboard

        assertThat(service.create(DashboardScope.Defaults, dashboardRequest())).isSameAs(dashboard)
        verify(exactly = 2) { repository.insert(DashboardScope.Defaults, any()) }
    }

    @Test
    fun `an insert that hits a lock conflict twice answers 409`() {
        every { repository.insert(DashboardScope.Defaults, any()) } throws deadlock

        assertThatThrownBy { service.create(DashboardScope.Defaults, dashboardRequest()) }
            .isInstanceOfSatisfying(ResponseStatusException::class.java) { assertThat(it.statusCode).isEqualTo(HttpStatus.CONFLICT) }
        verify(exactly = 2) { repository.insert(DashboardScope.Defaults, any()) }
    }
}
