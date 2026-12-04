package net.jonasmf.auctionengine.auction

import io.micrometer.observation.annotation.Observed
import net.jonasmf.auctionengine.auction.repository.AuctionSearchRepository
import net.jonasmf.auctionengine.auction.repository.CraftingSearchRepository
import net.jonasmf.auctionengine.auction.repository.CraftingSearchRequest
import net.jonasmf.auctionengine.auction.repository.CraftingSqlRow
import net.jonasmf.auctionengine.auction.repository.RuleFilter
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.generated.model.AuctionListingKey
import net.jonasmf.auctionengine.generated.model.AuctionMarketFilter
import net.jonasmf.auctionengine.generated.model.AuctionMarketFilterOption
import net.jonasmf.auctionengine.generated.model.AuctionMarketFilterResponse
import net.jonasmf.auctionengine.generated.model.AuctionMarketItem
import net.jonasmf.auctionengine.generated.model.AuctionMarketNamedId
import net.jonasmf.auctionengine.generated.model.AuctionMarketRecipe
import net.jonasmf.auctionengine.generated.model.CraftingMarketSearchPage
import net.jonasmf.auctionengine.generated.model.CraftingMarketSearchRow
import net.jonasmf.auctionengine.addon.SaleStatsService
import net.jonasmf.auctionengine.generated.model.CraftingProfileCandidate
import net.jonasmf.auctionengine.generated.model.CraftingProfileFit
import net.jonasmf.auctionengine.generated.model.PageMetadata
import net.jonasmf.auctionengine.generated.model.Sorting
import net.jonasmf.auctionengine.profile.repository.CraftingProfileCandidate as StoredCraftingProfileCandidate
import net.jonasmf.auctionengine.profile.repository.ProfileRepository
import net.jonasmf.auctionengine.profession.repository.RecipeCraftingRuleRepository
import net.jonasmf.auctionengine.profile.ProfileCraftabilityEvaluation
import net.jonasmf.auctionengine.profile.ProfileCraftabilityEvaluator
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException

@Service
class CraftingSearchService(
    private val auctionContextService: AuctionContextService,
    private val auctionSearchRepository: AuctionSearchRepository,
    private val craftingSearchRepository: CraftingSearchRepository,
    private val profileRepository: ProfileRepository,
    private val profileCraftabilityEvaluator: ProfileCraftabilityEvaluator,
    private val recipeCraftingRuleRepository: RecipeCraftingRuleRepository,
    private val saleStats: SaleStatsService,
) {
    private val allowedSorts =
        setOf(
            "itemName",
            "recipeName",
            "professionName",
            "reagentCost",
            "outputPrice",
            "profit",
            "roiPercent",
            "outputPriceChangePercent",
            "profitChangePercent",
            "listingQuantity",
            "saleRate",
            "soldPerDay",
            "destroyMargin",
        )

    @Observed(name = "crafting.search")
    fun search(
        regionCode: String,
        realmSlug: String,
        localeOverride: String?,
        page: Int,
        pageSize: Int,
        sortBy: String,
        sortDirection: String,
        query: String? = null,
        professionIds: List<Int>? = null,
        expansionIds: List<Int>? = null,
        qualityIds: List<Int>? = null,
        minProfit: Long? = null,
        maxProfit: Long? = null,
        minRoiPercent: Double? = null,
        maxRoiPercent: Double? = null,
        minSaleRatePercent: Double? = null,
        maxSaleRatePercent: Double? = null,
        minSoldPerDay: Double? = null,
        maxSoldPerDay: Double? = null,
        minReagentCost: Long? = null,
        maxReagentCost: Long? = null,
        minOutputPrice: Long? = null,
        maxOutputPrice: Long? = null,
        minOutputPriceChangePercent: Double? = null,
        maxOutputPriceChangePercent: Double? = null,
        requireCompleteReagentPricing: Boolean = false,
        reagentItemId: Int? = null,
        includeUnlisted: Boolean = true,
        destroy: String? = null,
        actorSubject: String? = null,
        ruleFilter: RuleFilter? = null,
    ): CraftingMarketSearchPage {
        validateLongRange("profit", minProfit, maxProfit)
        validateLongRange("reagentCost", minReagentCost, maxReagentCost)
        validateLongRange("outputPrice", minOutputPrice, maxOutputPrice)
        validateDoubleRange("roiPercent", minRoiPercent, maxRoiPercent)
        validateDoubleRange("saleRatePercent", minSaleRatePercent, maxSaleRatePercent)
        validateDoubleRange("soldPerDay", minSoldPerDay, maxSoldPerDay)
        validateDoubleRange("outputPriceChangePercent", minOutputPriceChangePercent, maxOutputPriceChangePercent)

        val context = auctionContextService.resolve(regionCode, realmSlug, localeOverride)
        val normalizedPage = page.coerceAtLeast(0)
        val normalizedPageSize = pageSize.coerceIn(1, 100)
        val normalizedSortBy =
            allowedSorts.firstOrNull { it == sortBy && (it != "destroyMargin" || context.hasDestroyValues) } ?: "itemName"
        val normalizedSortDirection = if (sortDirection.equals("desc", ignoreCase = true)) "desc" else "asc"
        val previousDate = context.selectedSnapshot.date.minusDays(1)
        val commodityPreviousDate = context.commoditySnapshot.date.minusDays(1)
        val request =
            CraftingSearchRequest(
                gameVersion = context.gameVersion,
                tsmRegion = context.tsmRegion,
                selectedConnectedRealmId = context.selectedSnapshot.connectedRealmId,
                selectedDate = context.selectedSnapshot.date,
                selectedHour = context.selectedSnapshot.hour,
                commodityConnectedRealmId = context.commoditySnapshot.connectedRealmId,
                commodityDate = context.commoditySnapshot.date,
                commodityHour = context.commoditySnapshot.hour,
                previousDate = previousDate,
                commodityPreviousDate = commodityPreviousDate,
                localeColumnSuffix = context.localeColumnSuffix,
                page = normalizedPage,
                pageSize = normalizedPageSize,
                sortBy = normalizedSortBy,
                sortDirection = normalizedSortDirection,
                query = query,
                professionIds = professionIds.orEmpty().distinct(),
                expansionIds = expansionIds.orEmpty().distinct(),
                qualityIds = qualityIds.orEmpty().distinct(),
                minProfit = minProfit,
                maxProfit = maxProfit,
                minRoiPercent = minRoiPercent,
                maxRoiPercent = maxRoiPercent,
                minSaleRatePercent = minSaleRatePercent,
                maxSaleRatePercent = maxSaleRatePercent,
                minSoldPerDay = minSoldPerDay,
                maxSoldPerDay = maxSoldPerDay,
                minReagentCost = minReagentCost,
                maxReagentCost = maxReagentCost,
                minOutputPrice = minOutputPrice,
                maxOutputPrice = maxOutputPrice,
                minOutputPriceChangePercent = minOutputPriceChangePercent,
                maxOutputPriceChangePercent = maxOutputPriceChangePercent,
                requireCompleteReagentPricing = requireCompleteReagentPricing,
                includeUnlisted = includeUnlisted,
                reagentItemId = reagentItemId,
                ruleFilter = ruleFilter,
                ownSaleSubject = saleStats.ownSaleSubject(actorSubject.takeIf { context.hasContributedSales }),
                destroy = destroy.takeIf { context.hasDestroyValues },
            )
        val result = craftingSearchRepository.search(request)
        // Profiles and admin crafting rules are keyed by retail recipe/profession ids only.
        val profileSubject = actorSubject.takeIf { context.gameVersion == GameVersion.RETAIL }
        val candidatesByRecipeProfession =
            profileSubject
                ?.let { subject ->
                    profileRepository
                        .findCraftingCandidates(
                            subject,
                            result.rows.mapNotNull(CraftingSqlRow::professionId).toSet(),
                        ).groupBy { candidate -> candidate.professionId to candidate.expansionId }
                }.orEmpty()
        val recipeRulesById =
            profileSubject
                ?.let {
                    recipeCraftingRuleRepository.findByRecipeIds(result.rows.map { it.recipeId }.toSet())
                }.orEmpty()
        val totalPages =
            if (result.totalItems == 0L) {
                0
            } else {
                ((result.totalItems + normalizedPageSize - 1) / normalizedPageSize).toInt()
            }
        return CraftingMarketSearchPage(
            items =
                result.rows.map { row ->
                    CraftingMarketSearchRow(
                        rowId = buildRowId(row),
                        recipeId = row.recipeId,
                        recipe =
                            AuctionMarketRecipe(
                                id = row.recipeId,
                                name = row.recipeName.orEmpty(),
                                mediaUrl = row.recipeMediaUrl,
                                rank = row.recipeRank,
                            ),
                        item =
                            AuctionMarketItem(
                                id = row.craftedItemId,
                                name = row.itemName,
                                mediaUrl = row.itemMediaUrl,
                                quality =
                                    row.qualityId?.let {
                                        AuctionMarketNamedId(
                                            it,
                                            row.qualityName.orEmpty(),
                                            row.qualityType,
                                        )
                                    },
                                itemClass =
                                    row.itemClassId?.let {
                                        AuctionMarketNamedId(
                                            it,
                                            row.itemClassName.orEmpty(),
                                        )
                                    },
                                itemSubclass =
                                    row.itemSubclassId?.let {
                                        AuctionMarketNamedId(
                                            it,
                                            row.itemSubclassName.orEmpty(),
                                        )
                                    },
                                recipe =
                                    AuctionMarketRecipe(
                                        id = row.recipeId,
                                        name = row.recipeName.orEmpty(),
                                        mediaUrl = row.recipeMediaUrl,
                                        rank = row.recipeRank,
                                    ),
                            ),
                        listingKey =
                            AuctionListingKey(
                                bonusKey = row.bonusKey,
                                modifierKey = row.modifierKey,
                                petSpeciesId = row.petSpeciesId,
                            ),
                        professionId = row.professionId,
                        professionName = row.professionName,
                        skillTierName = row.skillTierName,
                        professionCategoryName = row.professionCategoryName,
                        craftedQuantity = row.craftedQuantity,
                        listingQuantity = row.listingQuantity,
                        listingQuantityChangePercent = row.listingQuantityChangePercent,
                        reagentCostCopper = row.reagentCost,
                        outputPriceCopper = row.outputUnitPrice,
                        outputP25PriceCopper = row.outputP25Price,
                        outputP75PriceCopper = row.outputP75Price,
                        outputListingAgeHours = row.outputListingAgeHours,
                        outputNotSelling = row.outputNotSelling,
                        profitCopper = row.profitCopper,
                        depositLoss = row.depositLoss,
                        depositPerUnit = row.depositPerUnit,
                        roiPercent = row.roiPercent,
                        outputPriceChangePercent = row.outputPriceChangePercent,
                        profitChangePercent = row.profitChangePercent,
                        reagentsFullyPriced = row.reagentsFullyPriced,
                        reagentPriceSources = row.reagentPriceSources,
                        outputPriced = row.outputUnitPrice != null,
                        profileFit =
                            row.profileFit(
                                candidatesByRecipeProfession,
                                recipeRulesById,
                                profileSubject != null,
                            ),
                        saleRate = row.saleRate,
                        saleRateSource = row.saleRateSource?.let(CraftingMarketSearchRow.SaleRateSource::forValue),
                        soldPerDay = row.soldPerDay,
                        destroyAction = row.destroy?.action?.let(CraftingMarketSearchRow.DestroyAction::forValue),
                        destroyValue = row.destroy?.value,
                        destroyMargin = row.destroy?.margin,
                        destroySource = row.destroy?.source?.let(CraftingMarketSearchRow.DestroySource::forValue),
                        destroyCasts = row.destroy?.casts,
                    )
                },
            page =
                PageMetadata(
                    page = normalizedPage,
                    pageSize = normalizedPageSize,
                    totalItems = result.totalItems,
                    totalPages = totalPages,
                ),
            sort =
                Sorting(
                    sortBy = normalizedSortBy,
                    sortDirection = Sorting.SortDirection.forValue(normalizedSortDirection),
                ),
        )
    }

    private fun CraftingSqlRow.profileFit(
        candidatesByRecipeProfession: Map<Pair<Int, Int>, List<StoredCraftingProfileCandidate>>,
        recipeRulesById: Map<Int, net.jonasmf.auctionengine.profession.repository.RecipeCraftingRule>,
        authenticated: Boolean,
    ): CraftingProfileFit? {
        if (!authenticated) return null
        val candidates =
            if (professionId == null || expansionId == null) {
                emptyList()
            } else {
                candidatesByRecipeProfession[professionId to expansionId].orEmpty()
            }
        if (candidates.isEmpty()) {
            return CraftingProfileFit(
                state = CraftingProfileFit.State.DEFAULT,
                craftable = null,
                diagnostic = CraftingProfileFit.Diagnostic.NO_MATCHING_PROFILE_DEFAULT,
                alternatives = emptyList(),
            )
        }
        if (!recipeRulesById.containsKey(recipeId)) {
            return heuristicProfileFit(candidates, CraftingProfileFit.Diagnostic.RECIPE_RULES_MISSING)
        }
        val evaluatedCandidates = profileCraftabilityEvaluator.evaluateCandidates(recipeId, candidates)
        if (evaluatedCandidates.isEmpty()) {
            return heuristicProfileFit(candidates, CraftingProfileFit.Diagnostic.TALENT_EFFECTS_MISSING)
        }
        val rankedCandidates =
            evaluatedCandidates
                .sortedWith(
                    compareByDescending<Pair<StoredCraftingProfileCandidate, ProfileCraftabilityEvaluation>> {
                        it.first.predictedQuality
                            ?: -1
                    }.thenByDescending { it.first.skillLevel ?: -1 }
                        .thenBy { it.first.characterName.lowercase() },
                ).map { it.first.toApi() }
        val bestEvaluation = evaluatedCandidates.maxByOrNull { it.second.predictedQuality }?.second
        return CraftingProfileFit(
            state = CraftingProfileFit.State.CONFIGURED,
            craftable = bestEvaluation?.craftable,
            diagnostic = CraftingProfileFit.Diagnostic.PROFILE_EVALUATED,
            bestCandidate = rankedCandidates.first(),
            alternatives = rankedCandidates.drop(1),
        )
    }

    private fun heuristicProfileFit(
        candidates: List<StoredCraftingProfileCandidate>,
        diagnostic: CraftingProfileFit.Diagnostic,
    ): CraftingProfileFit {
        val rankedCandidates = candidates.sortedWith(craftingCandidateOrder).map(StoredCraftingProfileCandidate::toApi)
        return CraftingProfileFit(
            state = CraftingProfileFit.State.CONFIGURED,
            craftable = null,
            diagnostic = diagnostic,
            bestCandidate = rankedCandidates.first(),
            alternatives = rankedCandidates.drop(1),
        )
    }

    fun filters(
        regionCode: String,
        realmSlug: String,
        localeOverride: String?,
    ): AuctionMarketFilterResponse {
        val context = auctionContextService.resolve(regionCode, realmSlug, localeOverride)
        val professionOptions =
            craftingSearchRepository
                .professionOptions(context.localeColumnSuffix, context.gameVersion)
                .map {
                    AuctionMarketFilterOption(
                        id = it.id,
                        label = it.label,
                        parentId = it.parentId,
                    )
                }
        val expansionOptions =
            auctionSearchRepository
                .expansionOptions(context.localeColumnSuffix, context.gameVersion)
                .map {
                    AuctionMarketFilterOption(
                        id = it.id,
                        label = it.label,
                        parentId = it.parentId,
                    )
                }
        val qualityOptions =
            auctionSearchRepository
                .qualityOptions(context.localeColumnSuffix)
                .map {
                    AuctionMarketFilterOption(
                        id = it.id,
                        label = it.label,
                        parentId = it.parentId,
                        qualityType = it.qualityType,
                    )
                }
        return AuctionMarketFilterResponse(
            filters =
                listOf(
                    AuctionMarketFilter(
                        id = "professionIds",
                        label = "Profession",
                        type = AuctionMarketFilter.Type.MULTI_SELECT,
                        options = professionOptions,
                    ),
                    AuctionMarketFilter(
                        id = "expansionIds",
                        label = "Expansion",
                        type = AuctionMarketFilter.Type.MULTI_SELECT,
                        options = expansionOptions,
                    ),
                    AuctionMarketFilter(
                        id = "qualityIds",
                        label = "Quality",
                        type = AuctionMarketFilter.Type.MULTI_SELECT,
                        options = qualityOptions,
                    ),
                    AuctionMarketFilter(
                        id = "profit",
                        label = "Profit",
                        type = AuctionMarketFilter.Type.RANGE,
                        min = null,
                        max = null,
                    ),
                    AuctionMarketFilter(
                        id = "roiPercent",
                        label = "ROI %",
                        type = AuctionMarketFilter.Type.RANGE,
                        min = null,
                        max = null,
                    ),
                    AuctionMarketFilter(
                        id = "saleRatePercent",
                        label = "Sale rate %",
                        type = AuctionMarketFilter.Type.RANGE,
                        min = null,
                        max = null,
                    ),
                    AuctionMarketFilter(
                        id = "soldPerDay",
                        label = "Avg sold/day",
                        type = AuctionMarketFilter.Type.RANGE,
                        min = null,
                        max = null,
                    ),
                    AuctionMarketFilter(
                        id = "reagentCost",
                        label = "Reagent cost",
                        type = AuctionMarketFilter.Type.RANGE,
                        min = null,
                        max = null,
                    ),
                    AuctionMarketFilter(
                        id = "outputPrice",
                        label = "Output price",
                        type = AuctionMarketFilter.Type.RANGE,
                        min = null,
                        max = null,
                    ),
                    AuctionMarketFilter(
                        id = "outputPriceChangePercent",
                        label = "Price trend %",
                        type = AuctionMarketFilter.Type.RANGE,
                        min = null,
                        max = null,
                    ),
                    AuctionMarketFilter(
                        id = "requireCompleteReagentPricing",
                        label = "Complete reagent pricing only",
                        type = AuctionMarketFilter.Type.BOOLEAN,
                    ),
                    AuctionMarketFilter(
                        id = "includeUnlisted",
                        label = "Include recipes without a listing",
                        type = AuctionMarketFilter.Type.BOOLEAN,
                    ),
                ).withOptions() + context.destroyFilters(),
        )
    }

    private fun buildRowId(row: CraftingSqlRow): String =
        "${row.recipeId}|${row.bonusKey}|${row.modifierKey}|${row.petSpeciesId}"

    private fun validateLongRange(
        label: String,
        min: Long?,
        max: Long?,
    ) {
        if (min != null && max != null && min > max) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "$label min must be <= max")
        }
    }

    private fun validateDoubleRange(
        label: String,
        min: Double?,
        max: Double?,
    ) {
        if (min != null && max != null && min > max) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "$label min must be <= max")
        }
    }
}

private val craftingCandidateOrder =
    compareByDescending<StoredCraftingProfileCandidate> { it.skillLevel ?: -1 }
        .thenByDescending { it.allocationCount }
        .thenBy { it.characterName.lowercase() }
        .thenBy { it.characterId }

private fun StoredCraftingProfileCandidate.toApi() =
    CraftingProfileCandidate(
        characterId = characterId,
        characterName = characterName,
        region = region,
        realmName = realmName,
        professionId = professionId,
        allocationCount = allocationCount,
        skillLevel = skillLevel,
        predictedQuality = predictedQuality,
    )
