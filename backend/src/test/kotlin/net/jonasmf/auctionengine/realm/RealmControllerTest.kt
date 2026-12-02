package net.jonasmf.auctionengine.realm

import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses
import net.jonasmf.auctionengine.config.MVCIntegrationTest
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Locale
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.dbo.rds.realm.AuctionHouse
import net.jonasmf.auctionengine.dbo.rds.realm.ConnectedRealm
import net.jonasmf.auctionengine.dbo.rds.realm.Realm
import net.jonasmf.auctionengine.realm.repository.ConnectedRealmRepository
import net.jonasmf.auctionengine.realm.repository.RegionRepository
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.hasItem
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class RealmControllerTest : MVCIntegrationTest() {
    @Autowired
    private lateinit var connectedRealmService: ConnectedRealmService

    @Autowired
    private lateinit var connectedRealmRepository: ConnectedRealmRepository

    @Autowired
    private lateinit var regionRepository: RegionRepository

    @BeforeEach
    fun loadRealms() {
        connectedRealmService.updateRealms()
    }

    @Test
    fun `lists the realm catalog for anonymous callers with server timing`() {
        mvcGet("/api/realms", actor = null)
            .andExpect(status().isOk)
            .andExpect(header().string("Server-Timing", containsString("total")))
            .andExpect(jsonPath("$[*].slug", hasItem("garona")))
    }

    @Test
    fun `returns realm detail with its auction house`() {
        mvcGet("/api/realms/eu/garona", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.realm.slug").value("garona"))
            .andExpect(jsonPath("$.realm.gameVersion").value("retail"))
            .andExpect(jsonPath("$.realm.ruleset").doesNotExist())
            .andExpect(jsonPath("$.auctionHouse.connectedRealmId").value(509))
    }

    @Test
    fun `returns 404 for an unknown realm or region`() {
        mvcGet("/api/realms/eu/ghost", actor = null).andExpect(status().isNotFound)
        mvcGet("/api/realms/zz/garona", actor = null).andExpect(status().isNotFound)
    }

    @Test
    fun `returns forever houses with ruleset, faction and their own commodity house`() {
        val id = ForeverHouses.connectedId(regionDbId = 2, ahId = 111)
        saveForeverRealm(id, "forever-normal-alliance")
        saveForeverRealm(-id, "forever-normal-alliance-commodity")

        mvcGet("/api/realms/eu/forever-normal-alliance", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.realm.gameVersion").value("forever"))
            .andExpect(jsonPath("$.realm.ruleset").value("normal"))
            .andExpect(jsonPath("$.realm.faction").value("alliance"))
            .andExpect(jsonPath("$.auctionHouse.connectedRealmId").value(id))
            .andExpect(jsonPath("$.commodity.connectedRealmId").value(-id))
        mvcGet("/api/realms/eu/forever-normal-alliance-commodity", actor = null).andExpect(status().isNotFound)
    }

    private fun saveForeverRealm(
        id: Int,
        slug: String,
    ) {
        connectedRealmRepository.save(
            ConnectedRealm(
                id = id,
                auctionHouse = AuctionHouse(connectedId = id, region = Region.Europe, gameVersion = GameVersion.FOREVER),
                realms =
                    mutableListOf(
                        Realm(
                            id = id,
                            region = regionRepository.findById(2).orElseThrow(),
                            name = slug,
                            category = "Forever",
                            locale = Locale.EN_GB,
                            timezone = "UTC",
                            gameVersion = GameVersion.FOREVER,
                            slug = slug,
                        ),
                    ),
                gameVersion = GameVersion.FOREVER,
            ),
        )
    }
}
