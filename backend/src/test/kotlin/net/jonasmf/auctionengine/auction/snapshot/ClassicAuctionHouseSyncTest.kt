package net.jonasmf.auctionengine.auction.snapshot

import net.jonasmf.auctionengine.config.IntegrationTestBase
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.realm.ConnectedRealmService
import net.jonasmf.auctionengine.realm.repository.RealmCatalogJdbcRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate

class ClassicAuctionHouseSyncTest : IntegrationTestBase() {
    @Autowired
    lateinit var connectedRealmService: ConnectedRealmService

    @Autowired
    lateinit var blizzardAuctionService: BlizzardAuctionService

    @Autowired
    lateinit var auctionHouseService: AuctionHouseService

    @Autowired
    lateinit var realmCatalogJdbcRepository: RealmCatalogJdbcRepository

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    // Fixture connected realm 4440 (Everlook and Ook Ook, EU) in dynamic-classic.
    private val connectedId = 4440
    private val commodityId = CommodityRealms.idFor(Region.Europe, GameVersion.CLASSIC)

    @Test
    fun `syncs MoP Classic realms with prefixed slugs next to a Classic commodity house`() {
        repeat(2) { connectedRealmService.updateRealms() }

        assertEquals(
            listOf("classic-everlook", "classic-ook-ook"),
            jdbcTemplate.queryForList(
                "SELECT slug FROM realm WHERE game_version_id = 3 AND id > 0 ORDER BY slug",
                String::class.java,
            ),
        )
        assertEquals(3, queryInt("SELECT game_version_id FROM connected_realm WHERE id = ?", connectedId))
        assertEquals(3, queryInt("SELECT game_version_id FROM auction_house WHERE connected_id = ?", commodityId))

        val detail = requireNotNull(realmCatalogJdbcRepository.findRealmDetailRow(Region.Europe, "classic-everlook"))
        assertEquals(connectedId, detail.connectedRealmId)
        assertEquals(commodityId, detail.commodityConnectedRealmId)
    }

    @Test
    fun `a MoP Classic house stores auctions and its empty commodity house still updates`() {
        connectedRealmService.updateRealms()
        val ready = auctionHouseService.getReadyForUpdate(Region.Europe, GameVersion.CLASSIC)
        assertEquals(setOf(connectedId, commodityId), ready.map { it.connectedId }.toSet())

        blizzardAuctionService.updateAuctionHouses(Region.Europe, ready)

        assertEquals(3, queryInt("SELECT COUNT(*) FROM auction WHERE connected_realm_id = ?", connectedId))
        assertTrue(queryInt("SELECT COUNT(*) FROM auction_stats_hourly WHERE connected_realm_id = ?", connectedId) > 0)
        assertEquals(0, queryInt("SELECT COUNT(*) FROM auction WHERE connected_realm_id = ?", commodityId))
        assertEquals(
            1,
            queryInt("SELECT COUNT(*) FROM auction_house WHERE connected_id = ? AND last_modified > '1970-01-02'", commodityId),
        )
    }

    private fun queryInt(
        sql: String,
        id: Int,
    ): Int = jdbcTemplate.queryForObject(sql, Int::class.java, id)!!
}
