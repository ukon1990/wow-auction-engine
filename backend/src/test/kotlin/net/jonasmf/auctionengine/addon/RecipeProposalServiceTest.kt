package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.config.MVCIntegrationTest
import net.jonasmf.auctionengine.generated.model.RecipeProposal.DiffersIn
import net.jonasmf.auctionengine.generated.model.RecipeProposalDetailFieldsInner
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.web.server.ResponseStatusException

private const val RECIPE = 500

class RecipeProposalServiceTest : MVCIntegrationTest() {
    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    private lateinit var service: RecipeProposalService

    private val imports = "/api/profile/addon-imports"

    @Test
    fun `only admins reach the proposal endpoints`() {
        catalogue()
        upload(recipe(skill = 60, reagents = mapOf(200 to 3)))
        val proposals = "/api/admin/recipe-proposals"

        mvcGet("$proposals?gameVersion=retail", actor = null).andExpect(status().isUnauthorized)
        mvcGet("$proposals?gameVersion=retail").andExpect(status().isForbidden)
        mvcPost("$proposals/retail/$RECIPE/apply").andExpect(status().isForbidden)
        mvcGet("$proposals?gameVersion=retail", admin).andExpect(status().isOk)
        mvcGet("$proposals/retail/$RECIPE", admin).andExpect(status().isOk)
        mvcPost("$proposals/retail/$RECIPE/dismiss", actor = admin).andExpect(status().isNoContent)
        mvcGet("$proposals/retail/$RECIPE", admin).andExpect(status().isNotFound)
    }

    @Test
    fun `a proposal shows the differences field by field`() {
        catalogue()
        upload(recipe(skill = 60, reagents = mapOf(200 to 5, 201 to 1)))

        val proposal = service.list("retail").single()
        assertThat(proposal.differsIn).containsExactly(DiffersIn.SKILL, DiffersIn.REAGENTS)
        assertThat(proposal.name).isEqualTo("Copper Bar")
        assertThat(service.detail("retail", RECIPE).fields).containsExactly(
            RecipeProposalDetailFieldsInner(field = "skill", catalogue = "50", reported = "60", players = 1),
            RecipeProposalDetailFieldsInner(field = "reagent 200", catalogue = "3", reported = "5", players = 1),
            RecipeProposalDetailFieldsInner(field = "reagent 201", catalogue = null, reported = "1", players = 1),
        )
    }

    @Test
    fun `optional reagent slots are not compared`() {
        catalogue()
        val optional = mapOf("slotIndex" to 2, "slotType" to "MODIFYING", "quantity" to 1, "reagents" to listOf(mapOf("itemId" to 300, "quantity" to 1)))
        val recipe = recipe()
        upload(recipe + ("reagentSlots" to (recipe["reagentSlots"] as List<*>).map { it as Map<*, *> + ("slotType" to "BASIC") } + optional))

        assertThat(service.list("retail")).isEmpty()
    }

    @Test
    fun `recipes identical to the catalogue produce no proposal and unknown recipes are missing`() {
        catalogue()
        upload(recipe(), recipe(id = 501))

        val proposal = service.list("retail").single()
        assertThat(proposal.recipeId).isEqualTo(501)
        assertThat(proposal.differsIn).containsExactly(DiffersIn.MISSING)
        assertThatThrownBy { service.detail("retail", RECIPE) }.isInstanceOf(ResponseStatusException::class.java)
    }

    @Test
    fun `agreement counts the players of the most reported version`() {
        catalogue()
        upload(recipe(skill = 60))
        upload(recipe(skill = 60), actor = Actor(subject = "second"))
        upload(recipe(skill = 70), actor = Actor(subject = "third"))

        val proposal = service.list("retail").single()
        assertThat(proposal.players).isEqualTo(3)
        assertThat(proposal.agreeing).isEqualTo(2)
        assertThat(service.detail("retail", RECIPE).fields.single().reported).isEqualTo("60")
    }

    @Test
    fun `two addon installs of one account count as one player`() {
        catalogue()
        upload(recipe(skill = 60))
        upload(recipe(skill = 60), collectorId = "second-install")

        assertThat(service.list("retail").single().players).isEqualTo(1)
    }

    @Test
    fun `applying writes an override for that game version only and keeps output quantities`() {
        catalogue()
        catalogue(gameVersionId = 2)
        upload(recipe(skill = 60, reagents = mapOf(200 to 5)))

        service.apply("retail", RECIPE)

        assertThat(int("SELECT COUNT(*) FROM recipe WHERE is_override AND game_version_id = 1")).isOne()
        assertThat(int("SELECT COUNT(*) FROM recipe WHERE is_override AND game_version_id = 2")).isZero()
        assertThat(int("SELECT required_skill_level FROM v_recipe WHERE id = $RECIPE AND game_version_id = 1")).isEqualTo(60)
        assertThat(int("SELECT quantity FROM v_recipe_reagent WHERE recipe_id = $RECIPE AND game_version_id = 1")).isEqualTo(5)
        assertThat(int("SELECT crafted_quantity FROM v_recipe_crafted_output WHERE recipe_id = $RECIPE AND game_version_id = 1"))
            .isEqualTo(2)
        assertThat(service.list("retail")).isEmpty()
        assertThat(service.list("forever")).isEmpty()
    }

    @Test
    fun `a dismissed proposal returns only when the reported values change`() {
        catalogue()
        upload(recipe(skill = 60))

        service.dismiss("retail", RECIPE)
        upload(recipe(skill = 60))
        assertThat(service.list("retail")).isEmpty()

        upload(recipe(skill = 70))
        assertThat(service.list("retail").single().recipeId).isEqualTo(RECIPE)
    }

    @Test
    fun `blocking removes the contributor's recipes`() {
        catalogue()
        upload(recipe(skill = 60))

        mvcPost("/api/admin/addon-contributors/${int("SELECT MIN(id) FROM addon_collector")}/block", actor = admin).andExpect(status().isNoContent)

        assertThat(int("SELECT COUNT(*) FROM contrib_recipe")).isZero()
        assertThat(service.list("retail")).isEmpty()
    }

    private fun int(sql: String) = jdbcTemplate.queryForObject(sql, Int::class.java)!!

    /** Catalogue recipe: item 100 twice, skill 50, 3 of item 200. */
    private fun catalogue(gameVersionId: Int = 1) {
        jdbcTemplate.update(
            """
            INSERT INTO recipe (id, game_version_id, is_override, crafted_item_id, crafted_quantity, required_skill_level)
            VALUES ($RECIPE, $gameVersionId, FALSE, 100, 2, 50)
            """.trimIndent(),
        )
        jdbcTemplate.update(
            "INSERT INTO recipe_reagent (item_id, quantity, recipe_id, game_version_id, sort_order, is_override) VALUES (200, 3, $RECIPE, $gameVersionId, 0, FALSE)",
        )
    }

    private fun recipe(
        id: Int = RECIPE,
        skill: Int = 50,
        reagents: Map<Int, Int> = mapOf(200 to 3),
    ) = mapOf(
        "recipeId" to id,
        "name" to "Copper Bar",
        "learned" to true,
        "outputItemId" to 100,
        "lowerSkillThreshold" to skill,
        "reagentSlots" to
            reagents.entries.mapIndexed { index, (itemId, quantity) ->
                mapOf("slotIndex" to index + 1, "quantity" to quantity, "reagents" to listOf(mapOf("itemId" to itemId, "quantity" to quantity)))
            },
        "qualityThresholds" to emptyList<Any>(),
        "qualityOutputItemIds" to emptyList<Any>(),
        "maxQualityRequiredReagents" to emptyList<Any>(),
    )

    private fun upload(
        vararg recipes: Map<String, Any>,
        actor: Actor = user,
        collectorId: String = "collector-${actor.subject}",
    ) {
        val request =
            mapOf(
                "gameVersion" to "retail",
                "region" to "eu",
                "addonVersion" to "1.2.0",
                "formats" to mapOf("contribute" to 1),
                "personal" to false,
                "contribute" to true,
                "collectorId" to collectorId,
                "characters" to emptyList<Any>(),
            )
        mvcPost(imports, request, actor).andExpect(status().isCreated)
        val id = jdbcTemplate.queryForObject("SELECT MAX(id) FROM addon_import", Long::class.java)!!
        val empty = emptyList<Any>()
        val section =
            mapOf(
                "npcs" to empty, "objects" to empty, "vendorItems" to empty, "trainers" to empty, "recipeItems" to empty,
                "loot" to empty, "yields" to empty, "sales" to empty, "recipes" to recipes.toList(),
            )
        mvcPut("$imports/$id/contribution", section, actor).andExpect(status().isNoContent)
        mvcPost("$imports/$id/complete", actor = actor).andExpect(status().isOk)
    }
}
