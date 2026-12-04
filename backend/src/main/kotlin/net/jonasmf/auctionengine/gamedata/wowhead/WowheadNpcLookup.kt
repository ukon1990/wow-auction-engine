package net.jonasmf.auctionengine.gamedata.wowhead

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.schedules.BackgroundWorkLauncher
import net.jonasmf.auctionengine.schedules.WorkPriority
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.sql.Timestamp
import java.time.Clock
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Looks up contributed NPCs without a contributed name on Wowhead (the game hides units inside instances), one
 * request per [interval] and at most [batchSize] a run; misses are asked again after [retryMissesAfter].
 */
@Component
class WowheadNpcLookup(
    private val client: WowheadNpcClient,
    private val jdbcTemplate: JdbcTemplate,
    private val backgroundWorkLauncher: BackgroundWorkLauncher,
    private val clock: Clock,
    @param:Value("\${wae.world.npc-names.enabled:true}") private val enabled: Boolean,
    @param:Value("\${wae.world.npc-names.batch-size:200}") private val batchSize: Int,
    @param:Value("\${wae.world.npc-names.request-interval:PT1S}") private val interval: Duration,
    @param:Value("\${wae.world.npc-names.retry-misses-after:P30D}") private val retryMissesAfter: Duration,
) {
    private val log = LoggerFactory.getLogger(WowheadNpcLookup::class.java)
    private val running = AtomicBoolean(false)

    @Scheduled(cron = "\${wae.world.npc-names.cron:0 15 * * * *}")
    fun lookUpOnSchedule() {
        if (enabled) backgroundWorkLauncher.launchSingleFlight(running, "wowhead-npc-lookup", WorkPriority.MAINTENANCE, ::lookUp)
    }

    /** Looks up one batch now; returns the number of names found. */
    fun lookUp(): Int {
        val pending = pending()
        var found = 0
        try {
            pending.forEachIndexed { index, (gameVersionId, npcId) ->
                if (index > 0) Thread.sleep(interval)
                val npc = client.npc(GameVersion.fromId(gameVersionId), npcId)
                store(gameVersionId, npcId, npc)
                if (npc.name != null) found++
            }
        } finally {
            log.info("Wowhead NPC lookup: pending={} found={}", pending.size, found)
        }
        return found
    }

    private fun pending(): List<Pair<Int, Int>> =
        jdbcTemplate.query(
            """
            SELECT DISTINCT c.game_version_id, c.npc_id FROM contrib_npc c
            WHERE NOT EXISTS (SELECT 1 FROM contrib_npc n
                              WHERE n.game_version_id = c.game_version_id AND n.npc_id = c.npc_id AND n.name IS NOT NULL)
              AND NOT EXISTS (SELECT 1 FROM wowhead_npc w
                              WHERE w.game_version_id = c.game_version_id AND w.npc_id = c.npc_id AND w.locale = 'en'
                                AND (w.name IS NOT NULL OR w.fetched_at > ?))
            ORDER BY c.game_version_id, c.npc_id LIMIT ?
            """.trimIndent(),
            { rs, _ -> rs.getInt("game_version_id") to rs.getInt("npc_id") },
            Timestamp.from(clock.instant().minus(retryMissesAfter)),
            batchSize,
        )

    private fun store(
        gameVersionId: Int,
        npcId: Int,
        npc: WowheadNpc,
    ) {
        jdbcTemplate.update(
            """
            INSERT INTO wowhead_npc (game_version_id, npc_id, locale, name, level_min, level_max, classification, fetched_at)
            VALUES (?, ?, 'en', ?, ?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE name = VALUES(name), level_min = VALUES(level_min), level_max = VALUES(level_max),
                classification = VALUES(classification), fetched_at = VALUES(fetched_at)
            """.trimIndent(),
            gameVersionId, npcId, npc.name, npc.levelMin, npc.levelMax, npc.classification, Timestamp.from(clock.instant()),
        )
    }
}
