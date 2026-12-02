package net.jonasmf.auctionengine.admin.recipe

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.generated.model.AdminRecipe
import net.jonasmf.auctionengine.generated.model.AdminRecipeFields
import net.jonasmf.auctionengine.generated.model.AdminRecipeOverrideRequest
import net.jonasmf.auctionengine.generated.model.PageMetadata

data class AdminRecipeSearchRows(
    val recipes: List<AdminRecipe>,
    val totalItems: Long,
)

data class AdminRecipeRows(
    val effective: AdminRecipeFields,
    val base: AdminRecipeFields?,
    val override: AdminRecipeFields?,
) {
    fun toAdminRecipe(
        includeBase: Boolean,
        includeOverride: Boolean,
    ): AdminRecipe =
        AdminRecipe(
            id = effective.id ?: error("Effective recipe id is missing"),
            hasBase = base != null,
            hasOverride = override != null,
            effective = effective,
            base = base.takeIf { includeBase },
            `override` = override.takeIf { includeOverride },
        )
}

interface AdminRecipeRepositoryPort {
    fun searchRecipes(
        gameVersion: GameVersion,
        query: String?,
        hasOverride: Boolean?,
        professionId: Int?,
        itemClassId: Int?,
        itemSubclassId: Int?,
        expansionId: Int?,
        associatedItemId: Int?,
        associationType: String?,
        page: Int,
        pageSize: Int,
        localeColumnSuffix: String,
    ): AdminRecipeSearchRows

    fun pageMetadata(
        page: Int,
        pageSize: Int,
        totalItems: Long,
    ): PageMetadata

    fun findRecipeRows(
        gameVersion: GameVersion,
        id: Int,
        localeColumnSuffix: String,
    ): AdminRecipeRows?

    fun hasBaseRecipe(
        gameVersion: GameVersion,
        id: Int,
    ): Boolean

    fun upsertOverride(
        gameVersion: GameVersion,
        id: Int,
        request: AdminRecipeOverrideRequest,
    )

    fun deleteOverride(
        gameVersion: GameVersion,
        id: Int,
    ): Boolean
}
