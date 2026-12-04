package net.jonasmf.auctionengine.analytics

import net.jonasmf.auctionengine.config.MVCIntegrationTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

private const val BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36"

class AnalyticsControllerTest : MVCIntegrationTest() {
    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Test
    fun `stores the role from the token and sets no cookie`() {
        listOf(null, user, admin).forEach { actor ->
            send(pageView("/:region/:realm/auctions"), actor)
                .andExpect(status().isNoContent)
                .andExpect(header().doesNotExist("Set-Cookie"))
        }

        assertThat(jdbcTemplate.queryForList("SELECT role FROM analytics_event ORDER BY id", String::class.java))
            .containsExactly("anonymous", "user", "admin")
    }

    @Test
    fun `keeps coarse fields only`() {
        send(
            """
            {"events":[{"type":"pageview","name":"/:region/:realm/item/:itemId","wowRegion":"EU","realm":"silvermoon",
             "gameVersion":"classic","locale":"en","screen":"lg","connection":"4g",
             "referrer":"https://www.reddit.com/r/wow/comments/abc?utm=1","referrerTag":"WowEconomy"}]}
            """.trimIndent(),
        ).andExpect(status().isNoContent)

        val row = jdbcTemplate.queryForMap("SELECT * FROM analytics_event")
        assertThat(row["referrer_host"]).isEqualTo("reddit.com")
        assertThat(row["referrer_path"]).isEqualTo("/r/wow/comments/abc")
        assertThat(row["referrer_tag"]).isEqualTo("woweconomy")
        mvcGet("/api/admin/analytics?range=24h", admin)
            .andExpect(jsonPath("$.breakdowns.referrerTags[0].key").value("reddit.com|woweconomy"))
            .andExpect(jsonPath("$.breakdowns.referrerPaths[0].key").value("reddit.com|/r/wow/comments/abc"))
        assertThat(row["wow_region"]).isEqualTo("eu")
        assertThat(row["game_version"]).isEqualTo("classic")
        assertThat(row["browser"]).isEqualTo("Chrome")
        assertThat(row["os"]).isEqualTo("Windows")
        assertThat(row["device"]).isEqualTo("desktop")
        assertThat(row["visitor_hash"] as ByteArray).hasSize(8)
        assertThat(row.values.map { it.toString() }).noneMatch { it.contains("203.0.113.7") || it.contains("Mozilla") }
    }

    @Test
    fun `keeps only coarse fields and no visitor for browsers that send Global Privacy Control`() {
        send(
            """
            {"limited":true,"events":[{"type":"pageview","name":"/:region/:realm/auctions","wowRegion":"eu",
             "realm":"draenor","gameVersion":"retail","screen":"lg","connection":"4g","referrer":"https://reddit.com/r/wow",
             "referrerTag":"woweconomy"}]}
            """.trimIndent(),
        ).andExpect(status().isNoContent)

        val row = jdbcTemplate.queryForMap("SELECT * FROM analytics_event")
        assertThat(row["name"]).isEqualTo("/:region/:realm/auctions")
        assertThat(row["realm"]).isEqualTo("draenor")
        listOf("visitor_hash", "device", "browser", "os", "screen", "connection", "country", "referrer_host", "referrer_path",
            "referrer_tag")
            .forEach { column -> assertThat(row[column]).describedAs(column).isNull() }
        mvcGet("/api/admin/analytics?range=24h", admin)
            .andExpect(jsonPath("$.kpis.pageViews").value(1))
            .andExpect(jsonPath("$.kpis.visitors").value(0))
    }

    @Test
    fun `keeps the correlation id on error events only and never for Global Privacy Control`() {
        val id = "0f8fad5b-d9cb-469f-a165-70867728950e"
        send(
            """{"events":[{"type":"error","name":"api_502","correlationId":"$id"},""" +
                """{"type":"pageview","name":"/","correlationId":"$id"}]}""",
        )
        send("""{"limited":true,"events":[{"type":"error","name":"api_500","correlationId":"$id"}]}""")

        assertThat(
            jdbcTemplate.queryForList("SELECT CONCAT(name, '=', COALESCE(correlation_id, '-')) FROM analytics_event ORDER BY id", String::class.java),
        ).containsExactly("api_502=$id", "/=-", "api_500=-")
        mvcGet("/api/admin/analytics?range=24h", admin)
            .andExpect(jsonPath("$.errors[?(@.name == 'api_502')].lastCorrelationId").value(id))
    }

    @Test
    fun `strips URLs and query strings from error names and limits each IP`() {
        send("""{"events":[{"type":"error","name":"Error: failed for http://x/api/items?query=flask"}]}""")
        assertThat(jdbcTemplate.queryForObject("SELECT name FROM analytics_event", String::class.java))
            .isEqualTo("Error: failed for …")

        jdbcTemplate.update("DELETE FROM analytics_event")
        send(
            """{"events":[{"type":"error","name":"TypeError: Failed to fetch dynamically imported module: https://tw.example/chunk-AB12.js?v=1"}]}""",
        )
        assertThat(jdbcTemplate.queryForObject("SELECT name FROM analytics_event", String::class.java))
            .isEqualTo("TypeError: Failed to fetch dynamically imported module: chunk-AB12.js")

        val fifty = (1..50).joinToString(",") { """{"type":"pageview","name":"/"}""" }
        repeat(30) { attempt ->
            send("""{"events":[$fifty]}""", userAgent = "$BROWSER v$attempt", ip = "192.0.2.77")
        }
        assertThat(count()).isEqualTo(1L + 1_200)
    }

    @Test
    fun `report names realms and their auction house from the region type`() {
        jdbcTemplate.update("INSERT INTO region (id, name, type) VALUES (2, 'Europe', 1)")
        jdbcTemplate.update(
            "INSERT INTO realm (id, name, slug, region_id, game_version_id) VALUES (1403, 'Draenor', 'draenor', 2, 1)",
        )
        jdbcTemplate.update("INSERT INTO connected_realm (id) VALUES (1403)")
        jdbcTemplate.update("INSERT INTO connected_realm_realms (connected_realm_id, realms_id) VALUES (1403, 1403)")
        send("""{"events":[{"type":"pageview","name":"/:region/:realm/auctions","wowRegion":"eu","realm":"draenor","gameVersion":"retail"}]}""")

        mvcGet("/api/admin/analytics?range=24h", admin)
            .andExpect(jsonPath("$.breakdowns.realms[0].label").value("Draenor"))
            .andExpect(jsonPath("$.breakdowns.realms[0].detail").value("#1403: Draenor"))
    }

    @Test
    fun `drops bots, unknown feature events and invalid routes`() {
        send(pageView("/"), userAgent = "Googlebot/2.1 (+http://www.google.com/bot.html)").andExpect(status().isNoContent)
        send("""{"events":[{"type":"event","name":"made_up"},{"type":"pageview","name":"https://evil.example"}]}""")
            .andExpect(status().isNoContent)

        assertThat(count()).isZero()
    }

    @Test
    fun `rejects oversized batches and caps events per visitor and minute`() {
        val events = (1..51).joinToString(",") { """{"type":"pageview","name":"/"}""" }
        send("""{"events":[$events]}""").andExpect(status().isBadRequest)

        val fifty = (1..50).joinToString(",") { """{"type":"pageview","name":"/"}""" }
        repeat(3) { send("""{"events":[$fifty]}""", ip = "192.0.2.99").andExpect(status().isNoContent) }

        assertThat(count()).isEqualTo(120)
    }

    @Test
    fun `report and summary are for admins only`() {
        listOf("/api/admin/analytics", "/api/admin/analytics/summary").forEach { path ->
            mvcGet(path, null).andExpect(status().isUnauthorized)
            mvcGet(path, user).andExpect(status().isForbidden)
        }
        mvcGet("/api/admin/analytics?range=1y", admin).andExpect(status().isBadRequest)
    }

    @Test
    fun `report leaves out admins' own events when asked`() {
        send(pageView("/:region/:realm/auctions"), user)
        send(pageView("/admin/status"), admin, ip = "198.51.100.9")

        mvcGet("/api/admin/analytics?range=24h&excludeAdmins=true", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.kpis.pageViews").value(1))
            .andExpect(jsonPath("$.breakdowns.pages.length()").value(1))
            .andExpect(jsonPath("$.breakdowns.roles[0].key").value("user"))
        mvcGet("/api/admin/analytics?range=24h", admin).andExpect(jsonPath("$.kpis.pageViews").value(2))
    }

    @Test
    fun `report aggregates visitors, pages, vitals, round trips and server load`() {
        send(pageView("/:region/:realm/auctions"), user)
        send(pageView("/:region/:realm/auctions"), ip = "198.51.100.9")
        send(
            """
            {"events":[{"type":"pageview","name":"/:region/:realm/auctions","wowRegion":"eu","realm":"draenor","gameVersion":"retail"},
             {"type":"vital","name":"LCP","route":"/","value":1800},
             {"type":"api","name":"/auction-houses/{id}/items","value":420},
             {"type":"event","name":"item_opened","entityId":19019},
             {"type":"error","name":"TypeError: x is undefined","route":"/"}]}
            """.trimIndent(),
        )
        jdbcTemplate.update(
            "INSERT INTO analytics_route_hourly VALUES (UTC_TIMESTAMP() - INTERVAL 1 HOUR, 'GET', " +
                "'/auction-houses/{auctionHouseId}/items', 10, 1, 100, 300, 900)",
        )

        mvcGet("/api/admin/analytics?range=24h", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.bucket").value("hour"))
            .andExpect(jsonPath("$.kpis.visitors").value(2))
            .andExpect(jsonPath("$.kpis.pageViews").value(3))
            .andExpect(jsonPath("$.kpis.signedInVisitors").value(1))
            .andExpect(jsonPath("$.liveVisitors").value(2))
            .andExpect(jsonPath("$.breakdowns.pages[0].key").value("/:region/:realm/auctions"))
            .andExpect(jsonPath("$.breakdowns.roles.length()").value(2))
            .andExpect(jsonPath("$.breakdowns.features[0].key").value("item_opened"))
            .andExpect(jsonPath("$.breakdowns.items[0].key").value("19019|"))
            .andExpect(jsonPath("$.breakdowns.items[0].lastSeen").exists())
            .andExpect(jsonPath("$.breakdowns.features[0].lastSeen").exists())
            .andExpect(jsonPath("$.breakdowns.realms[0].key").value("eu|retail|draenor"))
            .andExpect(jsonPath("$.vitals[0].name").value("LCP"))
            .andExpect(jsonPath("$.vitals[0].good").value(1))
            .andExpect(jsonPath("$.apiRoutes[0].route").value("/auction-houses/{id}/items"))
            .andExpect(jsonPath("$.apiRoutes[0].serverP95Ms").value(300))
            .andExpect(jsonPath("$.apiRoutes[0].roundTripP75Ms").value(420))
            .andExpect(jsonPath("$.errors[0].name").value("TypeError: x is undefined"))
    }

    @Test
    fun `report names items with their icon, from another game version when the event's has none`() {
        jdbcTemplate.update(
            "INSERT INTO locale (id, en_gb, en_us, source_type, source_key, source_field) " +
                "VALUES (1, 'Thunderfury', 'Thunderfury', 'ITEM', '19019', 'name')",
        )
        jdbcTemplate.update(
            "INSERT INTO item (id, game_version_id, name_id, media_url, is_equippable, is_stackable, level, max_count, " +
                "purchase_price, purchase_quantity, required_level, sell_price) " +
                "VALUES (19019, 2, 1, 'https://icons/thunderfury.jpg', 1, 0, 80, 1, 0, 1, 60, 0)",
        )
        send("""{"events":[{"type":"event","name":"item_opened","entityId":19019,"gameVersion":"retail"}]}""")

        mvcGet("/api/admin/analytics?range=24h", admin)
            .andExpect(jsonPath("$.breakdowns.items[0].label").value("Thunderfury"))
            .andExpect(jsonPath("$.breakdowns.items[0].iconUrl").value("https://icons/thunderfury.jpg"))
    }

    @Test
    fun `summary shows live and today's numbers`() {
        send(pageView("/:region/:realm/auctions"))
        send("""{"events":[{"type":"error","name":"api_502"}]}""")

        mvcGet("/api/admin/analytics/summary", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.liveVisitors").value(1))
            .andExpect(jsonPath("$.visitorsToday").value(1))
            .andExpect(jsonPath("$.pageViewsToday").value(1))
            .andExpect(jsonPath("$.errorsToday").value(1))
            .andExpect(jsonPath("$.livePages[0].key").value("/:region/:realm/auctions"))
            .andExpect(jsonPath("$.lastMinutes[0].visitors").value(1))
    }

    private fun pageView(route: String) = """{"events":[{"type":"pageview","name":"$route"}]}"""

    private fun count() = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM analytics_event", Long::class.java)

    private fun send(
        body: String,
        actor: Actor? = null,
        userAgent: String = BROWSER,
        ip: String = "203.0.113.7",
    ): ResultActions {
        val request =
            post("/api/analytics/events")
                .contextPath("/api")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .header("User-Agent", userAgent)
                .header("X-Forwarded-For", ip)
        if (actor != null) {
            request.with(
                jwt()
                    .jwt { it.subject(actor.subject).claim("cognito:groups", actor.groups) }
                    .authorities(cognitoGroupsGrantedAuthoritiesConverter),
            )
        }
        val actions = mockMvc.perform(request)
        val result = actions.andReturn()
        return if (result.request.isAsyncStarted) mockMvc.perform(asyncDispatch(result)) else actions
    }
}
