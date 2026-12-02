package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.generated.model.DashboardDefinition
import net.jonasmf.auctionengine.generated.model.DashboardHidden
import net.jonasmf.auctionengine.generated.model.DashboardRule
import net.jonasmf.auctionengine.generated.model.DashboardRuleGroup
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class DashboardPublicControllerTest : DashboardApiTestBase() {
    @Value("\${wae.dashboards.searches-per-minute}")
    private var searchLimit = 0

    @Test
    fun `defaults list only published ones in admin order for everyone`() {
        val first = createDefault(publicRequest("First"))
        val draft = createDefault(dashboardRequest("Draft"))
        val second = createDefault(publicRequest("Second"))
        mvcPut("/api/admin/dashboards/order", mapOf("ids" to listOf(second, first, draft)), admin).andExpect(status().isNoContent)

        listOf(null, user, otherUser, admin).forEach { actor ->
            mvcGet("/api/dashboards/defaults", actor)
                .andExpect(status().isOk)
                .andExpect(jsonPath("$[*].title", contains("Second", "First")))
        }
    }

    @Test
    fun `get answers own, public and published dashboards and 404 otherwise`() {
        val private = create(user)
        val public = create(user, publicRequest())
        val published = createDefault(publicRequest())
        val draft = createDefault()

        listOf(null, user, otherUser, admin).forEach { actor ->
            mvcGet("/api/dashboards/$public", actor).andExpect(status().isOk).andExpect(jsonPath("$.isPublic").value(true))
            mvcGet("/api/dashboards/$published", actor).andExpect(status().isOk).andExpect(jsonPath("$.kind").value("default"))
            mvcGet("/api/dashboards/$draft", actor).andExpect(status().isNotFound)
            mvcGet("/api/dashboards/$private", actor).andExpect(if (actor == user) status().isOk else status().isNotFound)
        }
        mvcGet("/api/dashboards/999999", user).andExpect(status().isNotFound)
    }

    @Test
    fun `searches public user dashboards and published defaults by query, tag and source`() {
        create(user, publicRequest("Cheap herbs").copy(description = "Below vendor", tags = listOf("Herbs")))
        create(otherUser, publicRequest("Crafts").copy(tags = listOf("gold"), definition = dashboardDefinition().copy(source = DashboardDefinition.Source.CRAFTING)))
        create(user, dashboardRequest("Private herbs"))
        val published = createDefault(publicRequest("Default herbs").copy(tags = listOf("herbs")))
        createDefault(dashboardRequest("Draft herbs"))
        mvcPut("/api/profile/dashboards/defaults/$published/hidden", DashboardHidden(true), user).andExpect(status().isNoContent)

        listOf(null, user, otherUser, admin).forEach { actor ->
            mvcGet("/api/dashboards/public", actor)
                .andExpect(jsonPath("$.items[*].title", contains("Default herbs", "Crafts", "Cheap herbs")))
                .andExpect(jsonPath("$.items[0].kind").value("default"))
                .andExpect(jsonPath("$.items[0].isHidden").value(actor == user))
        }
        mvcGet("/api/dashboards/public?query=HERBS", null).andExpect(jsonPath("$.items[*].title", contains("Default herbs", "Cheap herbs")))
        mvcGet("/api/dashboards/public?query=vendor", null).andExpect(jsonPath("$.items[*].title", contains("Cheap herbs")))
        mvcGet("/api/dashboards/public?tag=herbs", null).andExpect(jsonPath("$.items[*].title", contains("Default herbs", "Cheap herbs")))
        mvcGet("/api/dashboards/public?tag=herb", null).andExpect(jsonPath("$.items.length()").value(0))
        mvcGet("/api/dashboards/public?source=crafting", null).andExpect(jsonPath("$.items[*].title", contains("Crafts")))
        mvcGet("/api/dashboards/public?source=auctions", null).andExpect(status().isBadRequest)
        mvcGet("/api/dashboards/public?page=10001", null).andExpect(status().isBadRequest)
    }

    @Test
    fun `pages public dashboards with copy counts`() {
        val popular = create(otherUser, publicRequest("Popular"))
        repeat(25) { create(user, publicRequest("Dashboard $it")) }
        mvcPost("/api/profile/dashboards/$popular/copy", null, user)
        mvcPost("/api/profile/dashboards/$popular/copy", null, admin)

        mvcGet("/api/dashboards/public", null)
            .andExpect(jsonPath("$.items.length()").value(25))
            .andExpect(jsonPath("$.page.totalItems").value(26))
            .andExpect(jsonPath("$.page.totalPages").value(2))
        mvcGet("/api/dashboards/public?page=1", null)
            .andExpect(jsonPath("$.items[*].title", contains("Popular")))
            .andExpect(jsonPath("$.items[0].copyCount").value(2))
            .andExpect(jsonPath("$.page.page").value(1))
    }

    @Test
    fun `search escapes LIKE wildcards`() {
        listOf("100% gold", "x_y!z", "plain").forEach { create(user, publicRequest(it)) }

        mapOf("%" to "100% gold", "_" to "x_y!z", "!" to "x_y!z").forEach { (query, title) ->
            mvcGet("/api/dashboards/public?query=$query", otherUser).andExpect(jsonPath("$.items[*].title", contains(title)))
        }
    }

    @Test
    fun `parentId is shown only when the viewer can see the parent`() {
        val original = create(otherUser, publicRequest("Original"))
        val copy = idOf(mvcPost("/api/profile/dashboards/$original/copy", null, user))
        mvcPut("/api/profile/dashboards/$copy", publicRequest("Copy"), user)

        mvcGet("/api/dashboards/$copy", null).andExpect(jsonPath("$.parentId").value(original))
        mvcPut("/api/profile/dashboards/$original", dashboardRequest("Original"), otherUser) // made private
        mvcGet("/api/dashboards/$copy", null).andExpect(jsonPath("$.parentId").value(nullValue()))
        mvcGet("/api/dashboards/$copy", user).andExpect(jsonPath("$.parentId").value(nullValue()))
        mvcGet("/api/dashboards/public", otherUser).andExpect(jsonPath("$.items[0].parentId").value(original))
    }

    @Test
    fun `gameVersions are those every field of the definition supports`() {
        val tsm = create(user, publicRequest()) // price < 70 % of tsmMarketValue; unknown columns are ignored
        val plain = create(user, publicRequest().copy(definition = dashboardDefinition(groups = 0)))
        val crafting = create(user, publicRequest().copy(definition = dashboardDefinition(groups = 0).copy(source = DashboardDefinition.Source.CRAFTING)))

        mvcGet("/api/dashboards/$tsm", null).andExpect(jsonPath("$.gameVersions", contains("retail")))
        mvcGet("/api/dashboards/$plain", null).andExpect(jsonPath("$.gameVersions", contains("retail", "forever", "classic")))
        mvcGet("/api/dashboards/$crafting", null).andExpect(jsonPath("$.gameVersions", contains("retail", "forever")))

        val knownRule = DashboardRuleGroup(listOf(dashboardRule("knownRecipe", DashboardRule.Condition.EQ, value = "true")))
        val known = create(user, publicRequest().copy(definition = dashboardDefinition(groups = 0).copy(source = DashboardDefinition.Source.CRAFTING, ruleGroups = listOf(knownRule))))
        mvcGet("/api/dashboards/$known", null).andExpect(jsonPath("$.gameVersions", contains("retail")))
    }

    @Test
    fun `public search answers 429 once the viewer's search budget is spent`() {
        rateLimiter.clock = Clock.fixed(Instant.parse("2026-05-01T12:00:30Z"), ZoneOffset.UTC)

        repeat(searchLimit) { mvcGet("/api/dashboards/public", user).andExpect(status().isOk) }

        mvcGet("/api/dashboards/public", user)
            .andExpect(status().isTooManyRequests)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        mvcGet("/api/dashboards/public", otherUser).andExpect(status().isOk)
    }
}
