package net.jonasmf.auctionengine.gamedata.wowhead

import com.sun.net.httpserver.HttpServer
import net.jonasmf.auctionengine.gamedata.ContributionMvcTest
import net.jonasmf.auctionengine.gamedata.contribution
import net.jonasmf.auctionengine.schedules.BackgroundWorkLauncher
import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import java.net.InetSocketAddress
import java.time.Clock
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

private const val ZONE = 10
private const val NAMED = 7
private const val MOB = 8
private const val MISS = 9
private const val MONASTERY = 189

class WowheadNpcLookupIntegrationTest : ContributionMvcTest() {
    @Autowired
    private lateinit var backgroundWorkLauncher: BackgroundWorkLauncher

    private val requested = CopyOnWriteArrayList<Int>()
    @Volatile
    private var rateLimited = false
    private lateinit var wowhead: HttpServer
    private lateinit var lookup: WowheadNpcLookup

    /** Wowhead knows [MOB], not [MISS]. */
    @BeforeEach
    fun startWowhead() {
        wowhead = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        wowhead.createContext("/tooltip/npc/") { exchange ->
            val id = exchange.requestURI.path.substringAfterLast('/').toInt()
            requested += id
            val (status, body) =
                when {
                    rateLimited -> 429.also { exchange.responseHeaders.add("Retry-After", "0") } to ""
                    id == MOB -> 200 to wowheadTooltip("Frozen Soul", "Level 37 - 38 Undead (Elite)")
                    else -> 404 to """{"error":"ID is out of range"}"""
                }
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        wowhead.start()
        val client = WowheadNpcClient("http://localhost:${wowhead.address.port}")
        lookup = WowheadNpcLookup(client, jdbcTemplate, backgroundWorkLauncher, Clock.systemUTC(), true, 200, Duration.ZERO, Duration.ofDays(30))
    }

    @AfterEach
    fun stopWowhead() = wowhead.stop(0)

    @Test
    fun `nameless NPCs get Wowhead's name and facts in places, dungeons, pages and search, contributed names win`() {
        upload(dungeonAndZone())

        assertThat(lookup.lookUp()).isEqualTo(1)
        jdbcTemplate.update(
            "INSERT INTO wowhead_npc (game_version_id, npc_id, locale, name, fetched_at) VALUES (1, ?, 'en', 'Wowhead Imp', NOW())",
            NAMED,
        )

        assertThat(requested).containsExactly(MOB, MISS)
        mvcGet("/api/world/retail/zones/$ZONE/places", actor = null)
            .andExpect(jsonPath("$.places[?(@.refId == $MOB)].name", contains("Frozen Soul")))
            .andExpect(jsonPath("$.places[?(@.refId == $NAMED)].name", contains("Imp")))
        mvcGet("/api/world/retail/dungeons/$MONASTERY", actor = null)
            .andExpect(jsonPath("$.mobs[*].name", containsInAnyOrder("Frozen Soul", "Imp", null)))
        mvcGet("/api/world/retail/npc/$MOB", actor = null)
            .andExpect(jsonPath("$.name").value("Frozen Soul"))
            .andExpect(jsonPath("$.facts.levelMin").value(37))
            .andExpect(jsonPath("$.facts.levelMax").value(38))
            .andExpect(jsonPath("$.facts.classification").value("elite"))
        mvcGet("/api/world/retail/npc/$MISS", actor = null).andExpect(jsonPath("$.name").value(nullValue()))
        mvcGet("/api/world/retail/search?q=frozen", actor = null).andExpect(jsonPath("$.npcs[*].npcId", contains(MOB)))
    }

    @Test
    fun `names are looked up once and misses only again after 30 days`() {
        upload(dungeonAndZone())
        lookup.lookUp()
        requested.clear()

        lookup.lookUp()
        assertThat(requested).isEmpty()

        jdbcTemplate.update("UPDATE wowhead_npc SET fetched_at = fetched_at - INTERVAL 31 DAY")
        lookup.lookUp()
        assertThat(requested).containsExactly(MISS)
    }

    @Test
    fun `no requests while another backend holds the lookup lock`() {
        upload(dungeonAndZone())
        jdbcTemplate.dataSource!!.connection.use { other ->
            other.createStatement().use { it.execute("SELECT GET_LOCK('wowhead-npc-lookup', 0)") }

            assertThat(lookup.lookUp()).isZero()
            other.createStatement().use { it.execute("SELECT RELEASE_LOCK('wowhead-npc-lookup')") }
        }

        assertThat(requested).isEmpty()
    }

    @Test
    fun `a 429 is retried once after Retry-After and then ends the run`() {
        upload(dungeonAndZone())
        rateLimited = true

        assertThat(lookup.lookUp()).isZero()

        assertThat(requested).containsExactly(MOB, MOB)
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM wowhead_npc", Int::class.java)).isZero()
    }

    /** Three NPCs in the zone and the Monastery: [NAMED] with its contributed name, [MOB] and [MISS] without. */
    private fun dungeonAndZone() =
        contribution(
            "npcs" to
                listOf(NAMED, MOB, MISS).map { id ->
                    mapOf("npcId" to id, "places" to listOf(mapOf("mapId" to ZONE, "x" to 0.5, "y" to 0.5))) +
                        if (id == NAMED) mapOf("name" to "Imp") else emptyMap()
                },
            "dungeons" to
                listOf(
                    mapOf(
                        "epoch" to 1, "instanceId" to MONASTERY, "runs" to 1,
                        "npcs" to listOf(NAMED, MOB, MISS).map { mapOf("npcId" to it, "seen" to 1, "looted" to 0) },
                    ),
                ),
            "instances" to listOf(mapOf("instanceId" to MONASTERY, "name" to "Scarlet Monastery")),
        )
}
