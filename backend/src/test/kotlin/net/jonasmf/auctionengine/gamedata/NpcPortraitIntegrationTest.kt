package net.jonasmf.auctionengine.gamedata

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.jonasmf.auctionengine.config.BlizzardApiProperties
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.item.repository.ItemJdbcRepository
import net.jonasmf.auctionengine.media.BlizzardMediaBackfillService
import net.jonasmf.auctionengine.media.BlizzardMediaService
import net.jonasmf.auctionengine.media.repository.BlizzardMediaFetchFailureRepository
import net.jonasmf.auctionengine.media.repository.NpcPortraitRepository
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Clock

private const val MAP = 10
private const val WOLF = 8
private const val BEAR = 11
private const val VEIN = 9
private const val WOLF_PORTRAIT = "https://bucket/media/npc/8.jpg"

class NpcPortraitIntegrationTest : ContributionMvcTest() {
    @Autowired
    lateinit var properties: BlizzardApiProperties

    @Autowired
    lateinit var itemJdbcRepository: ItemJdbcRepository

    @Autowired
    lateinit var failureRepository: BlizzardMediaFetchFailureRepository

    @Autowired
    lateinit var portraitRepository: NpcPortraitRepository

    private val place = listOf(mapOf("mapId" to MAP, "x" to 0.5, "y" to 0.5))

    private fun uploadWorld(gameVersion: String = "retail") =
        upload(
            contribution(
                "npcs" to listOf(WOLF to "Wolf", BEAR to "Bear").map { (id, name) -> mapOf("npcId" to id, "name" to name, "places" to place) },
                "objects" to listOf(mapOf("objectId" to VEIN, "name" to "Vein", "places" to place)),
            ),
            gameVersion = gameVersion,
        )

    @Test
    fun `the backfill stores portraits of contributed npcs and schedules retries of failures, per game version`() {
        uploadWorld()
        uploadWorld("forever")
        val mediaService = mockk<BlizzardMediaService>()
        every { mediaService.resolveNpcPortrait(Region.Europe, WOLF, GameVersion.RETAIL) } returns WOLF_PORTRAIT
        every { mediaService.resolveNpcPortrait(Region.Europe, BEAR, GameVersion.RETAIL) } returns null
        every { mediaService.resolveNpcPortrait(Region.Europe, any(), GameVersion.FOREVER) } returns null

        assertEquals(1, backfill(mediaService).backfillRegion(Region.Europe).npcPortraitUpdates)
        // A stored portrait is not fetched again.
        val again = mockk<BlizzardMediaService> { every { resolveNpcPortrait(any(), any(), any()) } returns null }
        backfill(again).backfillRegion(Region.Europe)
        verify(exactly = 0) { again.resolveNpcPortrait(any(), WOLF, GameVersion.RETAIL) }

        assertEquals(mapOf(WOLF to WOLF_PORTRAIT), portraitRepository.urls(GameVersion.RETAIL.id, listOf(WOLF, BEAR)))
        assertEquals(
            setOf(BEAR to GameVersion.RETAIL.id, WOLF to GameVersion.FOREVER.id, BEAR to GameVersion.FOREVER.id),
            jdbcTemplate
                .query(
                    "SELECT entity_id, game_version_id FROM blizzard_media_fetch_failure WHERE entity_kind = 'NPC_PORTRAIT' AND next_retry_at IS NOT NULL",
                ) { rs, _ -> rs.getInt("entity_id") to rs.getInt("game_version_id") }
                .toSet(),
        )
    }

    @Test
    fun `places, the npc page and search show the portrait to anonymous callers, objects have none`() {
        uploadWorld()
        portraitRepository.save(WOLF, GameVersion.RETAIL.id, WOLF_PORTRAIT)

        mvcGet("/api/world/retail/zones/$MAP/places", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.places[?(@.refId == $WOLF)].portraitUrl", contains(WOLF_PORTRAIT)))
            .andExpect(jsonPath("$.places[?(@.refId == $BEAR)].portraitUrl", contains(nullValue())))
            .andExpect(jsonPath("$.places[?(@.refId == $VEIN)].portraitUrl", contains(nullValue())))
        mvcGet("/api/world/retail/npc/$WOLF", actor = null).andExpect(jsonPath("$.portraitUrl").value(WOLF_PORTRAIT))
        mvcGet("/api/world/retail/object/$VEIN", actor = null).andExpect(jsonPath("$.portraitUrl").value(nullValue()))
        mvcGet("/api/world/retail/search?q=wolf", actor = null).andExpect(jsonPath("$.npcs[0].portraitUrl").value(WOLF_PORTRAIT))
        // Portraits are per game version.
        mvcGet("/api/world/forever/zones/$MAP/places", actor = null).andExpect(jsonPath("$.places").isEmpty)
    }

    private fun backfill(mediaService: BlizzardMediaService) =
        BlizzardMediaBackfillService(
            properties = properties,
            jdbcTemplate = jdbcTemplate,
            blizzardMediaService = mediaService,
            itemJdbcRepository = itemJdbcRepository,
            blizzardMediaFetchFailureRepository = failureRepository,
            npcPortraitRepository = portraitRepository,
            clock = Clock.systemUTC(),
            mediaBackfillConcurrency = 1,
            mediaBackfillStartDelayMs = 0,
        )
}
