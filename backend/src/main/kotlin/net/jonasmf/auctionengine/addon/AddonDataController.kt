package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.config.requireSubject
import net.jonasmf.auctionengine.generated.api.AddonDataApi
import net.jonasmf.auctionengine.generated.model.AddonContributionSection
import net.jonasmf.auctionengine.generated.model.AddonContributor
import net.jonasmf.auctionengine.generated.model.AddonDataExport
import net.jonasmf.auctionengine.generated.model.AddonImport
import net.jonasmf.auctionengine.generated.model.AddonImportRequest
import net.jonasmf.auctionengine.generated.model.AddonInventory
import net.jonasmf.auctionengine.generated.model.AddonItemSummary
import net.jonasmf.auctionengine.generated.model.AddonLedgerPage
import net.jonasmf.auctionengine.generated.model.AddonPersonalSection
import net.jonasmf.auctionengine.generated.model.AddonProfit
import net.jonasmf.auctionengine.generated.model.AddonSettings
import net.jonasmf.auctionengine.generated.model.RecipeProposal
import net.jonasmf.auctionengine.generated.model.RecipeProposalDetail
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.RestController

@RestController
class AddonDataController(
    private val service: AddonImportService,
    private val personal: AddonPersonalService,
    private val contribution: AddonContributionService,
    private val saleStats: SaleStatsService,
    private val recipeProposals: RecipeProposalService,
    private val exportLimiter: AddonExportRateLimiter,
) : AddonDataApi {
    override suspend fun listAddonImports(): ResponseEntity<List<AddonImport>> = ResponseEntity.ok(service.list(requireSubject()))

    override suspend fun createAddonImport(addonImportRequest: AddonImportRequest): ResponseEntity<AddonImport> =
        ResponseEntity.status(HttpStatus.CREATED).body(service.create(requireSubject(), addonImportRequest))

    override suspend fun completeAddonImport(importId: Long): ResponseEntity<AddonImport> = ResponseEntity.ok(service.complete(requireSubject(), importId))

    override suspend fun deleteAddonImport(importId: Long): ResponseEntity<Unit> {
        service.delete(requireSubject(), importId)
        return ResponseEntity.noContent().build()
    }

    override suspend fun putAddonImportPersonal(
        importId: Long,
        addonPersonalSection: AddonPersonalSection,
    ): ResponseEntity<Unit> {
        personal.store(requireSubject(), importId, addonPersonalSection)
        return ResponseEntity.noContent().build()
    }

    override suspend fun putAddonImportContribution(
        importId: Long,
        addonContributionSection: AddonContributionSection,
    ): ResponseEntity<Unit> {
        contribution.store(requireSubject(), importId, addonContributionSection)
        return ResponseEntity.noContent().build()
    }

    override suspend fun deleteAddonPersonalData(): ResponseEntity<Unit> {
        service.deleteAll(requireSubject())
        return ResponseEntity.noContent().build()
    }

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun listAddonContributors(): ResponseEntity<List<AddonContributor>> = ResponseEntity.ok(contribution.contributors())

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun blockAddonContributor(contributorId: Long): ResponseEntity<Unit> {
        contribution.block(contributorId)
        return ResponseEntity.noContent().build()
    }

    override suspend fun getAddonInventory(
        gameVersion: String,
        character: String?,
    ): ResponseEntity<AddonInventory> = ResponseEntity.ok(personal.inventory(requireSubject(), gameVersion, character))

    override suspend fun getAddonLedger(
        gameVersion: String,
        days: Int,
        kind: List<String>?,
        character: String?,
        itemId: Int?,
        page: Int,
        pageSize: Int,
    ): ResponseEntity<AddonLedgerPage> = ResponseEntity.ok(personal.ledger(requireSubject(), gameVersion, days, kind, character, itemId, page, pageSize))

    override suspend fun getAddonProfit(
        gameVersion: String,
        days: Int,
    ): ResponseEntity<AddonProfit> = ResponseEntity.ok(personal.profit(requireSubject(), gameVersion, days))

    override suspend fun getAddonItemSummary(
        gameVersion: String,
        itemId: Int,
    ): ResponseEntity<AddonItemSummary> = ResponseEntity.ok(personal.itemSummary(requireSubject(), gameVersion, itemId))

    override suspend fun exportAddonPersonalData(gameVersion: String): ResponseEntity<AddonDataExport> {
        val subject = requireSubject()
        exportLimiter.acquireExport(subject)
        return ResponseEntity.ok(personal.export(subject, gameVersion))
    }

    override suspend fun getAddonSettings(): ResponseEntity<AddonSettings> = ResponseEntity.ok(saleStats.settings(requireSubject()))

    override suspend fun putAddonSettings(addonSettings: AddonSettings): ResponseEntity<AddonSettings> =
        ResponseEntity.ok(saleStats.saveSettings(requireSubject(), addonSettings))

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun listRecipeProposals(gameVersion: String): ResponseEntity<List<RecipeProposal>> =
        ResponseEntity.ok(recipeProposals.list(gameVersion))

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun getRecipeProposal(
        gameVersion: String,
        recipeId: Int,
    ): ResponseEntity<RecipeProposalDetail> = ResponseEntity.ok(recipeProposals.detail(gameVersion, recipeId))

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun applyRecipeProposal(
        gameVersion: String,
        recipeId: Int,
    ): ResponseEntity<Unit> {
        recipeProposals.apply(gameVersion, recipeId)
        return ResponseEntity.noContent().build()
    }

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun dismissRecipeProposal(
        gameVersion: String,
        recipeId: Int,
    ): ResponseEntity<Unit> {
        recipeProposals.dismiss(gameVersion, recipeId)
        return ResponseEntity.noContent().build()
    }
}
