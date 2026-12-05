package net.jonasmf.auctionengine.admin.item

import net.jonasmf.auctionengine.admin.adminGameVersion
import net.jonasmf.auctionengine.generated.api.AdminItemApi
import net.jonasmf.auctionengine.generated.model.AdminItem
import net.jonasmf.auctionengine.generated.model.AdminItemBulkOverrideRequest
import net.jonasmf.auctionengine.generated.model.AdminItemCompareResponse
import net.jonasmf.auctionengine.generated.model.AdminItemCreateRequest
import net.jonasmf.auctionengine.generated.model.AdminItemDiscovery
import net.jonasmf.auctionengine.generated.model.AdminItemDiscoveryProgress
import net.jonasmf.auctionengine.generated.model.AdminItemDiscoveryRetryRequest
import net.jonasmf.auctionengine.generated.model.AdminItemOverrideRequest
import net.jonasmf.auctionengine.generated.model.AdminItemPage
import net.jonasmf.auctionengine.generated.model.AdminRecipeAssociationRequest
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.RestController

@RestController
class AdminItemController(
    private val adminItemService: AdminItemService,
    private val discoveryService: AdminItemDiscoveryService,
) : AdminItemApi {
    @PreAuthorize("hasAuthority('admin')")
    override suspend fun getAdminItemDiscovery(gameVersion: String): ResponseEntity<AdminItemDiscovery> =
        ResponseEntity.ok(discoveryService.discovery(adminGameVersion(gameVersion)))

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun getAdminItemDiscoveryProgress(): ResponseEntity<AdminItemDiscoveryProgress> =
        ResponseEntity.ok(discoveryService.progress())

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun runAdminItemDiscovery(): ResponseEntity<AdminItemDiscoveryProgress> =
        ResponseEntity.accepted().body(discoveryService.run())

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun retryAdminItemFetchFailures(
        adminItemDiscoveryRetryRequest: AdminItemDiscoveryRetryRequest,
        gameVersion: String,
    ): ResponseEntity<Unit> {
        discoveryService.retry(adminGameVersion(gameVersion), adminItemDiscoveryRetryRequest.itemIds)
        return ResponseEntity.noContent().build()
    }

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun searchAdminItems(
        gameVersion: String,
        query: String?,
        locale: String?,
        hasBase: Boolean?,
        hasOverride: Boolean?,
        itemClassId: Int?,
        itemSubclassId: Int?,
        expansionId: Int?,
        hasRecipe: Boolean?,
        page: Int,
        pageSize: Int,
    ): ResponseEntity<AdminItemPage> =
        ResponseEntity.ok(
            adminItemService.searchItems(
                adminGameVersion(gameVersion),
                query,
                locale,
                hasBase,
                hasOverride,
                itemClassId,
                itemSubclassId,
                expansionId,
                hasRecipe,
                page,
                pageSize,
            ),
        )

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun getAdminItem(
        id: Int,
        gameVersion: String,
        locale: String?,
        includeBase: Boolean,
        includeOverride: Boolean,
    ): ResponseEntity<AdminItem> =
        ResponseEntity.ok(
            adminItemService.getItem(adminGameVersion(gameVersion), id, locale, includeBase, includeOverride),
        )

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun upsertAdminItemOverride(
        id: Int,
        body: AdminItemOverrideRequest,
        gameVersion: String,
    ): ResponseEntity<AdminItem> = ResponseEntity.ok(adminItemService.upsertOverride(adminGameVersion(gameVersion), id, body))

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun upsertAdminItemRecipeAssociation(
        id: Int,
        recipeId: Int,
        body: AdminRecipeAssociationRequest,
        gameVersion: String,
    ): ResponseEntity<AdminItem> =
        ResponseEntity.ok(adminItemService.upsertRecipeAssociation(adminGameVersion(gameVersion), id, recipeId, body))

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun deleteAdminItemOverride(
        id: Int,
        gameVersion: String,
    ): ResponseEntity<Unit> {
        adminItemService.deleteOverride(adminGameVersion(gameVersion), id)
        return ResponseEntity.noContent().build()
    }

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun createAdminItem(
        body: AdminItemCreateRequest,
        gameVersion: String,
    ): ResponseEntity<AdminItem> = ResponseEntity.ok(adminItemService.createOverrideOnly(adminGameVersion(gameVersion), body))

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun compareAdminItemWithApi(
        id: Int,
        gameVersion: String,
    ): ResponseEntity<AdminItemCompareResponse> =
        ResponseEntity.ok(adminItemService.compareWithApi(adminGameVersion(gameVersion), id))

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun bulkUpsertAdminItemOverrides(
        body: AdminItemBulkOverrideRequest,
        gameVersion: String,
    ): ResponseEntity<List<AdminItem>> =
        ResponseEntity.ok(adminItemService.bulkUpsertOverrides(adminGameVersion(gameVersion), body))
}
