package net.jonasmf.auctionengine.auction

import net.jonasmf.auctionengine.generated.api.CraftingMarketApi
import net.jonasmf.auctionengine.generated.model.AuctionMarketFilterResponse
import net.jonasmf.auctionengine.generated.model.CraftingMarketSearchPage
import net.jonasmf.auctionengine.auction.CraftingSearchService
import org.springframework.http.ResponseEntity
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.web.bind.annotation.RestController

@RestController
class CraftingController(
    private val craftingSearchService: CraftingSearchService,
) : CraftingMarketApi {
    override suspend fun filters(
        region: String,
        realmSlug: String,
        locale: String?,
    ): ResponseEntity<AuctionMarketFilterResponse> =
        ResponseEntity.ok(
            craftingSearchService.filters(
                regionCode = region,
                realmSlug = realmSlug,
                localeOverride = locale,
            ),
        )

    override suspend fun search(
        region: String,
        realmSlug: String,
        locale: String?,
        page: Int,
        pageSize: Int,
        sortBy: String,
        sortDirection: String,
        query: String?,
        professionIds: List<Int>?,
        expansionIds: List<Int>?,
        qualityIds: List<Int>?,
        minProfit: Long?,
        maxProfit: Long?,
        minRoiPercent: Double?,
        maxRoiPercent: Double?,
        minSaleRatePercent: Double?,
        maxSaleRatePercent: Double?,
        minSoldPerDay: Double?,
        maxSoldPerDay: Double?,
        minReagentCost: Long?,
        maxReagentCost: Long?,
        minOutputPrice: Long?,
        maxOutputPrice: Long?,
        minOutputPriceChangePercent: Double?,
        maxOutputPriceChangePercent: Double?,
        requireCompleteReagentPricing: Boolean,
        reagentItemId: Int?,
        includeUnlisted: Boolean,
    ): ResponseEntity<CraftingMarketSearchPage> =
        ResponseEntity.ok(
            craftingSearchService.search(
                regionCode = region,
                realmSlug = realmSlug,
                localeOverride = locale,
                page = page,
                pageSize = pageSize,
                sortBy = sortBy,
                sortDirection = sortDirection,
                query = query,
                professionIds = professionIds,
                expansionIds = expansionIds,
                qualityIds = qualityIds,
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
                reagentItemId = reagentItemId,
                includeUnlisted = includeUnlisted,
                actorSubject = authenticatedSubject(),
            ),
        )
}

internal fun authenticatedSubject(): String? =
    (SecurityContextHolder.getContext().authentication as? JwtAuthenticationToken)?.token?.subject
