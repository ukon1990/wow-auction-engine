package net.jonasmf.auctionengine.item

import net.jonasmf.auctionengine.config.IntegrationTestBase
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.profession.ProfessionRecipeSyncService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate

class ForeverCatalogueSyncTest : IntegrationTestBase() {
    @Autowired
    lateinit var professionRecipeSyncService: ProfessionRecipeSyncService

    @Autowired
    lateinit var itemSyncService: ItemSyncService

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    private val catalogueRows =
        listOf("profession" to 197, "skill_tier" to 2948, "recipe" to 2359, "`item`" to 2589, "`item`" to 2996)

    @Test
    fun `Forever catalogue is stored under forever without touching retail rows with the same ids`() {
        listOf(
            "INSERT INTO profession (id, media_url) VALUES (197, 'retail')",
            "INSERT INTO skill_tier (id, profession_id, minimum_skill_level, maximum_skill_level) VALUES (2948, 197, 1, 300)",
            "INSERT INTO recipe (id, crafted_item_id) VALUES (2359, 1)",
            """
            INSERT INTO `item` (id, is_override, is_equippable, is_stackable, level, max_count, purchase_price,
                purchase_quantity, required_level, sell_price) VALUES (2589, FALSE, FALSE, TRUE, 1, 1, 0, 1, 0, 0)
            """.trimIndent(),
        ).forEach(jdbcTemplate::update)
        val retailRows = rows(GameVersion.RETAIL)

        professionRecipeSyncService.syncRegion(Region.Europe, GameVersion.FOREVER)
        itemSyncService.syncRegion(Region.Europe, GameVersion.FOREVER)

        assertEquals(retailRows, rows(GameVersion.RETAIL))
        assertEquals(
            listOf("Tailoring", "Tailoring", "Bolt of Linen Cloth", "Linen Cloth", "Bolt of Linen Cloth"),
            catalogueRows.map { (table, id) -> foreverName(table, id) },
        )
        assertEquals(
            mapOf("crafted_item_id" to 2996, "item_id" to 2589, "quantity" to 2),
            jdbcTemplate.queryForMap(
                """
                SELECT r.crafted_item_id, rr.item_id, rr.quantity
                FROM recipe r JOIN recipe_reagent rr ON rr.recipe_id = r.id AND rr.game_version_id = r.game_version_id
                WHERE r.id = 2359 AND r.game_version_id = 2
                """.trimIndent(),
            ),
        )
        // Retail recipe 2359 crafts item 1; the Forever item sync must not try to fetch it.
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM item_fetch_failure", Int::class.java))
    }

    private fun rows(gameVersion: GameVersion) =
        catalogueRows.map { (table, id) ->
            jdbcTemplate.queryForList("SELECT * FROM $table WHERE id = ? AND game_version_id = ?", id, gameVersion.id)
        }

    private fun foreverName(
        table: String,
        id: Int,
    ): String =
        jdbcTemplate.queryForObject(
            """
            SELECT l.en_us FROM $table t JOIN locale l ON l.id = t.name_id
            WHERE t.id = ? AND t.game_version_id = 2 AND l.source_key = ?
            """.trimIndent(),
            String::class.java,
            id,
            GameVersion.FOREVER.localeKey(id),
        )!!
}
