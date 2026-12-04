package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.generated.model.DataBuild
import net.jonasmf.auctionengine.generated.model.ItemSaleStatsCommunity
import net.jonasmf.auctionengine.generated.model.ItemSaleStatsOwn
import net.jonasmf.auctionengine.generated.model.WorldProfession
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.time.Duration
import java.time.Instant

/** Sale stats cover the last 30 days. */
internal val SALE_WINDOW: Duration = Duration.ofDays(30)

/** Own values replace community and TSM ones only from this many own auctions (sold, expired, cancelled). */
internal const val OWN_MIN_POSTS = 10

/**
 * A player's own auction outcomes per item over [SALE_WINDOW] from their readable ledger: `item_id, sale_rate`
 * (sold ÷ posted quantity), `avg_sale_price` and `posts` (auctions). Takes the owner subject twice as parameters.
 */
internal fun ownSalesSql(gameVersionId: Int): String {
    val sinceMs = Instant.now().minus(SALE_WINDOW).toEpochMilli()
    val total = "COALESCE(e.total_copper, e.unit_copper * e.quantity)"
    return """
        SELECT e.item_id,
               CAST(SUM(IF(e.kind = 'sell', e.quantity, 0)) AS DOUBLE) / NULLIF(SUM(e.quantity), 0) AS sale_rate,
               SUM(IF(e.kind = 'sell', $total, 0)) DIV NULLIF(SUM(IF(e.kind = 'sell' AND $total IS NOT NULL, e.quantity, 0)), 0) AS avg_sale_price,
               COUNT(*) AS posts
        FROM addon_ledger_event e
        WHERE e.owner_subject = ? AND e.game_version_id = $gameVersionId AND e.ts_ms >= $sinceMs
          AND e.kind IN ('sell', 'expired', 'cancel')
          AND e.import_id IN (SELECT id FROM addon_import WHERE owner_subject = ? AND status IN ('complete', 'replaced'))
        GROUP BY e.item_id
    """.trimIndent()
}

/** One player's (account's) contributed auction outcomes of an item; prices in copper. */
data class PlayerSalesRow(
    val itemId: Int,
    val sold: Long,
    val posted: Long,
    val saleTotal: Long,
    val salePriced: Long,
    val auctions: Long,
    /** The item's patch rule, the same on all its rows. */
    val dataBuild: DataBuild?,
)

/** `contrib_sale_stat`, the contributed sales it is computed from, and `addon_setting`. */
@Repository
class SaleStatsRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    /** Items per game version that the owner's collectors contributed sales for. */
    fun ownerItems(subject: String): Map<Int, Set<Int>> =
        jdbcTemplate
            .query(
                """
                SELECT DISTINCT s.game_version_id, s.item_id FROM contrib_sale s
                JOIN addon_collector c ON c.id = s.collector_id WHERE c.owner_subject = ?
                """.trimIndent(),
                { rs, _ -> rs.getInt(1) to rs.getInt(2) },
                subject,
            ).groupBy({ it.first }, { it.second })
            .mapValues { it.value.toSet() }

    /**
     * Sales since [sinceMs] per account and item, of [itemIds] or of all items, under the patch rule (ContribBuildScope.kt):
     * only sales of the current patch when at least [minPlayers] accounts posted the item since then. Sales have no
     * epoch, so they count as current from the first upload of the current patch. An account may own several collectors.
     */
    fun playerSales(
        gameVersionId: Int,
        sinceMs: Long,
        itemIds: List<Int>?,
        minPlayers: Int,
    ): List<PlayerSalesRow> =
        jdbcTemplate.query(
            """
            WITH pv AS (
                SELECT cv.version, (SELECT UNIX_TIMESTAMP(MIN(eb.created_at)) * 1000 FROM contrib_epoch_build eb
                    WHERE eb.game_version_id = $gameVersionId AND eb.version = cv.version) AS since_ms
                FROM (SELECT 1) one ${currentVersionJoin("$gameVersionId")}
            ),
            r AS (
                SELECT s.*, c.owner_subject, s.ts_ms >= pv.since_ms AS cur
                FROM contrib_sale s JOIN addon_collector c ON c.id = s.collector_id CROSS JOIN pv
                WHERE s.game_version_id = $gameVersionId AND s.ts_ms >= ? ${itemFilter("s.item_id", itemIds)}
            ),
            sc AS (
                SELECT r.item_id, ${buildScopeColumns("COUNT(DISTINCT IF(r.cur, r.owner_subject, NULL))", "COUNT(DISTINCT r.owner_subject)", minPlayers, allCurrent = "MIN(r.cur) = 1")}
                FROM r CROSS JOIN pv cv GROUP BY r.item_id
            )
            SELECT r.item_id,
                   SUM(IF(r.kind = 'sell', r.quantity, 0)) AS sold,
                   SUM(r.quantity) AS posted,
                   SUM(IF(r.kind = 'sell' AND r.unit_copper IS NOT NULL, r.quantity * r.unit_copper, 0)) AS sale_total,
                   SUM(IF(r.kind = 'sell' AND r.unit_copper IS NOT NULL, r.quantity, 0)) AS sale_priced,
                   COUNT(*) AS auctions, sc.build_scope, sc.build
            FROM r JOIN sc ON sc.item_id = r.item_id
            WHERE NOT sc.current_only OR r.cur
            GROUP BY r.item_id, r.owner_subject, sc.build_scope, sc.build
            HAVING posted > 0
            """.trimIndent(),
            { rs, _ ->
                PlayerSalesRow(rs.getInt(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6), rs.dataBuild())
            },
            sinceMs,
            *itemIds.orEmpty().toTypedArray(),
        )

    /**
     * Replaces the stats of [itemIds] (all items when null) with [rows]
     * `item_id, sale_rate, avg_sale_price, players, posts, build_scope, build`.
     */
    fun replace(
        gameVersionId: Int,
        itemIds: List<Int>?,
        rows: List<List<Any?>>,
    ) {
        jdbcTemplate.update(
            "DELETE FROM contrib_sale_stat WHERE game_version_id = ? ${itemFilter("item_id", itemIds)}",
            gameVersionId,
            *itemIds.orEmpty().toTypedArray(),
        )
        jdbcTemplate.insertRows(
            "contrib_sale_stat (game_version_id, item_id, sale_rate, avg_sale_price, players, posts, build_scope, build)",
            rows.map { listOf(gameVersionId) + it },
        )
    }

    fun community(
        gameVersionId: Int,
        itemId: Int,
    ): ItemSaleStatsCommunity? =
        jdbcTemplate
            .query(
                "SELECT s.sale_rate, s.avg_sale_price, s.players, s.posts, ${storedScopeSql("s")}, s.build FROM contrib_sale_stat s " +
                    "${currentVersionJoin("$gameVersionId")} WHERE s.game_version_id = ? AND s.item_id = ?",
                { rs, _ ->
                    ItemSaleStatsCommunity(
                        players = rs.getInt("players"),
                        posts = rs.getInt("posts"),
                        saleRate = rs.getDouble("sale_rate").takeUnless { rs.wasNull() },
                        avgSalePrice = rs.getLong("avg_sale_price").takeUnless { rs.wasNull() },
                        dataBuild = rs.dataBuild(),
                    )
                },
                gameVersionId,
                itemId,
            ).firstOrNull()

    fun own(
        subject: String,
        gameVersionId: Int,
        itemId: Int,
    ): ItemSaleStatsOwn? =
        jdbcTemplate
            .query(
                "SELECT * FROM (${ownSalesSql(gameVersionId)}) o WHERE o.item_id = ?",
                { rs, _ ->
                    ItemSaleStatsOwn(
                        posts = rs.getInt("posts"),
                        saleRate = rs.getDouble("sale_rate").takeUnless { rs.wasNull() },
                        avgSalePrice = rs.getLong("avg_sale_price").takeUnless { rs.wasNull() },
                    )
                },
                subject,
                subject,
                itemId,
            ).firstOrNull()

    /** TSM's regional sale rate and average sale price of the item. */
    fun tsm(
        region: String,
        itemId: Int,
    ): Pair<Double, Long?>? =
        jdbcTemplate
            .query(
                "SELECT sale_rate, avg_sale_price FROM tsm_region_metric WHERE region = ? AND subject_type = 'ITEM' AND subject_id = ?",
                { rs, _ -> rs.getDouble(1) to rs.getLong(2).takeUnless { rs.wasNull() } },
                region,
                itemId,
            ).firstOrNull()

    fun preferOwnSaleRates(subject: String): Boolean =
        jdbcTemplate
            .query("SELECT prefer_own_sale_rates FROM addon_setting WHERE owner_subject = ?", { rs, _ -> rs.getBoolean(1) }, subject)
            .firstOrNull() ?: true

    /** The saved World professions; null when never saved. */
    fun worldProfessions(subject: String): List<WorldProfession>? =
        jdbcTemplate
            .query("SELECT world_professions FROM addon_setting WHERE owner_subject = ?", { rs, _ -> rs.getString(1) }, subject)
            .firstOrNull()
            ?.let { saved -> saved.split(',').filter { it.isNotEmpty() }.map(WorldProfession::forValue) }

    /** Saves the settings; null [worldProfessions] keeps the saved ones. */
    fun saveSettings(
        subject: String,
        prefer: Boolean,
        worldProfessions: List<WorldProfession>?,
    ) {
        jdbcTemplate.update(
            "INSERT INTO addon_setting (owner_subject, prefer_own_sale_rates, world_professions) VALUES (?, ?, ?) " +
                "ON DUPLICATE KEY UPDATE prefer_own_sale_rates = VALUES(prefer_own_sale_rates), " +
                "world_professions = COALESCE(VALUES(world_professions), world_professions)",
            subject,
            prefer,
            worldProfessions?.distinct()?.joinToString(",") { it.value },
        )
    }

    private fun itemFilter(
        column: String,
        itemIds: List<Int>?,
    ) = itemIds?.let { ids -> "AND $column IN (${ids.joinToString(",") { "?" }})" }.orEmpty()
}
