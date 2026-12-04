package net.jonasmf.auctionengine.realm.repository

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.auction.snapshot.CommodityRealms
import org.springframework.cache.annotation.Cacheable
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import net.jonasmf.auctionengine.constant.Locale as WowLocale

data class RealmCatalogRow(
    val connectedRealmId: Int,
    val gameVersionId: Int,
    val regionId: Int,
    val name: String,
    val category: String,
    val slug: String,
    val locale: String,
    val timezone: String,
    /** False for MoP Classic realms Blizzard still lists but whose house had almost no auctions lately. */
    val active: Boolean = true,
)

/**
 * A MoP Classic house is inactive once fetched but without an update of at least this many auctions in the last two
 * days. Blizzard still lists the pre-merge realms; their dumps are empty or nearly so (empty ones write no history).
 */
const val INACTIVE_CLASSIC_AUCTION_THRESHOLD = 50

private val ACTIVE_SQL =
    """
    (cr.game_version_id <> ${GameVersion.CLASSIC.id} OR ah.last_modified IS NULL OR EXISTS (
        SELECT 1
        FROM connected_realm_update_history h
        WHERE h.connected_realm_id = cr.id
          AND h.update_timestamp > NOW() - INTERVAL 2 DAY
          AND h.auction_count >= $INACTIVE_CLASSIC_AUCTION_THRESHOLD
    ))
    """.trimIndent()

data class RealmDetailRow(
    val connectedRealmId: Int,
    val gameVersionId: Int,
    val regionId: Int,
    val name: String,
    val category: String,
    val slug: String,
    val locale: String,
    val timezone: String,
    val lastDailyPriceUpdate: Instant?,
    val lastModified: Instant?,
    val nextUpdate: Instant?,
    val commodityConnectedRealmId: Int,
    val commodityLastDailyPriceUpdate: Instant?,
    val commodityLastModified: Instant?,
    val commodityNextUpdate: Instant?,
    val active: Boolean = true,
)

@Repository
class RealmCatalogJdbcRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    @Cacheable(cacheNames = ["realmCatalog"])
    fun findRealmCatalogRows(): List<RealmCatalogRow> =
        jdbcTemplate.query(
            """
            SELECT
                cr.id AS connectedRealmId,
                r.game_version_id AS gameVersionId,
                r.region_id AS regionId,
                r.name,
                r.category,
                r.slug,
                r.locale,
                r.timezone,
                $ACTIVE_SQL AS active
            FROM connected_realm cr
            JOIN auction_house ah ON ah.id = cr.auction_house_id
            JOIN connected_realm_realms crr ON crr.connected_realm_id = cr.id
            JOIN realm r ON r.id = crr.realms_id
            WHERE cr.id >= 0
            ORDER BY r.region_id, r.name
            """.trimIndent(),
            { rs, rowNum -> mapRealmCatalogRow(rs, rowNum) },
        )

    fun findRealmDetailRow(
        region: Region,
        slug: String,
    ): RealmDetailRow? {
        val commodityId = CommodityRealms.idFor(region)
        val classicCommodityId = CommodityRealms.idFor(region, GameVersion.CLASSIC)
        return jdbcTemplate
            .query(
                """
                SELECT
                    cr.id AS connectedRealmId,
                    r.game_version_id AS gameVersionId,
                    r.region_id AS regionId,
                    r.name,
                    r.category,
                    r.slug,
                    r.locale,
                    r.timezone,
                    ah.last_daily_price_update AS lastDailyPriceUpdate,
                    ah.last_modified AS lastModified,
                    ah.next_update AS nextUpdate,
                    commodity_cr.id AS commodityConnectedRealmId,
                    commodity_ah.last_daily_price_update AS commodityLastDailyPriceUpdate,
                    commodity_ah.last_modified AS commodityLastModified,
                    commodity_ah.next_update AS commodityNextUpdate,
                    $ACTIVE_SQL AS active
                FROM realm r
                JOIN connected_realm_realms crr ON crr.realms_id = r.id
                JOIN connected_realm cr ON cr.id = crr.connected_realm_id
                JOIN auction_house ah ON ah.id = cr.auction_house_id
                -- Retail and MoP Classic share a regional commodity house; each Forever house has its own (negative id).
                JOIN connected_realm commodity_cr ON commodity_cr.id = CASE r.game_version_id
                    WHEN ${GameVersion.RETAIL.id} THEN ?
                    WHEN ${GameVersion.CLASSIC.id} THEN ?
                    ELSE -cr.id
                END
                JOIN auction_house commodity_ah ON commodity_ah.id = commodity_cr.auction_house_id
                WHERE cr.id >= 0
                  AND r.region_id = ?
                  AND r.slug = ?
                LIMIT 1
                """.trimIndent(),
                { rs, _ -> rs.toRealmDetailRow() },
                commodityId,
                classicCommodityId,
                region.toDbId(),
                slug.lowercase(),
            ).firstOrNull()
    }

    private fun mapRealmCatalogRow(
        rs: ResultSet,
        rowNum: Int,
    ): RealmCatalogRow =
        RealmCatalogRow(
            connectedRealmId = rs.getInt("connectedRealmId"),
            gameVersionId = rs.getInt("gameVersionId"),
            regionId = rs.getInt("regionId"),
            name = rs.getString("name"),
            category = rs.getString("category"),
            slug = rs.getString("slug"),
            locale = rs.getLocaleValue("locale"),
            timezone = rs.getString("timezone"),
            active = rs.getBoolean("active"),
        )

    private fun ResultSet.toRealmDetailRow(): RealmDetailRow =
        RealmDetailRow(
            connectedRealmId = getInt("connectedRealmId"),
            gameVersionId = getInt("gameVersionId"),
            regionId = getInt("regionId"),
            name = getString("name"),
            category = getString("category"),
            slug = getString("slug"),
            locale = getLocaleValue("locale"),
            timezone = getString("timezone"),
            lastDailyPriceUpdate = getInstant("lastDailyPriceUpdate"),
            lastModified = getInstant("lastModified"),
            nextUpdate = getInstant("nextUpdate"),
            commodityConnectedRealmId = getInt("commodityConnectedRealmId"),
            commodityLastDailyPriceUpdate = getInstant("commodityLastDailyPriceUpdate"),
            commodityLastModified = getInstant("commodityLastModified"),
            commodityNextUpdate = getInstant("commodityNextUpdate"),
            active = getBoolean("active"),
        )

    /**
     * `auction_house` stores `DATETIME` without timezone; treat the wall clock as UTC so snapshot
     * hours match `auction_stats_hourly` columns regardless of JVM default zone.
     */
    private fun ResultSet.getInstant(column: String): Instant? {
        val str = getString(column)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val normalized = if ('T' in str) str else str.replace(' ', 'T')
        val ldt = LocalDateTime.parse(normalized)
        return ldt.atOffset(ZoneOffset.UTC).toInstant()
    }

    private fun ResultSet.getLocaleValue(column: String): String = WowLocale.entries[getInt(column)].value

    private fun Region.toDbId(): Int =
        when (this) {
            Region.NorthAmerica -> 1
            Region.Europe -> 2
            Region.Korea -> 3
            Region.Taiwan -> 4
        }
}
