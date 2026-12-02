package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.generated.model.DashboardHidden
import net.jonasmf.auctionengine.generated.model.DashboardOrder
import net.jonasmf.auctionengine.generated.model.DashboardRuleGroup
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class DashboardProfileControllerTest : DashboardApiTestBase() {
    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Test
    fun `anonymous callers need to sign in`() {
        listOf(
            mvcGet("/api/profile/dashboards", null),
            mvcPost("/api/profile/dashboards", dashboardRequest(), null),
            mvcPut("/api/profile/dashboards/1", dashboardRequest(), null),
            mvcDelete("/api/profile/dashboards/1", null),
            mvcPut("/api/profile/dashboards/order", DashboardOrder(listOf(1L)), null),
            mvcPost("/api/profile/dashboards/1/copy", null, null),
            mvcPost("/api/profile/dashboards/1/pull-parent", null, null),
            mvcPut("/api/profile/dashboards/defaults/1/hidden", DashboardHidden(true), null),
        ).forEach { it.andExpect(status().isUnauthorized) }
    }

    @Test
    fun `creates, lists in order with hidden ones, updates and deletes own dashboards`() {
        val first = create(user, dashboardRequest("First").copy(tags = listOf(" gold ", "deals")))
        val hidden = create(user, dashboardRequest("Hidden").copy(isHidden = true))
        create(otherUser, dashboardRequest("Not mine"))

        mvcGet("/api/profile/dashboards", user)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[*].title", contains("First", "Hidden")))
            .andExpect(jsonPath("$[0].tags", contains("gold", "deals")))
            .andExpect(jsonPath("$[0].kind").value("user"))
            .andExpect(jsonPath("$[0].ownerSubject").doesNotExist())
            .andExpect(jsonPath("$[1].isHidden").value(true))
            .andExpect(jsonPath("$[1].position").value(1))

        mvcPut("/api/profile/dashboards/$first", publicRequest("Renamed"), user)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.title").value("Renamed"))
            .andExpect(jsonPath("$.isPublic").value(true))
        mvcDelete("/api/profile/dashboards/$hidden", user).andExpect(status().isNoContent)
        mvcGet("/api/profile/dashboards", user).andExpect(jsonPath("$[*].title", contains("Renamed")))
    }

    @Test
    fun `another user's private dashboard answers 404 everywhere`() {
        val private = create(user)
        val other = create(otherUser)

        mvcGet("/api/dashboards/$private", otherUser).andExpect(status().isNotFound)
        mvcGet("/api/dashboards/$private", admin).andExpect(status().isNotFound)
        mvcGet("/api/dashboards/$private", null).andExpect(status().isNotFound)
        mvcGet("/api/dashboards/$private", user).andExpect(status().isOk)
        mvcPut("/api/profile/dashboards/$private", dashboardRequest("Stolen"), otherUser)
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        mvcDelete("/api/profile/dashboards/$private", otherUser).andExpect(status().isNotFound)
        mvcPost("/api/profile/dashboards/$private/copy", null, otherUser).andExpect(status().isNotFound)
        mvcPost("/api/profile/dashboards/$private/pull-parent", null, otherUser).andExpect(status().isNotFound)
        mvcPut("/api/profile/dashboards/order", DashboardOrder(listOf(other, private)), otherUser).andExpect(status().isBadRequest)

        mvcGet("/api/dashboards/$private", user).andExpect(jsonPath("$.title").value("Deals"))
    }

    @Test
    fun `profile endpoints never touch defaults`() {
        val default = createDefault(publicRequest("Default"))

        mvcPut("/api/profile/dashboards/$default", dashboardRequest("Stolen"), admin).andExpect(status().isNotFound)
        mvcDelete("/api/profile/dashboards/$default", user).andExpect(status().isNotFound)
        mvcPost("/api/profile/dashboards/$default/pull-parent", null, user).andExpect(status().isNotFound)
        mvcPut("/api/profile/dashboards/order", DashboardOrder(listOf(default)), user).andExpect(status().isBadRequest)
        mvcGet("/api/admin/dashboards", admin).andExpect(jsonPath("$[0].title").value("Default"))
    }

    @Test
    fun `copies public dashboards and published defaults to the end with their parent`() {
        create(user, dashboardRequest("Mine"))
        val public = create(otherUser, publicRequest("Shared").copy(isHidden = true))
        val published = createDefault(publicRequest("Default"))
        val draft = createDefault(dashboardRequest("Draft"))

        mvcPost("/api/profile/dashboards/$public/copy", null, user)
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.title").value("Shared"))
            .andExpect(jsonPath("$.kind").value("user"))
            .andExpect(jsonPath("$.parentId").value(public))
            .andExpect(jsonPath("$.isPublic").value(false))
            .andExpect(jsonPath("$.isHidden").value(false))
            .andExpect(jsonPath("$.parentChanged").value(false))
        mvcPost("/api/profile/dashboards/$published/copy", null, user).andExpect(status().isCreated)
        mvcPost("/api/profile/dashboards/$draft/copy", null, user).andExpect(status().isNotFound)
        mvcPost("/api/profile/dashboards/999999/copy", null, user)
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))

        mvcGet("/api/profile/dashboards", user)
            .andExpect(jsonPath("$[*].title", contains("Mine", "Shared", "Default")))
            .andExpect(jsonPath("$[2].parentId").value(published))
        mvcGet("/api/dashboards/public", null).andExpect(jsonPath("$.items[0].copyCount").value(1))
    }

    @Test
    fun `pull-parent replaces only the definition and fails cleanly without a visible parent`() {
        val parent = create(otherUser, publicRequest("Original"))
        val copy = idOf(mvcPost("/api/profile/dashboards/$parent/copy", null, user))
        mvcPut("/api/profile/dashboards/$copy", dashboardRequest("My copy"), user).andExpect(status().isOk)

        val changed = dashboardDefinition(columns = 4)
        mvcPut("/api/profile/dashboards/$parent", publicRequest("Original").copy(definition = changed), otherUser)
        mvcGet("/api/profile/dashboards", user).andExpect(jsonPath("$[0].parentChanged").value(true))

        mvcPost("/api/profile/dashboards/$copy/pull-parent", null, user)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.title").value("My copy"))
            .andExpect(jsonPath("$.definition.columns.length()").value(4))
            .andExpect(jsonPath("$.parentChanged").value(false))

        mvcPut("/api/profile/dashboards/$parent", dashboardRequest("Original").copy(definition = dashboardDefinition(columns = 5)), otherUser) // made private
        mvcPost("/api/profile/dashboards/$copy/pull-parent", null, user)
            .andExpect(status().isConflict)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        mvcGet("/api/profile/dashboards", user)
            .andExpect(jsonPath("$[0].parentId").value(nullValue()))
            .andExpect(jsonPath("$[0].parentChanged").value(false))

        mvcDelete("/api/profile/dashboards/$parent", otherUser).andExpect(status().isNoContent)
        mvcGet("/api/profile/dashboards", user).andExpect(jsonPath("$[0].parentId").value(nullValue()))
        mvcPost("/api/profile/dashboards/$copy/pull-parent", null, user).andExpect(status().isConflict)
        mvcPost("/api/profile/dashboards/${create(user)}/pull-parent", null, user).andExpect(status().isConflict)
    }

    @Test
    fun `the 51st dashboard or copy answers 409`() {
        val shared = create(otherUser, publicRequest())
        repeat(MAX_DASHBOARDS) { dashboardRepository.insert(DashboardScope.Owner(user.subject), dashboardRequest()) }

        mvcPost("/api/profile/dashboards", dashboardRequest(), user)
            .andExpect(status().isConflict)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        mvcPost("/api/profile/dashboards/$shared/copy", null, user).andExpect(status().isConflict)
        mvcPost("/api/profile/dashboards", dashboardRequest(), otherUser).andExpect(status().isCreated)
    }

    @Test
    fun `invalid dashboards answer 400 problems`() {
        val id = create(user)

        mvcPost("/api/profile/dashboards", dashboardRequest().copy(tags = listOf("  ")), user)
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.detail", containsString("invalid tag")))
        mvcPut("/api/profile/dashboards/$id", dashboardRequest().copy(tags = listOf("Gold", " gold")), user)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.detail", containsString("duplicate tag")))
        mvcPost("/api/profile/dashboards", dashboardRequest().copy(tags = listOf("x".repeat(33))), user)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.detail", containsString("invalid tag")))
        mvcPost("/api/profile/dashboards", dashboardRequest().copy(title = "   "), user)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.detail", containsString("title")))
        mvcPost("/api/profile/dashboards", dashboardRequest().copy(tags = listOf("  ${"x".repeat(32)}  ")), user)
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.tags[0]").value("x".repeat(32)))
        mvcPost("/api/profile/dashboards", dashboardRequest().copy(title = ""), user)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("title"))
        val default = createDefault()
        listOf(
            dashboardRule(target = null, percent = null),
            dashboardRule(value = "1", target = "vendorSellPrice"),
            dashboardRule(value = "1", percent = 50),
        ).forEach { rule ->
            val invalid = dashboardRequest().copy(definition = dashboardDefinition().copy(ruleGroups = listOf(DashboardRuleGroup(listOf(dashboardRule(), rule)))))
            listOf(
                mvcPost("/api/profile/dashboards", invalid, user),
                mvcPut("/api/profile/dashboards/$id", invalid, user),
                mvcPost("/api/admin/dashboards", invalid, admin),
                mvcPut("/api/admin/dashboards/$default", invalid, admin),
            ).forEach { it.andExpect(status().isBadRequest).andExpect(jsonPath("$.detail", containsString("ruleGroups[0].rules[1].target"))) }
        }
        mvcGet("/api/profile/dashboards", user).andExpect(jsonPath("$[0].definition.ruleGroups[0].rules[0].target.value").doesNotExist())
    }

    @Test
    fun `users hide published defaults for themselves only`() {
        val published = createDefault(publicRequest("Published"))
        val draft = createDefault(dashboardRequest("Draft"))
        val own = create(user)

        listOf(user, admin).forEach { actor ->
            mvcPut("/api/profile/dashboards/defaults/$published/hidden", DashboardHidden(true), actor).andExpect(status().isNoContent)
            mvcPut("/api/profile/dashboards/defaults/$published/hidden", DashboardHidden(true), actor).andExpect(status().isNoContent)
            listOf(draft, own, 999999L).forEach { id ->
                mvcPut("/api/profile/dashboards/defaults/$id/hidden", DashboardHidden(true), actor).andExpect(status().isNotFound)
            }
        }
        mvcGet("/api/dashboards/defaults", user).andExpect(jsonPath("$[0].isHidden").value(true))
        mvcGet("/api/dashboards/$published", user).andExpect(jsonPath("$.isHidden").value(true))
        mvcGet("/api/dashboards/defaults", otherUser).andExpect(jsonPath("$[0].isHidden").value(false))
        mvcGet("/api/dashboards/defaults", null).andExpect(jsonPath("$[0].isHidden").value(false))
        mvcGet("/api/admin/dashboards", admin).andExpect(jsonPath("$[0].isHidden").value(false))

        mvcPut("/api/profile/dashboards/defaults/$published/hidden", DashboardHidden(false), user).andExpect(status().isNoContent)
        mvcGet("/api/dashboards/defaults", user).andExpect(jsonPath("$[0].isHidden").value(false))
        mvcGet("/api/dashboards/defaults", admin).andExpect(jsonPath("$[0].isHidden").value(true))
    }

    @Test
    fun `deleting a published default removes its hidden rows`() {
        val published = createDefault(publicRequest())
        mvcPut("/api/profile/dashboards/defaults/$published/hidden", DashboardHidden(true), user).andExpect(status().isNoContent)

        mvcDelete("/api/admin/dashboards/$published", admin).andExpect(status().isNoContent)

        mvcGet("/api/dashboards/defaults", user).andExpect(jsonPath("$.length()").value(0))
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dashboard_hidden_default", Int::class.java))
    }

    @Test
    fun `an owner's hidden switch on a public dashboard is shown to the owner only`() {
        val public = create(user, publicRequest().copy(isHidden = true))

        mvcGet("/api/dashboards/$public", user).andExpect(jsonPath("$.isHidden").value(true))
        listOf(null, otherUser, admin).forEach { actor ->
            mvcGet("/api/dashboards/$public", actor).andExpect(jsonPath("$.isHidden").value(false))
            mvcGet("/api/dashboards/public", actor).andExpect(jsonPath("$.items[0].isHidden").value(false))
        }
    }

    @Test
    fun `reorders exactly the caller's dashboards`() {
        val first = create(user, dashboardRequest("A"))
        val second = create(user, dashboardRequest("B"))

        mvcPut("/api/profile/dashboards/order", DashboardOrder(listOf(second, first)), user).andExpect(status().isNoContent)
        mvcGet("/api/profile/dashboards", user).andExpect(jsonPath("$[*].title", contains("B", "A")))

        listOf(listOf(first), listOf(first, first), listOf(first, second, second)).forEach { ids ->
            mvcPut("/api/profile/dashboards/order", DashboardOrder(ids), user)
                .andExpect(status().isBadRequest)
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        }
    }
}
