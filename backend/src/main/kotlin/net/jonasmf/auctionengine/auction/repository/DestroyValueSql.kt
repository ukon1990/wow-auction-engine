package net.jonasmf.auctionengine.auction.repository

import net.jonasmf.auctionengine.addon.currentVersionJoin
import net.jonasmf.auctionengine.addon.storedScopeSql
import net.jonasmf.auctionengine.constant.GameVersion
import java.sql.ResultSet

/** Own and community yields give a value from this many casts (the addon's TRUSTED_CASTS). */
internal const val DESTROY_MIN_CASTS = 20

/** Caps a destroy value (1 million gold), so implausible yields or prices cannot overflow the row's copper amounts. */
internal const val DESTROY_MAX_VALUE = 10_000_000_000L

/** What one destroyed item gives of a result: its yield per item × price, AH and scan prices after the 5% AH cut. */
internal const val DESTROY_RESULT_VALUE = "y.per_input * p.price * IF(p.price_source = 'vendor', 1, 0.95)"

/** A search row's destroy value (see [DestroyValueSql]); [value] and [margin] are null below [DESTROY_MIN_CASTS] casts. */
data class DestroyValue(
    val action: String,
    val value: Long?,
    val margin: Long?,
    val source: String,
    val casts: Int?,
)

/**
 * Destroy value (disenchant, mill, prospect) per item on a house, see docs/destroy-value.md. [ctes] builds the
 * yields of every group, picks each group's best source and prices it; [join] maps item rows to their group. Groups
 * are few (herbs, ores and expansion × quality × weapon/armor), so the CTEs stay small; only the join runs per row.
 */
internal class DestroyValueSql(
    private val gameVersion: GameVersion,
    /** The signed-in caller who prefers their own data; null leaves out the own salvage log. */
    private val ownSubject: String?,
) {
    private val gv = gameVersion.id

    /** Whether the game version has destroy values: MoP Classic has no salvage data. */
    val enabled = gameVersion != GameVersion.CLASSIC

    /** Binds of [ctes], in order; none when not [enabled], as the CTEs are then left out. */
    val params = if (enabled) listOfNotNull(ownSubject, ownSubject) else emptyList()

    /**
     * `destroy_yield` (group_key, source, result_item_id, per_input, chance, casts, inputs, players, build_scope, build,
     * pick: 1 best),
     * `destroy_price` (the reagent price chain on [houseId] and [commodityId]) and `destroy_item`
     * (item_key, group_key, action, source, casts, value), separated by commas.
     */
    fun ctes(
        houseId: Int,
        commodityId: Int,
    ): String =
        """
            ${if (ownSubject == null) "" else "${ownEventsCte()},"}
            destroy_yield AS (
                SELECT y.*,
                    CASE WHEN y.source = 'own' AND y.casts >= $DESTROY_MIN_CASTS THEN 1
                        WHEN y.source = 'community' AND y.casts >= $DESTROY_MIN_CASTS THEN 2
                        WHEN y.source = 'researched' THEN 3 WHEN y.source = 'community' THEN 4 ELSE 5 END AS pick
                FROM (
                    SELECT s.yield_key AS group_key, 'community' AS source, s.result_item_id, s.per_input, s.chance, s.casts, s.inputs,
                        s.players, ${storedScopeSql("s")}, s.build
                    FROM contrib_salvage_stat s ${currentVersionJoin("$gv")} WHERE s.game_version_id = $gv
                    UNION ALL
                    SELECT yield_key, 'researched', result_item_id, per_input, chance, NULL, NULL, NULL, NULL, NULL
                    FROM salvage_researched WHERE game_version_id = $gv
                    ${if (ownSubject == null) "" else "UNION ALL ${ownYieldSql()}"}
                ) y
            ),
            destroy_result AS (SELECT DISTINCT result_item_id AS item_id FROM destroy_yield),
            destroy_price AS (
                ${RecipeReagentPricingSql.priceChainSql(
                currentUnitPriceSql("pi.item_id", "$houseId", "$commodityId"),
                "$houseId, $commodityId",
                gameVersion,
                pricingItems = "destroy_result",
            )}
            ),
            destroy_item AS (
                SELECT item_key, group_key, action, source, casts, value FROM (
                    SELECT g.*, ROW_NUMBER() OVER (PARTITION BY g.item_key ORDER BY g.value IS NULL, g.value DESC) AS n
                    FROM (
                        SELECT $DESTROY_ITEM_KEY AS item_key,
                            y.group_key, $ACTION AS action, y.source, MAX(y.casts) AS casts,
                            IF(MIN(y.pick) <= 3, LEAST(ROUND(SUM($DESTROY_RESULT_VALUE)), $DESTROY_MAX_VALUE), NULL) AS value,
                            ROW_NUMBER() OVER (PARTITION BY y.group_key ORDER BY MIN(y.pick)) AS best
                        FROM destroy_yield y LEFT JOIN destroy_price p ON p.item_id = y.result_item_id
                        GROUP BY y.group_key, y.source
                    ) g
                    WHERE g.best = 1
                ) d
                WHERE d.n = 1
            )
            """.trimIndent()

    /**
     * Joins `destroy_item dv` to [itemId]; nothing when not [enabled]. [item] is a joined `v_item` alias of the same
     * item; null joins one. Aliases are fixed, so use it once per query block.
     */
    fun join(
        itemId: String,
        item: String? = null,
    ): String =
        if (!enabled) {
            ""
        } else {
            """
        ${itemJoins(itemId, item ?: "dvi", joinItem = item == null)}
        LEFT JOIN destroy_item dv ON dv.item_key = COALESCE(${disenchantKey(item ?: "dvi")}, CONCAT('i:', $itemId))
        """.trimIndent()
        }

    /** Row columns read by [destroyValue]; [margin] is a SQL expression over `dv.value`. */
    fun columns(margin: String): String =
        if (enabled) {
            "dv.action AS destroy_action, dv.value AS destroy_value, $margin AS destroy_margin, dv.source AS destroy_source, " +
                "dv.casts AS destroy_casts"
        } else {
            "NULL AS destroy_action, NULL AS destroy_value, NULL AS destroy_margin, NULL AS destroy_source, NULL AS destroy_casts"
        }

    /** The group key of [itemId] from the catalogue: its disenchant group, else `i:<id>` for mill and prospect groups. */
    fun itemKeySql(itemId: String): String =
        "SELECT COALESCE(${disenchantKey("dvi")}, CONCAT('i:', $itemId)) FROM (SELECT 1) one ${itemJoins(itemId, "dvi", joinItem = true)}"

    /**
     * The disenchant group of weapons and armor of uncommon to epic quality: `d:<expansion>:<quality>:<W|A>`, on
     * Forever with `:<band>`, the item level rounded up to a multiple of 5. NULL for anything else.
     */
    private fun disenchantKey(item: String): String {
        val quality = "CASE dvq.type WHEN 'UNCOMMON' THEN 2 WHEN 'RARE' THEN 3 WHEN 'EPIC' THEN 4 END"
        val parts =
            if (gameVersion == GameVersion.FOREVER) {
                "'0', ':', $quality, ':', IF($item.item_class_id = 2, 'W', 'A'), ':', CEIL($item.level / 5) * 5"
            } else {
                "dvx.major_version - 1, ':', $quality, ':', IF($item.item_class_id = 2, 'W', 'A')"
            }
        return "IF($item.item_class_id IN (2, 4), CONCAT('d:', $parts), NULL)"
    }

    private fun itemJoins(
        itemId: String,
        item: String,
        joinItem: Boolean,
    ): String =
        listOfNotNull(
            "LEFT JOIN v_item $item ON $item.id = $itemId AND $item.game_version_id = $gv".takeIf { joinItem },
            "LEFT JOIN item_quality dvq ON dvq.internal_id = $item.quality_id",
            // The addon numbers expansions from 0 (Classic); WoW Forever is all Classic and has no expansion ids.
            "LEFT JOIN expansion dvx ON dvx.id = $item.expansion_id".takeIf { gameVersion != GameVersion.FOREVER },
        ).joinToString("\n")

    /** The owner's readable salvage events with their group; takes the subject twice. */
    private fun ownEventsCte(): String =
        """
        destroy_own_event AS (
            SELECT e.id, e.inputs, e.casts,
                IF(e.action = 'disenchant', ${disenchantKey("dvi")}, CONCAT(LEFT(e.action, 1), ':', e.item_id)) AS group_key
            FROM addon_salvage_event e
                ${itemJoins("e.item_id", "dvi", joinItem = true)}
            WHERE e.owner_subject = ? AND e.game_version_id = $gv
              AND e.import_id IN (SELECT id FROM addon_import WHERE owner_subject = ? AND status IN ('complete', 'replaced'))
        )
        """.trimIndent()

    /** Own yields per group like the community's: per item = Σ quantity ÷ Σ inputs, chance over single casts. */
    private fun ownYieldSql(): String =
        """
        SELECT o.group_key, 'own', r.item_id, CAST(SUM(r.quantity) AS DOUBLE) / t.inputs, CAST(SUM(o.casts = 1) AS DOUBLE) / t.single,
            t.casts, t.inputs, 1, NULL, NULL
        FROM destroy_own_event o
            JOIN addon_salvage_result r ON r.event_id = o.id
            ${plausibleResultJoin("r.item_id", "o.group_key", "$gv")}
            JOIN (
                SELECT group_key, SUM(inputs) AS inputs, SUM(casts) AS casts, NULLIF(SUM(casts = 1), 0) AS single
                FROM destroy_own_event GROUP BY group_key
            ) t ON t.group_key = o.group_key
        GROUP BY o.group_key, r.item_id
        """.trimIndent()
}

/**
 * Joins `v_item dri` of [itemId] only when the action of [groupKey] can give it: milling pigments (Trade Goods 7,
 * subclass 16 Inscription), prospecting and crushing gems and powders (4 Jewelcrafting; 11 Other, the gems of WoW
 * Forever and retail's Crystalline Powder), disenchanting enchanting materials (12 Enchanting). So no account can make
 * a group yield a mount. Retail and Forever alike; see docs/destroy-value.md.
 */
internal fun plausibleResultJoin(
    itemId: String,
    groupKey: String,
    gameVersionId: String,
): String =
    """
    JOIN v_item dri ON dri.id = $itemId AND dri.game_version_id = $gameVersionId
    JOIN item_subclass drs ON drs.internal_id = dri.item_subclass_id AND drs.class_id = 7
        AND (LEFT($groupKey, 1), drs.subclass_id) IN (('m', 16), ('p', 4), ('p', 11), ('d', 12))
    """.trimIndent()

/** The item side of a yield's group `y.group_key`: the disenchant group itself, `i:<herb or ore>` otherwise. */
internal const val DESTROY_ITEM_KEY = "IF(y.group_key LIKE 'd:%', y.group_key, CONCAT('i:', SUBSTRING(y.group_key, 3)))"

/** `m` and `p` keys are milling and prospecting, `d` disenchanting. */
private const val ACTION = "CASE LEFT(y.group_key, 1) WHEN 'm' THEN 'mill' WHEN 'p' THEN 'prospect' ELSE 'disenchant' END"

/** The `destroy` search filter: `destroyable` rows with a [value], `profitable` ones with a positive [margin]. */
internal fun destroyPredicate(
    filter: String?,
    value: String,
    margin: String,
): String? =
    when (filter) {
        "destroyable" -> "$value IS NOT NULL"
        "profitable" -> "$margin > 0"
        else -> null
    }

/** Reads [DestroyValueSql.columns]; null when the item has no destroy group with yields. */
internal fun ResultSet.destroyValue(): DestroyValue? {
    val action = getString("destroy_action") ?: return null
    return DestroyValue(
        action = action,
        value = getLong("destroy_value").takeUnless { wasNull() },
        margin = getLong("destroy_margin").takeUnless { wasNull() },
        source = getString("destroy_source"),
        casts = getInt("destroy_casts").takeUnless { wasNull() },
    )
}
