package net.jonasmf.auctionengine.integration.blizzard

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.testsupport.BlizzardApiCallSupport.Companion.buildWebClient
import net.jonasmf.auctionengine.testsupport.BlizzardApiCallSupport.Companion.createSupport
import net.jonasmf.auctionengine.testsupport.BlizzardApiCallSupport.Companion.okJson
import net.jonasmf.auctionengine.testsupport.loadFixture
import org.junit.jupiter.api.Test
import java.net.URI
import kotlin.test.assertEquals

class BlizzardMediaApiClientTest {
    private val requested = mutableListOf<URI>()
    private val client =
        BlizzardMediaApiClient(
            createSupport(
                buildWebClient { request ->
                    requested += request.url()
                    val fixture = request.url().path.substringAfter("/data/wow/").removePrefix("media/")
                    okJson(loadFixture(this, "/blizzard/$fixture-response.json"))
                },
            ),
        )

    @Test
    fun `reads a creature's display ids and the display's zoom portrait in the version's static namespace`() {
        val displayIds = client.getCreatureDisplayIds(3100, Region.Europe, GameVersion.FOREVER)
        val media = client.getMedia("creature-display", 381, Region.Europe, gameVersion = GameVersion.FOREVER)

        assertEquals(listOf(381, 382), displayIds)
        assertEquals(
            listOf("zoom" to "https://render.worldofwarcraft.com/eu/npcs/zoom/creature-display-381.jpg"),
            media.assets.map { it.key to it.value },
        )
        assertEquals(
            listOf("/data/wow/creature/3100", "/data/wow/media/creature-display/381"),
            requested.map { it.path },
        )
        assertEquals(listOf("namespace=static-forever-eu"), requested.map { it.query }.distinct())
    }
}
