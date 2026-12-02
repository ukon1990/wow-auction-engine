package net.jonasmf.auctionengine.auction.snapshot

import net.jonasmf.auctionengine.config.IntegrationTestBase
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.realm.ConnectedRealmService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import kotlin.math.abs

class ForeverAuctionHouseSyncTest : IntegrationTestBase() {
    @Autowired
    lateinit var connectedRealmService: ConnectedRealmService

    @Autowired
    lateinit var blizzardAuctionService: BlizzardAuctionService

    @Autowired
    lateinit var auctionHouseService: AuctionHouseService

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    // Europe (region row 2), Normal – Alliance (ah 111).
    private val houseId = ForeverHouses.connectedId(2, 111)

    @Test
    fun `discovers a house and a commodity house per listed Forever house idempotently`() {
        repeat(2) { connectedRealmService.updateRealms() }

        // Fixture rulesets 1, 2, 3 and 15 have 12 houses; hardcore (ruleset 4) is not listed.
        val ids = ids("SELECT connected_id FROM auction_house WHERE game_version_id = 2")
        assertEquals(24, ids.size)
        assertTrue(houseId in ids && -houseId in ids)
        assertTrue(ForeverHouses.connectedId(2, 112) !in ids)
        assertEquals(ids.toSet(), ids("SELECT id FROM connected_realm WHERE game_version_id = 2").toSet())
        assertEquals(ids.toSet(), ids("SELECT id FROM realm WHERE game_version_id = 2").toSet())
        assertEquals(
            "forever-normal-alliance",
            jdbcTemplate.queryForObject("SELECT slug FROM realm WHERE id = ?", String::class.java, houseId),
        )
    }

    @Test
    fun `a Forever house and its commodity house end up in auctions, prices and hourly stats`() {
        connectedRealmService.updateRealms()
        val ready = auctionHouseService.getReadyForUpdate(Region.Europe, GameVersion.FOREVER)
        assertTrue(auctionHouseService.getReadyForUpdate(Region.Europe, gameVersion = GameVersion.RETAIL).none { it.gameVersion == GameVersion.FOREVER })

        blizzardAuctionService.updateAuctionHouses(Region.Europe, ready.filter { abs(it.connectedId) == houseId })

        listOf(houseId, -houseId).forEach { id ->
            assertTrue(count("SELECT COUNT(*) FROM auction WHERE connected_realm_id = ?", id) > 0)
            assertTrue(
                count(
                    "SELECT COUNT(*) FROM auction_price p JOIN auction a ON a.id = p.auction_id WHERE a.connected_realm_id = ?",
                    id,
                ) > 0,
            )
            assertTrue(count("SELECT COUNT(*) FROM auction_stats_hourly WHERE connected_realm_id = ?", id) > 0)
        }
    }

    private fun ids(sql: String): List<Int> = jdbcTemplate.queryForList(sql, Int::class.java).filterNotNull()

    private fun count(
        sql: String,
        id: Int,
    ): Int = jdbcTemplate.queryForObject(sql, Int::class.java, id)!!
}
