package net.jonasmf.auctionengine.admin.auctionhouse

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.dbo.rds.realm.AuctionHouse
import net.jonasmf.auctionengine.generated.model.UpdateAuctionHouse
import org.apache.coyote.BadRequestException
import org.hibernate.query.SortDirection
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.time.ZoneOffset

@Repository
class AdminAuctionHouseJdbcRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    fun update(
        connedtedRealmId: Int,
        gameVersion: GameVersion,
        auctionHouse: UpdateAuctionHouse,
    ) {
        val setSql = mutableListOf<String>()
        val params = mutableListOf<Any>()

        auctionHouse.nextUpdate?.let {
            setSql += "next_update = ?"
            params += it.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime()

            setSql += "update_attempts = ?"
            params += 0
        }

        auctionHouse.autoUpdate?.let {
            setSql += "auto_update = ?"
            params += it
        }

        if (setSql.isEmpty()) {
            logger.info("At least one field needs to be passed for updating")
            throw BadRequestException("At least one field needs to be passed for updating")
        }

        params.add(connedtedRealmId)

        jdbcTemplate.update(
            """
            UPDATE auction_house
            SET ${setSql.joinToString(", ")}
            WHERE connected_id = ? AND game_version_id = ${gameVersion.id}
            """.trimIndent(),
            *params.toTypedArray(),
        )
    }
}

@Repository
interface AdminAuctionHouseRepository : JpaRepository<AuctionHouse, Int> {
    @Query(
        nativeQuery = true,
        value = "SELECT * FROM auction_house WHERE connected_id = :connectedId AND game_version_id = :gameVersionId",
    )
    fun findByConnectedRealmId(
        connectedId: Int,
        gameVersionId: Int,
    ): AuctionHouse?

    /** Every house of the version with one row per realm, sorted; the service pages whole houses. */
    @Query(
        nativeQuery = true,
        value =
            """
        SELECT
            ah.id AS auction_house_id,
            ah.connected_id AS auction_house_connected_id,
            ah.auto_update AS auction_house_auto_update,
            ah.region AS auction_house_region,

            ah.lowest_delay AS auction_house_lowest_delay,
            ah.avg_delay AS auction_house_avg_delay,
            ah.highest_delay AS auction_house_highest_delay,

            ah.last_auction_price_delete_event AS auction_house_last_auction_price_delete_event,
            ah.last_history_delete_event AS auction_house_last_history_delete_event,
            ah.last_history_delete_event_daily AS auction_house_last_history_delete_event_daily,

            ah.last_modified AS auction_house_last_modified,
            ah.next_update AS auction_house_next_update,

            r.id AS realm_id,
            r.slug AS realm_slug,
            r.name AS realm_name,
            r.locale AS realm_locale,
            r.category AS realm_category,
            r.game_version_id AS realm_game_version_id,
            r.timezone AS realm_timezone
        FROM auction_house ah
            JOIN connected_realm cr ON cr.id = ah.connected_id
            JOIN connected_realm_realms crr ON crr.connected_realm_id = cr.id
            JOIN realm r ON r.id = crr.realms_id
        WHERE ah.game_version_id = :gameVersionId
    """,
    )
    fun findAllWithQuery(
        gameVersionId: Int,
        sort: Sort,
    ): List<AdminAuctionHouseRow>
}
