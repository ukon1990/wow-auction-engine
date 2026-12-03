package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.auction.repository.plausibleResultJoin
import net.jonasmf.auctionengine.constant.GameVersion
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository

/** A record giving more than this many of one result per destroyed item is implausible and left out. */
private const val MAX_PER_INPUT = 10

/**
 * The group of a contributed `contrib_salvage s` (the addon's GroupKey): retail disenchant keys drop the item level,
 * Forever ones round it up to a 5-level band with expansion 0, as the catalogue keys in DestroyValueSql.
 */
private val GROUP_KEY =
    """
    CASE WHEN s.yield_key NOT LIKE 'd:%' THEN s.yield_key
        WHEN s.game_version_id = ${GameVersion.FOREVER.id} THEN CONCAT('d:0:', SUBSTRING_INDEX(SUBSTRING_INDEX(s.yield_key, ':', 4), ':', -2),
            ':', CEIL(SUBSTRING_INDEX(s.yield_key, ':', -1) / 5) * 5)
        ELSE SUBSTRING_INDEX(s.yield_key, ':', 4) END
    """.trimIndent()

/** `contrib_salvage_stat`: community salvage yields per group, computed from `contrib_salvage` and its items. */
@Repository
class SalvageStatsRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    /** The groups (by game version) the owner's collectors contributed salvage outcomes to. */
    fun ownerGroups(subject: String): Map<Int, Set<String>> =
        jdbcTemplate
            .query(
                "SELECT DISTINCT s.game_version_id, $GROUP_KEY FROM contrib_salvage s JOIN addon_collector c ON c.id = s.collector_id " +
                    "WHERE c.owner_subject = ?",
                { rs, _ -> rs.getInt(1) to rs.getString(2) },
                subject,
            ).groupBy({ it.first }, { it.second })
            .mapValues { it.value.toSet() }

    /**
     * Recomputes the game version's yields of [groups] (all when null) and returns the row count. Reads without locks,
     * then replaces the rows, so uploads contributing at the same time do not wait on it. Left out: records without
     * inputs (older addon versions) except disenchanting, which counts one input per cast; records with fewer inputs
     * than casts or more single casts than casts; records giving over [MAX_PER_INPUT] of a result per input; and mill
     * and prospect keys of items the catalogue does not know as herbs (Trade Goods subclass 9) or as ore and gems
     * (subclasses 7 Metal & Stone and 4 Jewelcrafting), on retail and Forever alike. Results the action cannot give
     * ([plausibleResultJoin]) are dropped, and the chance is at most 1. Per group, the patch rule (ContribBuildScope.kt)
     * picks the records counted (casts the sample) and `players` counts accounts.
     */
    fun refresh(
        gameVersionId: Int,
        groups: Set<String>? = null,
    ): Int {
        if (groups?.isEmpty() == true) return 0
        val marks = groups?.joinToString { "?" }
        val rawKeys = groups?.map { rawKeyPattern(gameVersionId, it) }
        val rows =
            jdbcTemplate.query(
                """
                WITH r AS (
                    SELECT * FROM (
                        SELECT s.collector_id, s.game_version_id, s.epoch, s.yield_key, s.casts, s.single,
                            COALESCE(s.inputs, s.casts) AS inputs, $GROUP_KEY AS group_key
                        FROM contrib_salvage s
                            LEFT JOIN v_item vi ON s.yield_key NOT LIKE 'd:%' AND vi.id = CAST(SUBSTRING(s.yield_key, 3) AS UNSIGNED)
                                AND vi.game_version_id = s.game_version_id
                            LEFT JOIN item_subclass sc ON sc.internal_id = vi.item_subclass_id AND sc.class_id = 7
                        WHERE s.game_version_id = $gameVersionId ${rawKeys?.let { keys -> "AND (${keys.joinToString(" OR ") { "s.yield_key LIKE ?" }})" }.orEmpty()}
                          AND (s.yield_key LIKE 'd:%' OR s.inputs IS NOT NULL
                              AND (s.yield_key LIKE 'm:%' AND sc.subclass_id = 9 OR s.yield_key LIKE 'p:%' AND sc.subclass_id IN (4, 7)))
                          AND COALESCE(s.inputs, s.casts) >= s.casts AND COALESCE(s.single, 0) <= s.casts
                          AND NOT EXISTS (
                              SELECT 1 FROM contrib_salvage_item x
                              WHERE x.collector_id = s.collector_id AND x.game_version_id = s.game_version_id AND x.epoch = s.epoch
                                AND x.yield_key = s.yield_key AND x.amount > $MAX_PER_INPUT * COALESCE(s.inputs, s.casts)
                          )
                    ) k ${marks?.let { "WHERE group_key IN ($it)" }.orEmpty()}
                ),
                sc AS (
                    SELECT r.group_key, ${buildScopeColumns(currentSum("r.casts", "r"), "SUM(r.casts)", MIN_CURRENT_SAMPLE, newestVersionSql("r"))}
                    FROM r ${epochBuildJoin("r")} ${currentVersionJoin("$gameVersionId")}
                    GROUP BY r.group_key
                ),
                u AS (
                    SELECT r.*, ac.owner_subject, sc.build_scope, sc.build FROM r JOIN sc ON sc.group_key = r.group_key
                        JOIN addon_collector ac ON ac.id = r.collector_id ${epochBuildJoin("r")}
                    WHERE ${inScopeSql("sc", "r")}
                )
                SELECT u.group_key, i.item_id, CAST(SUM(i.amount) AS DOUBLE) / MAX(t.inputs) AS per_input,
                    LEAST(CAST(SUM(i.hits) AS DOUBLE) / MAX(t.single), 1) AS chance, LEAST(MAX(t.casts), ${Int.MAX_VALUE}) AS casts,
                    LEAST(MAX(t.inputs), ${Int.MAX_VALUE}) AS inputs, MAX(t.players) AS players, MAX(u.build_scope) AS build_scope,
                    MAX(u.build) AS build
                FROM u
                    JOIN contrib_salvage_item i ON i.collector_id = u.collector_id AND i.game_version_id = $gameVersionId
                        AND i.epoch = u.epoch AND i.yield_key = u.yield_key
                    ${plausibleResultJoin("i.item_id", "u.group_key", "$gameVersionId")}
                    JOIN (
                        SELECT group_key, SUM(casts) AS casts, SUM(inputs) AS inputs, NULLIF(SUM(single), 0) AS single,
                            COUNT(DISTINCT owner_subject) AS players
                        FROM u GROUP BY group_key HAVING inputs > 0
                    ) t ON t.group_key = u.group_key
                GROUP BY u.group_key, i.item_id
                """.trimIndent(),
                { rs, _ ->
                    listOf(
                        gameVersionId, rs.getString("group_key"), rs.getInt("item_id"), rs.getDouble("per_input"),
                        rs.getDouble("chance").takeUnless { rs.wasNull() }, rs.getInt("casts"), rs.getInt("inputs"), rs.getInt("players"),
                        rs.getString("build_scope"), rs.getString("build"),
                    )
                },
                *(rawKeys.orEmpty() + groups.orEmpty()).toTypedArray(),
            )
        jdbcTemplate.update(
            "DELETE FROM contrib_salvage_stat WHERE game_version_id = ? ${marks?.let { "AND yield_key IN ($it)" }.orEmpty()}",
            gameVersionId,
            *groups.orEmpty().toTypedArray(),
        )
        return jdbcTemplate.insertRows(
            "contrib_salvage_stat (game_version_id, yield_key, result_item_id, per_input, chance, casts, inputs, players, build_scope, build)",
            rows,
        )
    }
}

/**
 * A LIKE pattern of the raw contributed keys of [group], so a refresh of some groups reads only their rows
 * (`idx_contrib_salvage_key`): mill and prospect keys are the group itself, retail disenchant keys add the item level,
 * Forever ones may carry any expansion and item level of the band.
 */
private fun rawKeyPattern(
    gameVersionId: Int,
    group: String,
): String =
    when {
        !group.startsWith("d:") -> group
        gameVersionId == GameVersion.FOREVER.id -> group.split(":").let { "d:%:${it[2]}:${it[3]}:%" }
        else -> "$group:%"
    }
