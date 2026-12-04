package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.config.MVCIntegrationTest
import net.jonasmf.auctionengine.generated.model.AddonDataExport
import net.jonasmf.auctionengine.generated.model.AddonImportRequest
import net.jonasmf.auctionengine.generated.model.AddonPersonalSection
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.module.kotlin.readValue
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private const val CRAFTER = "Crafter-ArgentDawn"
private const val ALT = "Alt-ArgentDawn"

class AddonDataExportControllerIntegrationTest : MVCIntegrationTest() {
    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    private lateinit var limiter: AddonExportRateLimiter

    private val imports = "/api/profile/addon-imports"
    private val export = "/api/profile/addon-data/export"
    private val hourAgo = Instant.now().epochSecond - 3600
    private val hourAgoMs = hourAgo * 1000

    @BeforeEach
    fun resetLimiter() {
        limiter.reset()
        limiter.clock = Clock.systemUTC()
    }

    @Test
    fun `anonymous callers are rejected`() {
        mvcGet("$export?gameVersion=retail", actor = null).andExpect(status().isUnauthorized)
    }

    @Test
    fun `the export gives back what the user uploaded`() {
        uploadComplete(upload(), everything())

        val exported = exportOf(user)

        assertThat(exported.gameVersion).isEqualTo(AddonDataExport.GameVersion.RETAIL)
        assertThat(exported.region).isEqualTo(AddonDataExport.Region.EU)
        assertThat(exported.characters).isEqualTo(upload().characters)
        assertThat(exported.personal).isEqualTo(everything())
    }

    @Test
    fun `admins export their own data like users`() {
        uploadComplete(upload(), everything(), admin)

        assertThat(exportOf(admin).personal).isEqualTo(everything())
    }

    @Test
    fun `ledger and salvage entries of replaced and complete uploads are both kept, holdings come from the newest`() {
        uploadComplete(upload(), everything())
        val newer =
            section(
                holdings = listOf(holding(CRAFTER, 300)),
                ledger = listOf(event("buy", hourAgoMs + 10)),
                salvage = listOf(salvage(hourAgoMs + 20, 2770, mapOf("itemId" to 774, "quantity" to 2, "worth" to 5))),
            )
        uploadComplete(upload(), newer)
        assertThat(jdbcTemplate.queryForList("SELECT status FROM addon_import ORDER BY id", String::class.java))
            .containsExactly("replaced", "complete")

        val personal = exportOf(user).personal

        assertThat(personal.holdings).isEqualTo(newer.holdings)
        assertThat(personal.warbandBank).isEmpty()
        assertThat(personal.income).isEmpty()
        assertThat(personal.ledgerEvents).isEqualTo(everything().ledgerEvents + newer.ledgerEvents)
        assertThat(personal.salvageLog).isEqualTo(everything().salvageLog.orEmpty() + newer.salvageLog.orEmpty())
    }

    @Test
    fun `the export names the newest complete import and the device that uploaded it`() {
        uploadComplete(upload().copy(deviceId = "laptop-1", deviceName = "Laptop"), everything())
        uploadComplete(upload().copy(deviceId = "desk-01", deviceName = "Gaming PC"), section())
        createImport(upload().copy(deviceId = "laptop-1", deviceName = "Laptop"))
        val (newestId, completedAt) =
            jdbcTemplate.queryForObject("SELECT id, completed_at FROM addon_import WHERE status = 'complete'") { rs, _ ->
                rs.getLong("id") to rs.getTimestamp("completed_at").toInstant()
            }!!

        val exported = exportOf(user)

        assertThat(exported.importId).isEqualTo(newestId)
        assertThat(exported.uploadedAt.toInstant()).isEqualTo(completedAt)
        assertThat(exported.deviceId).isEqualTo("desk-01")
        assertThat(exported.deviceName).isEqualTo("Gaming PC")
    }

    @Test
    fun `sub-second ledger times come back to the millisecond`() {
        val ledger = listOf(event("sell", hourAgoMs + 1), event("buy", hourAgoMs + 437), event("vendor", hourAgoMs + 999))
        uploadComplete(upload(), section(ledger = ledger))

        assertThat(exportOf(user).personal.ledgerEvents.map { it.ts }).containsExactly(hourAgoMs + 1, hourAgoMs + 437, hourAgoMs + 999)
    }

    @Test
    fun `another user's data is never exported`() {
        uploadComplete(upload(), everything(), otherUser)
        mvcGet("$export?gameVersion=retail").andExpect(status().isNotFound)

        uploadComplete(upload(), section(holdings = listOf(holding(CRAFTER, 100))))

        val personal = exportOf(user).personal
        assertThat(personal.holdings.flatMap { it.items }.map { it.itemId }).containsExactly(100)
        assertThat(personal.ledgerEvents).isEmpty()
        assertThat(personal.salvageLog).isEmpty()
    }

    @Test
    fun `forever characters come back with their ruleset and apart from retail`() {
        uploadComplete(upload(), everything())
        val forever = upload("forever")
        uploadComplete(forever, section(holdings = listOf(holding(CRAFTER, 200))))

        val exported = exportOf(user, "forever")

        assertThat(exported.gameVersion).isEqualTo(AddonDataExport.GameVersion.FOREVER)
        assertThat(exported.characters).isEqualTo(forever.characters)
        assertThat(exported.characters.map { it.foreverRuleset?.value }).containsOnly("pvp")
        assertThat(exported.personal.holdings.flatMap { it.items }.map { it.itemId }).containsExactly(200)
        assertThat(exported.personal.ledgerEvents).isEmpty()
    }

    @Test
    fun `without a complete personal import the export is not found`() {
        val unfinished = createImport(upload())
        mvcPut("$imports/$unfinished/personal", everything()).andExpect(status().isNoContent)

        mvcGet("$export?gameVersion=retail")
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun `an unsupported game version is rejected`() {
        listOf("classic", "nope").forEach { mvcGet("$export?gameVersion=$it").andExpect(status().isBadRequest) }
        mvcGet(export).andExpect(status().isBadRequest)
    }

    @Test
    fun `exports are limited per account and minute`() {
        limiter.clock = Clock.fixed(Instant.parse("2026-05-01T12:00:30Z"), ZoneOffset.UTC)
        repeat(6) { mvcGet("$export?gameVersion=retail").andExpect(status().isNotFound) }

        mvcGet("$export?gameVersion=retail")
            .andExpect(status().isTooManyRequests)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(429))
        mvcGet("$export?gameVersion=retail", otherUser).andExpect(status().isNotFound)
        limiter.clock = Clock.fixed(Instant.parse("2026-05-01T12:01:00Z"), ZoneOffset.UTC)
        mvcGet("$export?gameVersion=retail").andExpect(status().isNotFound)
    }

    private fun exportOf(
        actor: Actor,
        gameVersion: String = "retail",
    ): AddonDataExport {
        val body =
            mvcGet("$export?gameVersion=$gameVersion", actor)
                .andExpect(status().isOk)
                .andReturn()
                .response.contentAsString
        return objectMapper.readValue(body)
    }

    private fun upload(gameVersion: String = "retail"): AddonImportRequest {
        val ruleset = if (gameVersion == "forever") "pvp" else null
        return objectMapper.convertValue(
            mapOf(
                "gameVersion" to gameVersion,
                "region" to "eu",
                "addonVersion" to "1.2.0",
                "formats" to mapOf("inventory" to 1),
                "personal" to true,
                "contribute" to false,
                "characters" to
                    listOf(
                        mapOf("name" to "Crafter", "realm" to "ArgentDawn", "faction" to "horde", "foreverRuleset" to ruleset, "professions" to listOf(171, 773)),
                        mapOf("name" to "Alt", "realm" to "ArgentDawn", "faction" to "horde", "foreverRuleset" to ruleset, "professions" to emptyList<Int>()),
                    ),
            ),
            AddonImportRequest::class.java,
        )
    }

    private fun createImport(
        request: AddonImportRequest,
        actor: Actor = user,
    ): Long {
        mvcPost(imports, request, actor).andExpect(status().isCreated)
        return jdbcTemplate.queryForObject("SELECT MAX(id) FROM addon_import", Long::class.java)!!
    }

    private fun uploadComplete(
        request: AddonImportRequest,
        section: AddonPersonalSection,
        actor: Actor = user,
    ) {
        val id = createImport(request, actor)
        mvcPut("$imports/$id/personal", section, actor).andExpect(status().isNoContent)
        mvcPost("$imports/$id/complete", actor = actor).andExpect(status().isOk)
    }

    /** Every field set, in the export's order; Alt has income but no holdings. */
    private fun everything() =
        section(
            holdings = listOf(holding(CRAFTER, 100, 200)),
            warband = listOf(mapOf("itemId" to 100, "count" to 4)),
            ledger =
                listOf(
                    event("sell", hourAgoMs, unit = 50, total = 100, net = 95, deposit = 3, source = "auction"),
                    event("sell", hourAgoMs, unit = 50, total = 100, net = 95, deposit = 3, source = "auction"),
                    event("vendor", hourAgoMs + 5),
                ),
            income =
                listOf(
                    mapOf("character" to CRAFTER, "day" to 20000, "source" to "auction", "gain" to 100, "spend" to 7),
                    mapOf("character" to CRAFTER, "day" to 20000, "source" to "vendor", "gain" to 3, "spend" to 0),
                    mapOf("character" to ALT, "day" to 20001, "source" to "loot", "gain" to 9, "spend" to 1),
                ),
            salvage =
                listOf(
                    salvage(hourAgoMs, 2449, mapOf("itemId" to 39151, "quantity" to 3, "worth" to 2), mapOf("itemId" to 39334, "quantity" to 1)),
                ),
        )

    private fun salvage(
        ts: Long,
        itemId: Int,
        vararg results: Map<String, Any>,
    ) = mapOf(
        "character" to CRAFTER,
        "ts" to ts,
        "action" to "mill",
        "itemId" to itemId,
        "inputs" to 5,
        "casts" to 1,
        "itemWorth" to 12,
        "scanAt" to hourAgo,
        "results" to results.toList(),
    )

    private fun section(
        holdings: List<Map<String, Any>> = emptyList(),
        warband: List<Map<String, Any>> = emptyList(),
        ledger: List<Map<String, Any?>> = emptyList(),
        income: List<Map<String, Any>> = emptyList(),
        salvage: List<Map<String, Any?>> = emptyList(),
    ): AddonPersonalSection =
        objectMapper.convertValue(
            mapOf("holdings" to holdings, "warbandBank" to warband, "ledgerEvents" to ledger, "income" to income, "salvageLog" to salvage),
            AddonPersonalSection::class.java,
        )

    private fun holding(
        character: String,
        vararg itemIds: Int,
    ) = mapOf(
        "character" to character,
        "money" to 12345,
        "seenAt" to hourAgo,
        "items" to itemIds.map { mapOf("itemId" to it, "bags" to 2, "bank" to 1) },
    )

    private fun event(
        kind: String,
        ts: Long,
        unit: Long? = null,
        total: Long? = null,
        net: Long? = null,
        deposit: Long? = null,
        source: String? = null,
    ) = mapOf(
        "character" to CRAFTER,
        "ts" to ts,
        "kind" to kind,
        "itemId" to 100,
        "quantity" to 2,
        "unitCopper" to unit,
        "totalCopper" to total,
        "netCopper" to net,
        "depositCopper" to deposit,
        "source" to source,
    )
}
