package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.generated.model.DashboardOrder
import org.hamcrest.Matchers.contains
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class DashboardAdminControllerTest : DashboardApiTestBase() {
    @Test
    fun `admin endpoints need the admin authority`() {
        val id = createDefault()
        listOf<(Actor?) -> ResultActions>(
            { mvcGet("/api/admin/dashboards", it) },
            { mvcPost("/api/admin/dashboards", dashboardRequest(), it) },
            { mvcPut("/api/admin/dashboards/$id", dashboardRequest(), it) },
            { mvcDelete("/api/admin/dashboards/$id", it) },
            { mvcPut("/api/admin/dashboards/order", DashboardOrder(listOf(id)), it) },
        ).forEach { call ->
            call(null).andExpect(status().isUnauthorized)
            call(user).andExpect(status().isForbidden)
            call(otherUser).andExpect(status().isForbidden)
        }
        mvcGet("/api/admin/dashboards", admin).andExpect(jsonPath("$.length()").value(1))
    }

    @Test
    fun `manages, publishes and reorders defaults`() {
        val draft = createDefault(dashboardRequest("Draft").copy(isHidden = true))
        val published = createDefault(publicRequest("Published"))
        create(user, publicRequest("User dashboard"))

        mvcGet("/api/admin/dashboards", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[*].title", contains("Draft", "Published")))
            .andExpect(jsonPath("$[0].kind").value("default"))
            .andExpect(jsonPath("$[0].isHidden").value(false))

        mvcPut("/api/admin/dashboards/$draft", publicRequest("Now published").copy(isHidden = true), admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.isPublic").value(true))
            .andExpect(jsonPath("$.isHidden").value(false))
        mvcPut("/api/admin/dashboards/order", DashboardOrder(listOf(published, draft)), admin).andExpect(status().isNoContent)
        mvcGet("/api/dashboards/defaults", null).andExpect(jsonPath("$[*].title", contains("Published", "Now published")))

        mvcDelete("/api/admin/dashboards/$draft", admin).andExpect(status().isNoContent)
        mvcGet("/api/admin/dashboards", admin).andExpect(jsonPath("$[*].title", contains("Published")))
    }

    @Test
    fun `admin endpoints never touch user dashboards`() {
        val mine = create(admin)
        val default = createDefault()

        mvcPut("/api/admin/dashboards/$mine", dashboardRequest("Stolen"), admin).andExpect(status().isNotFound)
        mvcDelete("/api/admin/dashboards/$mine", admin)
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        mvcPut("/api/admin/dashboards/order", DashboardOrder(listOf(default, mine)), admin).andExpect(status().isBadRequest)
        mvcGet("/api/profile/dashboards", admin).andExpect(jsonPath("$[0].title").value("Deals"))
    }

    @Test
    fun `validates defaults and limits them to 50`() {
        mvcPost("/api/admin/dashboards", dashboardRequest().copy(tags = listOf(" ")), admin).andExpect(status().isBadRequest)
        repeat(MAX_DASHBOARDS) { dashboardRepository.insert(DashboardScope.Defaults, dashboardRequest()) }
        mvcPost("/api/admin/dashboards", dashboardRequest(), admin)
            .andExpect(status().isConflict)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
    }
}
