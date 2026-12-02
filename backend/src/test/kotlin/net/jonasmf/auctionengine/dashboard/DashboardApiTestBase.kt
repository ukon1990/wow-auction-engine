package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.config.MVCIntegrationTest
import net.jonasmf.auctionengine.generated.model.DashboardRequest
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Clock

/** Shared helpers for the dashboard endpoints; rate limits start fresh in every test. */
abstract class DashboardApiTestBase : MVCIntegrationTest() {
    @Autowired
    protected lateinit var dashboardRepository: DashboardRepository

    @Autowired
    protected lateinit var rateLimiter: DashboardRateLimiter

    @BeforeEach
    fun resetRateLimits() {
        rateLimiter.reset()
        rateLimiter.clock = Clock.systemUTC()
    }

    /** Creates a dashboard of [actor] through the API and returns its id. */
    protected fun create(
        actor: Actor,
        request: DashboardRequest = dashboardRequest(),
    ): Long = idOf(mvcPost("/api/profile/dashboards", request, actor).andExpect(status().isCreated))

    protected fun createDefault(request: DashboardRequest = dashboardRequest()): Long =
        idOf(mvcPost("/api/admin/dashboards", request, admin).andExpect(status().isCreated))

    protected fun idOf(result: ResultActions): Long = objectMapper.readTree(result.andReturn().response.contentAsString)["id"].asLong()

    protected fun publicRequest(title: String = "Deals") = dashboardRequest(title).copy(isPublic = true)
}
