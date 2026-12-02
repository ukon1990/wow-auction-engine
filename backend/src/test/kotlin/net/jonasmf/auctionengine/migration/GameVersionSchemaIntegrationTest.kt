package net.jonasmf.auctionengine.migration

import net.jonasmf.auctionengine.config.IntegrationTestBase
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate

class GameVersionSchemaIntegrationTest : IntegrationTestBase() {
    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    @Test
    fun `item 2589 and recipe 2359 can exist for retail and forever`() {
        listOf(1, 2).forEach { gameVersionId ->
            jdbcTemplate.update(
                """
                INSERT INTO item (id, game_version_id, is_equippable, is_stackable, level, max_count,
                    purchase_price, purchase_quantity, required_level, sell_price)
                VALUES (2589, ?, 0, 1, ?, 0, 0, 1, 0, 0)
                """.trimIndent(),
                gameVersionId,
                gameVersionId * 5,
            )
            jdbcTemplate.update(
                "INSERT INTO recipe (id, game_version_id, crafted_item_id) VALUES (2359, ?, 2996)",
                gameVersionId,
            )
            jdbcTemplate.update(
                "INSERT INTO recipe_reagent (recipe_id, game_version_id, item_id, quantity) VALUES (2359, ?, 2589, ?)",
                gameVersionId,
                gameVersionId * 2,
            )
        }

        assertEquals(
            mapOf(1 to 5, 2 to 10),
            rows("SELECT game_version_id AS gv, level AS v FROM v_item WHERE id = 2589"),
        )
        assertEquals(
            mapOf(1 to 2, 2 to 4),
            rows("SELECT game_version_id AS gv, quantity AS v FROM v_recipe_reagent WHERE recipe_id = 2359"),
        )
        assertEquals(
            mapOf(1 to 2996, 2 to 2996),
            rows("SELECT game_version_id AS gv, crafted_item_id AS v FROM v_recipe_crafted_output WHERE recipe_id = 2359"),
        )
    }

    private fun rows(sql: String): Map<Int, Int> =
        jdbcTemplate.query(sql) { rs, _ -> rs.getInt("gv") to rs.getInt("v") }.toMap()
}
