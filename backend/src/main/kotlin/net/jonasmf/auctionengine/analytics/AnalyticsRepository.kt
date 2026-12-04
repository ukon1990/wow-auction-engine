package net.jonasmf.auctionengine.analytics

import net.jonasmf.auctionengine.constant.Region
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.LocalDateTime

/** A row of a ranked breakdown; [value] is an average or p75, depending on the query. */
data class CountRow(
    val key: String,
    val count: Long,
    val visitors: Long,
    val signedIn: Long,
    val value: Double?,
    val lastSeen: LocalDateTime? = null,
)

data class KpiRow(
    val visitors: Long,
    val pageViews: Long,
    val signedInVisitors: Long,
    val averageEngagedMs: Double?,
)

data class SeriesRow(
    val bucket: LocalDateTime,
    val key: String,
    val visitors: Long,
    val pageViews: Long,
)

data class PercentileRow(
    val key: String,
    val count: Long,
    val p75: Double,
)

data class VitalRow(
    val route: String?,
    val name: String,
    val count: Long,
    val good: Long,
    val needsWork: Long,
    val poor: Long,
)

data class ErrorRow(
    val name: String,
    val route: String?,
    val count: Long,
    val visitors: Long,
    val lastSeen: LocalDateTime,
    val lastCorrelationId: String?,
)

/** Bucket granularity of a series; [of] builds a fixed SQL expression over a time column, never user input. */
enum class Bucket {
    MINUTE,
    HOUR,
    DAY,
    ;

    fun of(column: String): String =
        when (this) {
            MINUTE -> "CAST(DATE_FORMAT($column, '%Y-%m-%d %H:%i:00') AS DATETIME)"
            HOUR -> "CAST(DATE_FORMAT($column, '%Y-%m-%d %H:00:00') AS DATETIME)"
            DAY -> "CAST(DATE($column) AS DATETIME)"
        }
}

/** Good and poor thresholds per metric, as Google's Web Vitals define them (page_load is our own). */
private val VITAL_THRESHOLDS =
    mapOf(
        "LCP" to (2_500.0 to 4_000.0),
        "INP" to (200.0 to 500.0),
        "CLS" to (0.1 to 0.25),
        "FCP" to (1_800.0 to 3_000.0),
        "TTFB" to (800.0 to 1_800.0),
        "page_load" to (3_000.0 to 6_000.0),
    )

private val GOOD_SQL = VITAL_THRESHOLDS.entries.joinToString(" ", "CASE name ", " END") { "WHEN '${it.key}' THEN ${it.value.first}" }
private val POOR_SQL = VITAL_THRESHOLDS.entries.joinToString(" ", "CASE name ", " END") { "WHEN '${it.key}' THEN ${it.value.second}" }
/** `region.type` is the [Region] ordinal; its API code is what the browser sends as `wowRegion`. */
private val REGION_CODE = Region.entries.joinToString(" ", "CASE rg.type ", " END") { "WHEN ${it.ordinal} THEN '${it.code}'" }
private const val VISITORS = "COUNT(DISTINCT DATE(occurred_at), visitor_hash)"

@Repository
class AnalyticsRepository(
    private val jdbcTemplate: JdbcTemplate,
    private val jdbcClient: JdbcClient,
    private val excludeAdmins: Boolean = false,
) {
    /** The time range of a report, without admins' own events when [excludeAdmins]. */
    private val window =
        "occurred_at >= :from AND occurred_at < :to" + if (excludeAdmins) " AND role <> 'admin'" else ""

    /** The same queries without events of signed-in admins. */
    fun withoutAdmins() = AnalyticsRepository(jdbcTemplate, jdbcClient, excludeAdmins = true)

    fun insert(rows: List<AnalyticsRow>) {
        if (rows.isEmpty()) return
        jdbcTemplate.batchUpdate(
            """
            INSERT INTO analytics_event (occurred_at, visitor_hash, type, name, route, value, entity_id, role, device,
                browser, os, screen, connection, locale, country, wow_region, realm, game_version, referrer_host,
                referrer_path, referrer_tag, correlation_id)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            rows.map {
                arrayOf<Any?>(
                    it.occurredAt, it.visitorHash, it.type, it.name, it.route, it.value, it.entityId, it.role, it.device,
                    it.browser, it.os, it.screen, it.connection, it.locale, it.country, it.wowRegion, it.realm,
                    it.gameVersion, it.referrerHost, it.referrerPath,
                    it.referrerTag, it.correlationId,
                )
            },
        )
    }

    fun kpis(
        from: LocalDateTime,
        to: LocalDateTime,
    ): KpiRow =
        jdbcClient
            .sql(
                """
                SELECT $VISITORS AS visitors,
                       COALESCE(SUM(type = 'pageview'), 0) AS page_views,
                       COUNT(DISTINCT CASE WHEN role <> 'anonymous' THEN CONCAT(DATE(occurred_at), HEX(visitor_hash)) END)
                           AS signed_in,
                       SUM(CASE WHEN type = 'engagement' THEN value END) / NULLIF(SUM(type = 'pageview'), 0)
                           AS engaged
                FROM analytics_event WHERE $window
                """.trimIndent(),
            ).param("from", from)
            .param("to", to)
            .query { rs, _ -> KpiRow(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.nullableDouble(4)) }
            .single()

    fun errorCount(since: LocalDateTime): Long =
        jdbcClient
            .sql("SELECT COUNT(*) FROM analytics_event WHERE occurred_at >= :since AND type = 'error'")
            .param("since", since)
            .query(Long::class.java)
            .single()

    fun liveVisitors(since: LocalDateTime): Long =
        jdbcClient
            .sql("SELECT COUNT(DISTINCT visitor_hash) FROM analytics_event WHERE occurred_at >= :since")
            .param("since", since)
            .query(Long::class.java)
            .single()

    /** Visitors and page views per bucket; with [keyColumn], one row per bucket and key. */
    fun series(
        from: LocalDateTime,
        to: LocalDateTime,
        bucket: Bucket,
        keyColumn: String? = null,
    ): List<SeriesRow> {
        val key = keyColumn?.let { "COALESCE($it, '')" } ?: "''"
        return jdbcClient
            .sql(
                """
                SELECT ${bucket.of("occurred_at")} AS b, $key AS k, $VISITORS, COALESCE(SUM(type = 'pageview'), 0)
                FROM analytics_event WHERE $window AND type = 'pageview'
                GROUP BY b, k ORDER BY b
                """.trimIndent(),
            ).param("from", from)
            .param("to", to)
            .query { rs, _ -> SeriesRow(rs.getTimestamp(1).toLocalDateTime(), rs.getString(2), rs.getLong(3), rs.getLong(4)) }
            .list()
    }

    /** Ranked counts of [keySql] (a column or fixed expression) for events of [type], most visitors first. */
    fun countBy(
        from: LocalDateTime,
        to: LocalDateTime,
        keySql: String,
        type: String,
        limit: Int,
        extraWhere: String = "",
    ): List<CountRow> =
        jdbcClient
            .sql(
                """
                SELECT COALESCE($keySql, '') AS k, COUNT(*), $VISITORS, COALESCE(SUM(role <> 'anonymous'), 0), AVG(value),
                    MAX(occurred_at)
                FROM analytics_event WHERE $window AND type = :type $extraWhere
                GROUP BY k ORDER BY 3 DESC, 2 DESC LIMIT :limit
                """.trimIndent(),
            ).param("from", from)
            .param("to", to)
            .param("type", type)
            .param("limit", limit)
            .query { rs, _ ->
                CountRow(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.nullableDouble(5), rs.getTimestamp(6)?.toLocalDateTime())
            }
            .list()

    /** The first page view of each visitor and day. */
    fun entryPages(
        from: LocalDateTime,
        to: LocalDateTime,
        limit: Int,
    ): List<CountRow> =
        jdbcClient
            .sql(
                """
                SELECT name, COUNT(*), COUNT(*), COALESCE(SUM(role <> 'anonymous'), 0)
                FROM (SELECT name, role,
                             ROW_NUMBER() OVER (PARTITION BY DATE(occurred_at), visitor_hash ORDER BY occurred_at, id) AS rn
                      FROM analytics_event
                      WHERE $window AND type = 'pageview' AND visitor_hash IS NOT NULL) first_views
                WHERE rn = 1 GROUP BY name ORDER BY 2 DESC LIMIT :limit
                """.trimIndent(),
            ).param("from", from)
            .param("to", to)
            .param("limit", limit)
            .query { rs, _ -> CountRow(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), null) }
            .list()

    /** 75th percentile of `value` per [keySql] for events of [type]. */
    fun p75By(
        from: LocalDateTime,
        to: LocalDateTime,
        keySql: String,
        type: String,
    ): List<PercentileRow> =
        jdbcClient
            .sql(
                """
                SELECT DISTINCT k, COUNT(*) OVER (PARTITION BY k),
                       PERCENTILE_CONT(0.75) WITHIN GROUP (ORDER BY value) OVER (PARTITION BY k)
                FROM (SELECT COALESCE($keySql, '') AS k, value FROM analytics_event
                      WHERE $window AND type = :type AND value IS NOT NULL) v
                """.trimIndent(),
            ).param("from", from)
            .param("to", to)
            .param("type", type)
            .query { rs, _ -> PercentileRow(rs.getString(1), rs.getLong(2), rs.getDouble(3)) }
            .list()

    /** Good, needs-work and poor counts per vital, and per route as well when [byRoute]. */
    fun vitalRatings(
        from: LocalDateTime,
        to: LocalDateTime,
        byRoute: Boolean,
    ): List<VitalRow> {
        val route = if (byRoute) "route" else "NULL"
        return jdbcClient
            .sql(
                """
                SELECT $route AS r, name, COUNT(*),
                       SUM(value <= $GOOD_SQL), SUM(value > $GOOD_SQL AND value <= $POOR_SQL), SUM(value > $POOR_SQL)
                FROM analytics_event WHERE $window AND type = 'vital'
                GROUP BY r, name
                """.trimIndent(),
            ).param("from", from)
            .param("to", to)
            .query { rs, _ ->
                VitalRow(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6))
            }.list()
    }

    fun errors(
        from: LocalDateTime,
        to: LocalDateTime,
        limit: Int,
    ): List<ErrorRow> =
        jdbcClient
            .sql(
                """
                SELECT name, route, COUNT(*), $VISITORS, MAX(occurred_at),
                       SUBSTRING_INDEX(GROUP_CONCAT(correlation_id ORDER BY occurred_at DESC), ',', 1)
                FROM analytics_event WHERE $window AND type = 'error'
                GROUP BY name, route ORDER BY 3 DESC LIMIT :limit
                """.trimIndent(),
            ).param("from", from)
            .param("to", to)
            .param("limit", limit)
            .query { rs, _ ->
                ErrorRow(
                    rs.getString(1),
                    rs.getString(2),
                    rs.getLong(3),
                    rs.getLong(4),
                    rs.getTimestamp(5).toLocalDateTime(),
                    rs.getString(6),
                )
            }.list()

    /** Name, quality and icon of each item by `(id, game version code)`, from the catalogue rows that are not overrides. */
    fun itemNames(ids: Collection<Long>): Map<Pair<Long, String>, ItemLabel> {
        if (ids.isEmpty()) return emptyMap()
        return jdbcClient
            .sql(
                """
                SELECT i.id, gv.code, COALESCE(l.en_gb, l.en_us), q.type, i.media_url
                FROM item i
                    JOIN game_version gv ON gv.id = i.game_version_id
                    LEFT JOIN locale l ON l.id = i.name_id
                    LEFT JOIN item_quality q ON q.internal_id = i.quality_id
                WHERE i.id IN (:ids) AND i.is_override = FALSE
                """.trimIndent(),
            ).param("ids", ids)
            .query { rs, _ ->
                (rs.getLong(1) to rs.getString(2)) to ItemLabel(rs.getString(3), rs.getString(4), rs.getString(5))
            }.list()
            .toMap()
    }

    /** Realm name and its auction house (connected realm id and every realm name on it) by `(region, slug)`. */
    fun realmNames(slugs: Collection<String>): Map<Pair<String, String>, Pair<String, String?>> {
        if (slugs.isEmpty()) return emptyMap()
        return jdbcClient
            .sql(
                """
                SELECT $REGION_CODE, r.slug, r.name, crr.connected_realm_id,
                       (SELECT GROUP_CONCAT(other.name ORDER BY other.name SEPARATOR ', ')
                        FROM connected_realm_realms siblings JOIN realm other ON other.id = siblings.realms_id
                        WHERE siblings.connected_realm_id = crr.connected_realm_id)
                FROM realm r
                    JOIN region rg ON rg.id = r.region_id
                    LEFT JOIN connected_realm_realms crr ON crr.realms_id = r.id
                WHERE r.slug IN (:slugs)
                """.trimIndent(),
            ).param("slugs", slugs)
            .query { rs, _ ->
                val house = rs.getObject(4)?.let { "#$it: ${rs.getString(5)}" }
                (rs.getString(1) to rs.getString(2)) to (rs.getString(3) to house)
            }.list()
            .toMap()
    }

    fun deleteBefore(cutoff: LocalDateTime): Int =
        jdbcClient.sql("DELETE FROM analytics_event WHERE occurred_at < :cutoff").param("cutoff", cutoff).update()
}

internal fun ResultSet.nullableDouble(index: Int): Double? = getDouble(index).takeUnless { wasNull() }

data class ItemLabel(
    val name: String?,
    val quality: String?,
    val iconUrl: String?,
)
