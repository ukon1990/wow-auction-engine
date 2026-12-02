package net.jonasmf.auctionengine.admin.recipe

import net.jonasmf.auctionengine.config.IntegrationTestBase
import net.jonasmf.auctionengine.constant.GameVersion.RETAIL
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate

class AdminRecipeRepositoryIntegrationTest : IntegrationTestBase() {
    @Autowired
    private lateinit var repository: AdminRecipeRepository

    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Test
    fun `ignores Forever recipes with the same id`() {
        jdbcTemplate.update(
            "INSERT INTO recipe (id, game_version_id, is_override) VALUES (7001, 1, FALSE), (7001, 2, TRUE)",
        )

        val result = repository.searchRecipes(RETAIL, "7001", null, null, null, null, null, null, null, 1, 20, "en_us")

        assertThat(result.recipes.single().hasOverride).isFalse()
        assertThat(repository.findRecipeRows(RETAIL, 7001, "en_us")?.override).isNull()
        assertThat(repository.deleteOverride(RETAIL, 7001)).isFalse()
    }
}
