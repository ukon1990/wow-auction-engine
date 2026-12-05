package net.jonasmf.auctionengine.admin.background

import net.jonasmf.auctionengine.config.MVCIntegrationTest
import net.jonasmf.auctionengine.health.BlizzardApiStatusTracker
import net.jonasmf.auctionengine.schedules.BackgroundWorkLauncher
import net.jonasmf.auctionengine.schedules.SyncJobRunRepository
import net.jonasmf.auctionengine.schedules.WorkPriority
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.ResultActions
import java.net.URI
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicBoolean
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class AdminBackgroundControllerTest : MVCIntegrationTest() {
    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    private lateinit var syncJobRuns: SyncJobRunRepository

    @Autowired
    private lateinit var blizzardApiStatus: BlizzardApiStatusTracker

    @Autowired
    private lateinit var launcher: BackgroundWorkLauncher

    @Test
    fun `background endpoints reject anonymous callers and callers outside the admin group`() {
        val calls: List<(Actor?) -> ResultActions> =
            listOf(
                { mvcGet("/api/admin/background/maps", it) },
                { mvcPost("/api/admin/background/maps/build", mapOf("gameVersion" to "retail", "rebuild" to false), it) },
                { mvcGet("/api/admin/background/media-failures", it) },
                { mvcPost("/api/admin/background/media-failures/retry", mapOf("runNow" to false), it) },
                { mvcGet("/api/admin/background/storage", it) },
                { mvcPost("/api/admin/background/storage/scan", actor = it) },
                { mvcGet("/api/admin/background/sync-jobs", it) },
                { mvcGet("/api/admin/background/blizzard-api", it) },
                { mvcPost("/api/admin/background/sync-jobs/item-sync/run", actor = it) },
            )

        calls.forEach { call ->
            call(null).andExpect(status().isUnauthorized)
            call(user).andExpect(status().isForbidden)
        }
    }

    @Test
    fun `lists the latest run per job, interrupted ones included, and one job's history for admins`() {
        syncJobRuns.finish(syncJobRuns.start("item-sync")!!, null, 12)
        syncJobRuns.finish(syncJobRuns.start("item-sync")!!, "Blizzard said no", null)
        syncJobRuns.start("tsm-region-sync")
        syncJobRuns.markInterrupted()

        mvcGet("/api/admin/background/sync-jobs", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].jobName").value("item-sync"))
            .andExpect(jsonPath("$[0].status").value("FAILED"))
            .andExpect(jsonPath("$[0].error").value("Blizzard said no"))
            .andExpect(jsonPath("$[1].status").value("INTERRUPTED"))
        mvcGet("/api/admin/background/sync-jobs?job=item-sync", admin)
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[1].status").value("SUCCEEDED"))
            .andExpect(jsonPath("$[1].changes").value(12))
    }

    @Test
    fun `admins start a known job now and get 404 for an unknown one`() {
        launcher.launchSingleFlight(AtomicBoolean(), "test-job", WorkPriority.MAINTENANCE) {}

        mvcPost("/api/admin/background/sync-jobs/test-job/run", actor = admin)
            .andExpect(status().isAccepted)
            .andExpect(jsonPath("$.started").isBoolean)
        mvcPost("/api/admin/background/sync-jobs/no-such-job/run", actor = admin).andExpect(status().isNotFound)
    }

    @Test
    fun `players see only the auction house status, admins every API area`() {
        val minute = LocalDateTime.now(ZoneOffset.UTC).minusMinutes(2)
        jdbcTemplate.update(
            """
            INSERT INTO blizzard_api_status_minute VALUES
                (?, 'us', 'auctions', 0, 0, 3, 0, 10), (?, 'eu', 'auctions', 9, 0, 0, 0, 10), (?, 'eu', 'item', 0, 40, 5, 0, 10),
                (?, 'kr', 'auctions', 0, 0, 1, 0, 10)
            """.trimIndent(),
            minute,
            minute,
            minute,
            minute,
        )
        blizzardApiStatus.record(URI("https://eu.api.blizzard.com/data/wow/item/1"), 404, System.nanoTime())

        mvcGet("/api/status/blizzard", null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(3))
            .andExpect(jsonPath("$[?(@.region == 'us')].status").value("DOWN"))
            .andExpect(jsonPath("$[?(@.region == 'kr')].status").value("OK"))
            .andExpect(jsonPath("$[?(@.region == 'eu')].status").value("OK"))
        mvcGet("/api/admin/background/blizzard-api", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[?(@.region == 'eu' && @.area == 'item')].status").value("DOWN"))
            .andExpect(jsonPath("$[?(@.region == 'eu' && @.area == 'item')].calls").value(45))
    }

    @Test
    fun `lists map builds and storage for admins`() {
        mvcGet("/api/admin/background/maps", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.builds").isArray)
            .andExpect(jsonPath("$.withoutPicture").isNumber)
        mvcGet("/api/admin/background/storage", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.scanning").value(false))
    }

    @Test
    fun `lists failed media fetches and clears the chosen ones so the backfill retries them`() {
        insertFailure("ITEM_APPEARANCE", 1, disabled = true)
        insertFailure("ITEM_APPEARANCE", 2, disabled = false)
        insertFailure("NPC_PORTRAIT", 3, disabled = true)

        mvcGet("/api/admin/background/media-failures?disabledOnly=true", admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.counts[?(@.kind == 'ITEM_APPEARANCE')].disabled").value(1))
            .andExpect(jsonPath("$.counts[?(@.kind == 'ITEM_APPEARANCE')].coolingDown").value(1))
        mvcGet("/api/admin/background/media-failures?kind=NPC_PORTRAIT", admin)
            .andExpect(jsonPath("$.rows[0].entityId").value(3))
            .andExpect(jsonPath("$.rows[0].gameVersion").value("retail"))
            .andExpect(jsonPath("$.rows[0].disabled").value(true))

        val one = mapOf("kind" to "NPC_PORTRAIT", "entityId" to 3, "gameVersion" to "retail")
        mvcPost("/api/admin/background/media-failures/retry", mapOf("entities" to listOf(one), "runNow" to false), admin)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.cleared").value(1))
            .andExpect(jsonPath("$.backfillStarted").value(false))
        mvcPost("/api/admin/background/media-failures/retry", mapOf("kind" to "ITEM_APPEARANCE", "disabledOnly" to true, "runNow" to false), admin)
            .andExpect(jsonPath("$.cleared").value(1))

        mvcGet("/api/admin/background/media-failures", admin)
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.rows[0].entityId").value(2))
    }

    private fun insertFailure(
        kind: String,
        id: Int,
        disabled: Boolean,
    ) {
        jdbcTemplate.update(
            """
            INSERT INTO blizzard_media_fetch_failure
                (entity_kind, entity_id, game_version_id, failure_count, last_failed_at, next_retry_at, manual_disabled)
            VALUES (?, ?, 1, 3, UTC_TIMESTAMP(), UTC_TIMESTAMP() + INTERVAL 1 HOUR, ?)
            """.trimIndent(),
            kind,
            id,
            disabled,
        )
    }
}
