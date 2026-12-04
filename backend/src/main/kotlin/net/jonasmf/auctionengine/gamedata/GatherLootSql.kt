package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.addon.MIN_CURRENT_SAMPLE
import net.jonasmf.auctionengine.addon.buildScopeColumns
import net.jonasmf.auctionengine.addon.currentSum
import net.jonasmf.auctionengine.addon.currentVersionJoin
import net.jonasmf.auctionengine.addon.epochBuildJoin
import net.jonasmf.auctionengine.addon.inScopeSql
import net.jonasmf.auctionengine.addon.newestVersionSql
import net.jonasmf.auctionengine.generated.model.WorldProfession

/**
 * Trade Goods (item class 7) subclasses that gathering from a corpse gives, and the profession behind each: 6 Leather
 * (hides and leather), 9 Herb, 7 Metal & Stone; 1 Parts (engineering salvage) and 10 Elemental count as gathering but
 * add to no profession's value. Retail and Forever use the same ids; see docs/game-maps.md.
 */
private val GATHER_SUBCLASSES =
    mapOf(6 to WorldProfession.SKINNING, 9 to WorldProfession.HERBALISM, 7 to WorldProfession.MINING, 1 to null, 10 to null)

/** The gathering profession of the `item_subclass` row [subclass] (class 7 only), else NULL. */
internal fun gatherProfessionSql(subclass: String): String =
    "CASE WHEN $subclass.class_id = 7 THEN CASE $subclass.subclass_id " +
        GATHER_SUBCLASSES.entries.filter { it.value != null }.joinToString(" ") { "WHEN ${it.key} THEN '${it.value!!.value}'" } + " END END"

/**
 * Joins [countedLootSql] and [countedSql] need onto the `contrib_loot_item` row [li], all by primary key: for gather
 * results, the kill record of the same collector, epoch, NPC and item, and the item's subclass (override first).
 */
internal fun countedLootJoins(li: String): String =
    """
    LEFT JOIN contrib_loot_item ${li}_k ON $li.source_kind = 'gather' AND ${li}_k.collector_id = $li.collector_id
        AND ${li}_k.game_version_id = $li.game_version_id AND ${li}_k.epoch = $li.epoch AND ${li}_k.source_kind = 'kill'
        AND ${li}_k.source_id = $li.source_id AND ${li}_k.item_id = $li.item_id
    LEFT JOIN item ${li}_o ON $li.source_kind = 'gather' AND ${li}_o.id = $li.item_id AND ${li}_o.game_version_id = $li.game_version_id
        AND ${li}_o.is_override = 1
    LEFT JOIN item ${li}_b ON $li.source_kind = 'gather' AND ${li}_b.id = $li.item_id AND ${li}_b.game_version_id = $li.game_version_id
        AND ${li}_b.is_override = 0
    LEFT JOIN item_subclass ${li}_s ON ${li}_s.internal_id = COALESCE(${li}_o.item_subclass_id, ${li}_b.item_subclass_id)
    """.trimIndent()

/**
 * Whether the `contrib_loot_item` row [li] counts: any loot but gathering, and gathering materials of which the gather
 * record has more than the kill record (WoW Forever's addon files kill loot again under the corpse's gather key).
 */
internal fun countedLootSql(li: String): String =
    "($li.source_kind <> 'gather' OR (${li}_s.class_id = 7 AND ${li}_s.subclass_id IN (${GATHER_SUBCLASSES.keys.joinToString()})" +
        " AND $li.amount > COALESCE(${li}_k.amount, 0)))"

/** The counted part of [column] (`amount` or `held`) of a counted row [li]: a gather result less the kill record's. */
internal fun countedSql(
    li: String,
    column: String,
): String = "GREATEST($li.$column - COALESCE(${li}_k.$column, 0), 1)"

/** Whether the collector and epoch of the loot source row [ls] gathered a counted result from its source's corpse. */
internal fun gatheredSql(ls: String): String =
    """
    EXISTS (
        SELECT 1 FROM contrib_loot_item cli ${countedLootJoins("cli")}
        WHERE cli.collector_id = $ls.collector_id AND cli.game_version_id = $ls.game_version_id AND cli.epoch = $ls.epoch
          AND cli.source_kind = 'gather' AND cli.source_id = $ls.source_id AND ${countedLootSql("cli")})
    """.trimIndent()

/** Whether the `contrib_loot_source` row [ls] counts: any loot but gathering, and gather records with a counted item. */
internal fun countedSourceSql(ls: String): String = "($ls.source_kind <> 'gather' OR ${gatheredSql(ls)})"

/**
 * CTE `loot_scope`: the patch rule ([buildScopeColumns]) per counted loot source of [sources] (a SELECT of
 * `source_kind, source_id`), its kills or loots being the sample. Gathering a corpse follows its kills' rule, so gather
 * results and the kills they are divided by ([LootTotal.gatherKills]) come from the same patches.
 */
internal fun lootScopeCte(sources: String): String =
    """
    loot_scope AS (
        SELECT s.source_kind, s.source_id,
            ${buildScopeColumns(currentSum("ls.opened", "ls"), "SUM(ls.opened)", MIN_CURRENT_SAMPLE, newestVersionSql("ls"))}
        FROM (SELECT DISTINCT * FROM ($sources) s0) s
        JOIN contrib_loot_source ls ON ls.game_version_id = :gameVersionId
            AND ls.source_kind = IF(s.source_kind = 'gather', 'kill', s.source_kind) AND ls.source_id = s.source_id
        ${epochBuildJoin("ls")}
        ${currentVersionJoin(":gameVersionId")}
        WHERE ${countedSourceSql("ls")}
        GROUP BY s.source_kind, s.source_id
    )
    """.trimIndent()

/** Joins the [lootScopeCte] row (`[row]_sc`) and the epoch build of the loot source or item row [row]. */
internal fun lootScopeJoins(row: String): String =
    "${epochBuildJoin(row)} LEFT JOIN loot_scope ${row}_sc ON ${row}_sc.source_kind = $row.source_kind AND ${row}_sc.source_id = $row.source_id"

/** Whether the loot row [row] (with [lootScopeJoins]) counts under its source's patch rule. */
internal fun inLootScopeSql(row: String): String = inScopeSql("${row}_sc", row)
