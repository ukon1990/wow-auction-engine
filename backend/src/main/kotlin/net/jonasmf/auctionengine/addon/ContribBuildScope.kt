package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.generated.model.DataBuild
import java.sql.ResultSet

/*
 * Patch-aware community statistics (#149), one rule for all of them: a statistic of a group (a loot source, a salvage
 * group or key, an item's sales) uses only data from the current patch of its game version when that data alone meets
 * the statistic's minimum sample, else all data, and says which. The current patch is the version (major.minor.patch)
 * of the newest build number contributed for the game version (contrib_epoch_build); epochs without a known build count
 * as older. See docs/game-maps.md.
 */

/** Minimum current-patch sample of loot (kills or loots of one source) and salvage yields (casts). */
internal const val MIN_CURRENT_SAMPLE = 20

/** `cv`: one row whose `version` is the current patch of game version [gameVersionId], NULL while no build is known. */
internal fun currentVersionJoin(gameVersionId: String) =
    "CROSS JOIN (SELECT (SELECT eb.version FROM contrib_epoch_build eb WHERE eb.game_version_id = $gameVersionId " +
        "ORDER BY eb.build DESC LIMIT 1) AS version) cv"

/** `contrib_epoch_build [row]_eb`: the build of the collector and epoch of the contributed row [row], if known. */
internal fun epochBuildJoin(row: String) =
    "LEFT JOIN contrib_epoch_build ${row}_eb ON ${row}_eb.collector_id = $row.collector_id " +
        "AND ${row}_eb.game_version_id = $row.game_version_id AND ${row}_eb.epoch = $row.epoch"

/** The current-patch part of the sum of [sample] over rows of [row] (see [epochBuildJoin]). */
internal fun currentSum(
    sample: String,
    row: String,
) = "SUM(IF(${row}_eb.version = cv.version, $sample, 0))"

/** The patch of the newest build among the epoch builds of the rows of [row]; NULL when none is known. */
internal fun newestVersionSql(row: String) = "SUBSTRING(MAX(CONCAT(LPAD(${row}_eb.build, 10, '0'), ${row}_eb.version)), 11)"

/**
 * The rule as columns of a group with [current] of [total] samples from the current patch (needs `cv`):
 * `current_only` when [current] meets [min]; `build_scope` current (only current data used, or all of it is current),
 * mixed (all data, some of it current) or olderOnly (nothing current), NULL while no build is known; `build` the
 * current patch, or for olderOnly [older] (the newest older patch, if known).
 */
internal fun buildScopeColumns(
    current: String,
    total: String,
    min: Int,
    older: String = "NULL",
) = """
    $current >= $min AS current_only,
    CASE WHEN cv.version IS NULL THEN NULL WHEN $current >= $min OR $current = $total THEN 'current'
        WHEN $current > 0 THEN 'mixed' ELSE 'olderOnly' END AS build_scope,
    IF($current > 0, cv.version, $older) AS build
    """.trimIndent()

/** Whether a row of [row] (see [epochBuildJoin]) counts in its group's [buildScopeColumns] row [scope]; true without one. */
internal fun inScopeSql(
    scope: String,
    row: String,
) = "COALESCE(NOT $scope.current_only OR ${row}_eb.version <=> $scope.build, TRUE)"

/** `build_scope` and `build` of [buildScopeColumns]; null while no build is known. */
internal fun ResultSet.dataBuild(): DataBuild? =
    getString("build_scope")?.let { DataBuild(DataBuild.Scope.forValue(it), getString("build")) }
