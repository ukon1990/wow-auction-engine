package net.jonasmf.auctionengine.admin.recipe

import net.jonasmf.auctionengine.admin.adminGameVersion
import net.jonasmf.auctionengine.generated.api.AdminRecipeApi
import net.jonasmf.auctionengine.generated.model.AdminRecipe
import net.jonasmf.auctionengine.generated.model.AdminRecipeBulkOverrideRequest
import net.jonasmf.auctionengine.generated.model.AdminRecipeCompareResponse
import net.jonasmf.auctionengine.generated.model.AdminRecipeOverrideRequest
import net.jonasmf.auctionengine.generated.model.AdminRecipePage
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.RestController

@RestController
class AdminRecipeController(
    private val adminRecipeService: AdminRecipeService,
) : AdminRecipeApi {
    @PreAuthorize("hasAuthority('admin')")
    override suspend fun searchAdminRecipes(
        gameVersion: String,
        query: String?,
        locale: String?,
        professionId: Int?,
        hasOverride: Boolean?,
        itemClassId: Int?,
        itemSubclassId: Int?,
        expansionId: Int?,
        associatedItemId: Int?,
        associationType: String?,
        page: Int,
        pageSize: Int,
    ): ResponseEntity<AdminRecipePage> =
        ResponseEntity.ok(
            adminRecipeService.searchRecipes(
                adminGameVersion(gameVersion),
                query,
                locale,
                professionId,
                hasOverride,
                itemClassId,
                itemSubclassId,
                expansionId,
                associatedItemId,
                associationType,
                page,
                pageSize,
            ),
        )

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun getAdminRecipe(
        id: Int,
        gameVersion: String,
        locale: String?,
        includeBase: Boolean,
        includeOverride: Boolean,
    ): ResponseEntity<AdminRecipe> =
        ResponseEntity.ok(
            adminRecipeService.getRecipe(adminGameVersion(gameVersion), id, locale, includeBase, includeOverride),
        )

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun upsertAdminRecipeOverride(
        id: Int,
        body: AdminRecipeOverrideRequest,
        gameVersion: String,
    ): ResponseEntity<AdminRecipe> =
        ResponseEntity.ok(adminRecipeService.upsertOverride(adminGameVersion(gameVersion), id, body))

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun deleteAdminRecipeOverride(
        id: Int,
        gameVersion: String,
    ): ResponseEntity<Unit> {
        adminRecipeService.deleteOverride(adminGameVersion(gameVersion), id)
        return ResponseEntity.noContent().build()
    }

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun compareAdminRecipeWithApi(
        id: Int,
        gameVersion: String,
    ): ResponseEntity<AdminRecipeCompareResponse> =
        ResponseEntity.ok(adminRecipeService.compareWithApi(adminGameVersion(gameVersion), id))

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun bulkUpsertAdminRecipeOverrides(
        body: AdminRecipeBulkOverrideRequest,
        gameVersion: String,
    ): ResponseEntity<List<AdminRecipe>> =
        ResponseEntity.ok(adminRecipeService.bulkUpsertOverrides(adminGameVersion(gameVersion), body))
}
