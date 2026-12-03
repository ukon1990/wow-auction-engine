package net.jonasmf.auctionengine.media

import io.mockk.every
import io.mockk.mockk
import net.jonasmf.auctionengine.config.BlizzardApiProperties
import net.jonasmf.auctionengine.config.IntegrationTestBase
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.item.repository.ItemJdbcRepository
import net.jonasmf.auctionengine.media.repository.BlizzardMediaFetchFailureRepository
import net.jonasmf.auctionengine.media.repository.NpcPortraitRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Clock

private const val FOREVER_ITEM_HREF = "https://eu.api.blizzard.com/data/wow/media/item/2589?namespace=static-forever-eu"
private const val FOREVER_RECIPE_HREF = "https://eu.api.blizzard.com/data/wow/media/recipe/2359?namespace=static-forever-eu"
private const val FOREVER_ICON = "https://bucket/media/forever/item/2589.jpg"

class BlizzardMediaBackfillServiceIntegrationTest : IntegrationTestBase() {
    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    lateinit var properties: BlizzardApiProperties

    @Autowired
    lateinit var itemJdbcRepository: ItemJdbcRepository

    @Autowired
    lateinit var failureRepository: BlizzardMediaFetchFailureRepository

    @Autowired
    lateinit var portraitRepository: NpcPortraitRepository

    @Test
    fun `repairs forever icons and records forever failures under the forever game version`() {
        insertItem(GameVersion.RETAIL, "https://bucket/media/item/2589.jpg")
        insertItem(GameVersion.FOREVER, FOREVER_ITEM_HREF)
        jdbcTemplate.update(
            "INSERT INTO recipe (id, game_version_id, crafted_item_id, media_url) VALUES (2359, ?, 2589, ?)",
            GameVersion.FOREVER.id,
            FOREVER_RECIPE_HREF,
        )
        val mediaService = mockk<BlizzardMediaService>()
        every {
            mediaService.resolve(Region.Europe, BlizzardMediaType.ITEM, 2589, GameVersion.FOREVER, FOREVER_ITEM_HREF, 2589)
        } returns ResolvedBlizzardMedia(FOREVER_ICON, FOREVER_ITEM_HREF)
        every {
            mediaService.resolve(Region.Europe, BlizzardMediaType.RECIPE, 2359, GameVersion.FOREVER, FOREVER_RECIPE_HREF, 2359)
        } returns null

        val result = backfillService(mediaService).backfillRegion(Region.Europe)

        assertEquals(1, result.itemUpdates)
        assertEquals(0, result.recipeUpdates)
        assertEquals(
            mapOf(GameVersion.RETAIL.id to "https://bucket/media/item/2589.jpg", GameVersion.FOREVER.id to FOREVER_ICON),
            jdbcTemplate
                .query("SELECT game_version_id, media_url FROM item WHERE id = 2589") { rs, _ ->
                    rs.getInt("game_version_id") to rs.getString("media_url")
                }.toMap(),
        )
        assertEquals(
            listOf("RECIPE" to GameVersion.FOREVER.id),
            jdbcTemplate.query("SELECT entity_kind, game_version_id FROM blizzard_media_fetch_failure") { rs, _ ->
                rs.getString("entity_kind") to rs.getInt("game_version_id")
            },
        )
    }

    private fun insertItem(
        gameVersion: GameVersion,
        mediaUrl: String,
    ) {
        jdbcTemplate.update(
            """
            INSERT INTO item (id, game_version_id, is_equippable, is_stackable, level, max_count,
                purchase_price, purchase_quantity, required_level, sell_price, media_url)
            VALUES (2589, ?, 0, 1, 5, 0, 0, 1, 0, 0, ?)
            """.trimIndent(),
            gameVersion.id,
            mediaUrl,
        )
    }

    private fun backfillService(mediaService: BlizzardMediaService) =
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
