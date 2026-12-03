package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.admin.recipe.NormalizedRecipeOverrideMapper
import net.jonasmf.auctionengine.config.JsonMappers
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.generated.model.AdminRecipeOutput
import net.jonasmf.auctionengine.generated.model.AdminRecipeOverrideRequest
import net.jonasmf.auctionengine.generated.model.AdminRecipeReagent
import net.jonasmf.auctionengine.generated.model.NormalizedAuctionHelperRecipe
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.security.MessageDigest

/** One reported version of a recipe and how many accounts report it. */
data class RecipeVariant(
    val recipeId: Int,
    val name: String,
    val hash: String,
    val players: Int,
    val lastReported: Long,
    val payload: AdminRecipeOverrideRequest,
)

/** The catalogue recipe as the admin recipes page shows it: the base recipe with any override applied. */
data class CatalogueRecipe(
    val name: String?,
    val values: AdminRecipeOverrideRequest,
)

/** Enum.CraftingReagentType.Basic as the addon exports it ("BASIC" or 1); slots without a type are treated as basic. */
private fun isBasicSlot(slotType: String?) = slotType == null || slotType.equals("basic", ignoreCase = true) || slotType == "1"

/**
 * `recipe_id, name, payload_hash, payload, seen_at` of a contributed recipe: the recipe with only its basic reagent
 * slots (optional Modifying/Finishing slots are never required reagents) mapped to an override request, so players
 * reporting the same values share a hash. Null when it has nothing to compare.
 */
internal fun NormalizedAuctionHelperRecipe.contributedRow(seenAt: Long): List<Any?>? {
    val basic = copy(reagentSlots = reagentSlots.filter { isBasicSlot(it.slotType) })
    val payload = NormalizedRecipeOverrideMapper.toOverrideRequest(basic, importId = 0)?.copy(overrideNote = null) ?: return null
    val json = JsonMappers.storage.writeValueAsString(payload)
    val hash = MessageDigest.getInstance("SHA-256").digest(json.toByteArray()).joinToString("") { "%02x".format(it) }
    return listOf(recipeId, name, hash, json, seenAt)
}

@Repository
class RecipeProposalRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    /** Contributed recipes of the game version (or only [recipeId]), grouped by reported version. */
    fun variants(
        gameVersion: GameVersion,
        recipeId: Int?,
    ): List<RecipeVariant> =
        jdbcTemplate.query(
            """
            SELECT recipe_id, payload_hash, COUNT(DISTINCT ac.owner_subject) AS players, MAX(seen_at) AS last_reported, MIN(name) AS name,
                MIN(payload) AS payload
            FROM contrib_recipe JOIN addon_collector ac ON ac.id = collector_id WHERE ${scope(gameVersion, recipeId)}
            GROUP BY recipe_id, payload_hash
            """.trimIndent(),
        ) { rs, _ ->
            RecipeVariant(
                recipeId = rs.getInt("recipe_id"),
                name = rs.getString("name"),
                hash = rs.getString("payload_hash"),
                players = rs.getInt("players"),
                lastReported = rs.getLong("last_reported"),
                payload = JsonMappers.storage.readValue(rs.getString("payload"), AdminRecipeOverrideRequest::class.java),
            )
        }

    /** Effective catalogue recipes of the contributed recipe ids, by id. */
    fun catalogue(
        gameVersion: GameVersion,
        recipeId: Int?,
    ): Map<Int, CatalogueRecipe> {
        val contributed =
            "game_version_id = ${gameVersion.id} AND %s IN (SELECT recipe_id FROM contrib_recipe WHERE ${scope(gameVersion, recipeId)})"
        val outputs =
            jdbcTemplate
                .query(
                    """
                    SELECT recipe_id, sort_order, crafted_item_id, crafted_quantity, required_skill_level FROM v_recipe_crafted_output
                    WHERE ${contributed.format("recipe_id")} ORDER BY recipe_id, sort_order, crafted_item_id
                    """.trimIndent(),
                ) { rs, _ ->
                    rs.getInt("recipe_id") to
                        AdminRecipeOutput(
                            craftedItemId = rs.getInt("crafted_item_id"),
                            craftedQuantity = rs.getInt("crafted_quantity"),
                            sortOrder = rs.getInt("sort_order"),
                            requiredSkillLevel = rs.getObject("required_skill_level") as Int?,
                        )
                }.groupBy({ it.first }, { it.second })
        val reagents =
            jdbcTemplate
                .query(
                    """
                    SELECT recipe_id, item_id, quantity, sort_order FROM v_recipe_reagent
                    WHERE ${contributed.format("recipe_id")} ORDER BY recipe_id, sort_order, internal_id
                    """.trimIndent(),
                ) { rs, _ ->
                    rs.getInt("recipe_id") to AdminRecipeReagent(rs.getInt("item_id"), rs.getInt("quantity"), rs.getInt("sort_order"))
                }.groupBy({ it.first }, { it.second })
        return jdbcTemplate
            .query(
                """
                SELECT r.id, r.required_skill_level, COALESCE(l.en_gb, l.en_us) AS name
                FROM v_recipe r LEFT JOIN locale l ON l.id = r.name_id WHERE r.${contributed.format("r.id")}
                """.trimIndent(),
            ) { rs, _ ->
                val id = rs.getInt("id")
                id to
                    CatalogueRecipe(
                        name = rs.getString("name"),
                        values =
                            AdminRecipeOverrideRequest(
                                outputs = outputs[id].orEmpty(),
                                reagents = reagents[id].orEmpty(),
                                requiredSkillLevel = rs.getObject("required_skill_level") as Int?,
                            ),
                    )
            }.toMap()
    }

    /** Dismissed `recipe_id to payload_hash` pairs of the game version. */
    fun dismissed(gameVersion: GameVersion): Set<Pair<Int, String>> =
        jdbcTemplate
            .query(
                "SELECT recipe_id, payload_hash FROM recipe_proposal_dismissal WHERE game_version_id = ?",
                { rs, _ -> rs.getInt(1) to rs.getString(2) },
                gameVersion.id,
            ).toSet()

    fun dismiss(
        gameVersion: GameVersion,
        recipeId: Int,
        hash: String,
    ) {
        jdbcTemplate.update(
            "INSERT IGNORE INTO recipe_proposal_dismissal (game_version_id, recipe_id, payload_hash) VALUES (?, ?, ?)",
            gameVersion.id,
            recipeId,
            hash,
        )
    }
}

private fun scope(
    gameVersion: GameVersion,
    recipeId: Int?,
) = "game_version_id = ${gameVersion.id}" + recipeId?.let { " AND recipe_id = $it" }.orEmpty()
