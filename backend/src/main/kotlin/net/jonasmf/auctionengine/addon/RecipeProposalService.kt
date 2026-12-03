package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.admin.recipe.AdminRecipeRepositoryPort
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.generated.model.AdminRecipeOverrideRequest
import net.jonasmf.auctionengine.generated.model.RecipeProposal
import net.jonasmf.auctionengine.generated.model.RecipeProposal.DiffersIn
import net.jonasmf.auctionengine.generated.model.RecipeProposalDetail
import net.jonasmf.auctionengine.generated.model.RecipeProposalDetailFieldsInner
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import java.time.Instant
import java.time.ZoneOffset

private const val SKILL = "skill"
private const val OUTPUTS = "outputs"
private const val THRESHOLDS = "quality thresholds"
private const val REAGENT = "reagent "

private data class Proposal(
    val top: RecipeVariant,
    val players: Int,
    val catalogue: CatalogueRecipe?,
    val fields: List<RecipeProposalDetailFieldsInner>,
)

/**
 * Admin review of contributed recipes: the most reported version of each recipe is compared with the catalogue, and
 * only an admin applies it as an override. A dismissed proposal returns when the most reported version changes.
 */
@Service
class RecipeProposalService(
    private val repository: RecipeProposalRepository,
    private val recipes: AdminRecipeRepositoryPort,
) {
    private val log = LoggerFactory.getLogger(RecipeProposalService::class.java)

    fun list(gameVersion: String): List<RecipeProposal> =
        proposals(version(gameVersion), recipeId = null).map {
            RecipeProposal(
                recipeId = it.top.recipeId,
                name = it.catalogue?.name ?: it.top.name,
                differsIn = if (it.catalogue == null) listOf(DiffersIn.MISSING) else it.fields.map { field -> category(field.field) }.distinct(),
                players = it.players,
                agreeing = it.top.players,
                lastReported = Instant.ofEpochSecond(it.top.lastReported).atOffset(ZoneOffset.UTC),
            )
        }

    fun detail(
        gameVersion: String,
        recipeId: Int,
    ): RecipeProposalDetail {
        val version = version(gameVersion)
        val proposal = proposal(version, recipeId)
        return RecipeProposalDetail(
            recipeId = recipeId,
            name = proposal.catalogue?.name ?: proposal.top.name,
            gameVersion = RecipeProposalDetail.GameVersion.forValue(version.code),
            players = proposal.players,
            fields = proposal.fields,
        )
    }

    /** Writes the most reported version as the recipe's override of this game version; output quantities stay. */
    @Transactional
    fun apply(
        gameVersion: String,
        recipeId: Int,
    ) {
        val version = version(gameVersion)
        val proposal = proposal(version, recipeId)
        val catalogue =
            proposal.catalogue ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Base recipe not found: $recipeId")
        val quantities = catalogue.values.outputs.orEmpty().associate { it.craftedItemId to it.craftedQuantity }
        val request =
            with(proposal.top.payload) {
                copy(
                    craftedQuantity = quantities[craftedItemId] ?: craftedQuantity,
                    outputs = outputs?.map { it.copy(craftedQuantity = quantities[it.craftedItemId] ?: it.craftedQuantity) },
                    overrideNote = "Tradewright contributions (${proposal.top.players} players)",
                )
            }
        recipes.upsertOverride(version, recipeId, request)
        repository.dismiss(version, recipeId, proposal.top.hash)
        log.info("Applied recipe proposal {} for {}", recipeId, version.code)
    }

    @Transactional
    fun dismiss(
        gameVersion: String,
        recipeId: Int,
    ) {
        val version = version(gameVersion)
        repository.dismiss(version, recipeId, proposal(version, recipeId).top.hash)
    }

    private fun proposal(
        gameVersion: GameVersion,
        recipeId: Int,
    ) = proposals(gameVersion, recipeId).singleOrNull()
        ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "No open proposal for recipe $recipeId")

    /** Open proposals, most reported first. */
    private fun proposals(
        gameVersion: GameVersion,
        recipeId: Int?,
    ): List<Proposal> {
        val dismissed = repository.dismissed(gameVersion)
        val catalogue = repository.catalogue(gameVersion, recipeId)
        return repository
            .variants(gameVersion, recipeId)
            .groupBy { it.recipeId }
            .mapNotNull { (id, variants) ->
                val top = variants.maxWith(compareBy({ it.players }, { it.lastReported }, { it.hash }))
                val known = catalogue[id]
                val fields = differences(known?.values.fieldValues(), top.payload.fieldValues(), top.players)
                Proposal(top, variants.sumOf { it.players }, known, fields)
                    .takeIf { (known == null || fields.isNotEmpty()) && (id to top.hash) !in dismissed }
            }.sortedByDescending { it.players }
    }
}

private fun version(code: String) =
    GameVersion.fromCode(code)?.takeIf { it != GameVersion.CLASSIC } ?: badRequest("Unsupported game version: $code")

/** The compared values: skill, output items, quality thresholds (with several outputs) and quantity per reagent. */
private fun AdminRecipeOverrideRequest?.fieldValues(): Map<String, String> {
    val outputs = this?.outputs.orEmpty()
    return buildMap {
        this@fieldValues?.requiredSkillLevel?.let { put(SKILL, "$it") }
        if (outputs.isNotEmpty()) put(OUTPUTS, outputs.joinToString { "${it.craftedItemId}" })
        if (outputs.size > 1) put(THRESHOLDS, outputs.joinToString { "${it.requiredSkillLevel ?: "?"}" })
        this@fieldValues?.reagents.orEmpty().forEach { put("$REAGENT${it.itemId}", "${it.quantity}") }
    }
}

/** Reported values that differ from the catalogue; when reagents are reported, catalogue-only reagents differ too. */
private fun differences(
    catalogue: Map<String, String>,
    reported: Map<String, String>,
    players: Int,
): List<RecipeProposalDetailFieldsInner> {
    val reportsReagents = reported.keys.any { it.startsWith(REAGENT) }
    val fields = reported.keys + catalogue.keys.filter { reportsReagents && it.startsWith(REAGENT) }
    return fields
        .filter { catalogue[it] != reported[it] }
        .map { RecipeProposalDetailFieldsInner(field = it, reported = reported[it] ?: "none", players = players, catalogue = catalogue[it]) }
}

private fun category(field: String) =
    when (field) {
        SKILL -> DiffersIn.SKILL
        OUTPUTS -> DiffersIn.OUTPUTS
        THRESHOLDS -> DiffersIn.QUALITY_THRESHOLDS
        else -> DiffersIn.REAGENTS
    }
