package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.generated.model.WorldProfession

/**
 * Trade Goods (item class 7) subclasses that gathering from a corpse gives, and the profession behind each: 6 Leather
 * (hides and leather), 9 Herb, 7 Metal & Stone. Retail and Forever use the same ids; see docs/game-maps.md.
 */
private val GATHER_SUBCLASSES = mapOf(6 to WorldProfession.SKINNING, 9 to WorldProfession.HERBALISM, 7 to WorldProfession.MINING)

/** The gathering profession of the `item_subclass` row [subclass] (class 7 only), else NULL. */
internal fun gatherProfessionSql(subclass: String): String =
    "CASE WHEN $subclass.class_id = 7 THEN CASE $subclass.subclass_id " +
        GATHER_SUBCLASSES.entries.joinToString(" ") { "WHEN ${it.key} THEN '${it.value.value}'" } + " END END"

/**
 * Whether the `contrib_loot_item` row [li] counts: any loot but gathering, and gather results that are gathering
 * materials and no copy of the same record's kill loot (WoW Forever's addon files kill loot again under the corpse's
 * gather key; a copy has the same item and amount as the kill record of that collector, epoch and NPC).
 */
internal fun countedLootSql(li: String): String =
    """
    ($li.source_kind <> 'gather' OR (
        EXISTS (SELECT 1 FROM v_item gi JOIN item_subclass gs ON gs.internal_id = gi.item_subclass_id
                WHERE gi.id = $li.item_id AND gi.game_version_id = $li.game_version_id AND gs.class_id = 7
                  AND gs.subclass_id IN (${GATHER_SUBCLASSES.keys.joinToString()}))
        AND NOT EXISTS (SELECT 1 FROM contrib_loot_item gk
                WHERE gk.collector_id = $li.collector_id AND gk.game_version_id = $li.game_version_id AND gk.epoch = $li.epoch
                  AND gk.source_kind = 'kill' AND gk.source_id = $li.source_id AND gk.item_id = $li.item_id AND gk.amount = $li.amount)))
    """.trimIndent()

/** Whether the `contrib_loot_source` row [ls] counts: any loot but gathering, and gather records with a counted item. */
internal fun countedSourceSql(ls: String): String =
    """
    ($ls.source_kind <> 'gather' OR EXISTS (
        SELECT 1 FROM contrib_loot_item cli
        WHERE cli.collector_id = $ls.collector_id AND cli.game_version_id = $ls.game_version_id AND cli.epoch = $ls.epoch
          AND cli.source_kind = 'gather' AND cli.source_id = $ls.source_id AND ${countedLootSql("cli")}))
    """.trimIndent()
