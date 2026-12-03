package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.gamedata.map.FakeGameFiles
import net.jonasmf.auctionengine.gamedata.map.GameFiles
import net.jonasmf.auctionengine.gamedata.map.MINIMAP_TILE
import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers.contains
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch

/** The fake game files' cosmic map (946), continent (1), its zone (10) and the zone's cave (11, map art). */
private const val COSMIC = 946
private const val CONTINENT = 1
private const val ZONE = 10
private const val CAVE = 11

/** A new context per test: a new fake game build, so pictures, tiles and their caches from other tests are not seen. */
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class GameMapControllerIntegrationTest : ContributionMvcTest() {
    @Autowired
    private lateinit var gameFiles: GameFiles

    private val files get() = gameFiles as FakeGameFiles

    @Test
    fun `anyone lists maps with their parents`() {
        mvcGet("/api/maps/retail?ids=$ZONE", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[*].id", contains(ZONE, CONTINENT, COSMIC)))
    }

    @Test
    fun `a picture and its tiles are built in the background, then served from storage`() {
        val gate = CountDownLatch(1).also { files.gate = it }
        try {
            upload(placeOn(ZONE))

            mvcGet(picture(ZONE), actor = null)
                .andExpect(status().isServiceUnavailable)
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "60"))
            mvcGet(tile(ZONE, "0/0/0"), actor = null)
                .andExpect(status().isServiceUnavailable)
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "60"))
        } finally {
            gate.countDown()
            files.gate = null
        }

        awaitPicture(picture(ZONE))
            .andExpect(content().contentType(MediaType.IMAGE_JPEG))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=86400, public"))
        // The import queued the continent too, which reads the same minimap tile.
        awaitPicture(picture(CONTINENT))
        val fetched = files.fetched.count { it == MINIMAP_TILE }
        mvcGet(picture(ZONE), actor = null).andExpect(status().isOk)
        assertThat(files.fetched.count { it == MINIMAP_TILE }).isEqualTo(fetched)
        mvcGet(tile(ZONE, "0/0/0"), actor = null)
            .andExpect(status().isOk)
            .andExpect(content().contentType(MediaType.IMAGE_PNG))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=86400, public"))
        mvcGet(tile(ZONE, "0/1/0"), actor = null).andExpect(status().isNotFound)
        mvcGet("/api/maps/retail?ids=$ZONE", actor = null)
            .andExpect(jsonPath("$[0].picture.width").value(4))
            .andExpect(jsonPath("$[0].picture.maxZoom").value(0))
            .andExpect(jsonPath("$[0].picture.tileSize").value(256))
            .andExpect(jsonPath("$[0].picture.build").isNotEmpty)
    }

    @Test
    fun `the parents of a map with places get pictures too`() {
        upload(placeOn(CAVE))

        awaitPicture(picture(CONTINENT)).andExpect(content().contentType(MediaType.IMAGE_JPEG))
    }

    @Test
    fun `maps without contributed places or without a picture are not found`() {
        // Places on the continent only (the zone is left to the background build test).
        upload(placeOn(CONTINENT))

        mvcGet(picture(CAVE), actor = null).andExpect(status().isNotFound)
        mvcGet(picture(12), actor = null).andExpect(status().isNotFound)
        mvcGet(picture(999), actor = null).andExpect(status().isNotFound)
        mvcGet(tile(CAVE, "0/0/0"), actor = null).andExpect(status().isNotFound)
    }

    @Test
    fun `unsupported game versions are rejected`() {
        mvcGet("/api/maps/classic/$ZONE/picture", actor = null).andExpect(status().isBadRequest)
        mvcGet("/api/maps/classic/$ZONE/tiles/0/0/0", actor = null).andExpect(status().isBadRequest)
    }

    private fun picture(uiMapId: Int) = "/api/maps/retail/$uiMapId/picture"

    /** [zxy] like `0/1/2`: zoom, column, row. */
    private fun tile(
        uiMapId: Int,
        zxy: String,
    ) = "/api/maps/retail/$uiMapId/tiles/$zxy"

    private fun placeOn(mapId: Int) =
        contribution("npcs" to listOf(mapOf("npcId" to 7, "places" to listOf(mapOf("mapId" to mapId, "x" to 0.5, "y" to 0.5)))))

    /** Asks until the background build is done (it takes milliseconds with fake files). */
    private fun awaitPicture(path: String): ResultActions {
        val deadline = Instant.now().plus(Duration.ofSeconds(10))
        while (true) {
            val result = mvcGet(path, actor = null)
            val status = result.andReturn().response.status
            if (status == 200 || Instant.now().isAfter(deadline)) return result.andExpect(status().isOk)
            Thread.sleep(50)
        }
    }

}
