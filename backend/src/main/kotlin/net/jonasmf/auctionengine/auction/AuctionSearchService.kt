package net.jonasmf.auctionengine.auction

import io.micrometer.observation.annotation.Observed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.jonasmf.auctionengine.constant.Locale
import net.jonasmf.auctionengine.generated.model.AuctionListingKey
import net.jonasmf.auctionengine.generated.model.AuctionMarketFactionPrice
import net.jonasmf.auctionengine.generated.model.AuctionMarketFilter
import net.jonasmf.auctionengine.generated.model.AuctionMarketFilterOption
import net.jonasmf.auctionengine.generated.model.AuctionMarketFilterResponse
import net.jonasmf.auctionengine.generated.model.AuctionMarketItem
import net.jonasmf.auctionengine.generated.model.AuctionMarketMetrics
import net.jonasmf.auctionengine.generated.model.AuctionMarketNamedId
import net.jonasmf.auctionengine.generated.model.AuctionMarketRecipe
import net.jonasmf.auctionengine.generated.model.AuctionMarketSearchPage
import net.jonasmf.auctionengine.generated.model.AuctionMarketSearchRow
import net.jonasmf.auctionengine.addon.SaleStatsService
import net.jonasmf.auctionengine.config.authenticatedSubject
import net.jonasmf.auctionengine.generated.model.PageMetadata
import net.jonasmf.auctionengine.generated.model.Sorting
import net.jonasmf.auctionengine.auction.repository.AuctionRow
import net.jonasmf.auctionengine.auction.repository.AuctionSearchRepository
import net.jonasmf.auctionengine.auction.repository.AuctionSearchRequest
import net.jonasmf.auctionengine.auction.repository.RuleFilter
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

private data class FiltersRepositoryRows(
    val qualityOptions: List<AuctionMarketFilterOption>,
    val itemClassOptions: List<AuctionMarketFilterOption>,
    val itemSubclassOptions: List<AuctionMarketFilterOption>,
    val expansionOptions: List<AuctionMarketFilterOption>,
)

private data class FiltersCacheKey(
    val regionCode: String,
    val realmSlug: String,
    val locale: Locale,
    val selectedConnectedRealmId: Int,
    val selectedDate: LocalDate,
    val selectedHour: Int,
    val commodityConnectedRealmId: Int,
    val commodityDate: LocalDate,
    val commodityHour: Int,
    /** A newly discovered house of the Forever ruleset adds the cross-faction filter. */
    val factionHouseCount: Int,
)

private data class CachedFiltersResponse(
    val response: AuctionMarketFilterResponse,
    val expiresAt: Instant,
)

@Service
class AuctionSearchService(
    private val auctionContextService: AuctionContextService,
    private val auctionSearchRepository: AuctionSearchRepository,
    private val saleStats: SaleStatsService,
) {
    private val log = LoggerFactory.getLogger(AuctionSearchService::class.java)

    @Observed(name = "auction.search")
    fun search(
        regionCode: String,
        realmSlug: String,
        localeOverride: String?,
        page: Int,
        pageSize: Int,
        sortBy: String,
        sortDirection: String,
        query: String? = null,
        qualityIds: List<Int>? = null,
        itemClassIds: List<Int>? = null,
        itemSubclassIds: List<Int>? = null,
        expansionIds: List<Int>? = null,
        recipeOnly: Boolean? = null,
        minPrice: Long? = null,
        maxPrice: Long? = null,
        minQuantity: Long? = null,
        maxQuantity: Long? = null,
        minSaleRatePercent: Double? = null,
        maxSaleRatePercent: Double? = null,
        minSoldPerDay: Double? = null,
        maxSoldPerDay: Double? = null,
        ruleFilter: RuleFilter? = null,
        factionDeal: String? = null,
        minFactionGapPercent: Double? = null,
        destroy: String? = null,
    ): AuctionMarketSearchPage {
        validateRange("price", minPrice, maxPrice)
        validateRange("quantity", minQuantity, maxQuantity)
        validateDoubleRange("saleRatePercent", minSaleRatePercent, maxSaleRatePercent)
        validateDoubleRange("soldPerDay", minSoldPerDay, maxSoldPerDay)

        val totalStartNanos = System.nanoTime()
        val resolveContextStartNanos = System.nanoTime()
        val context = auctionContextService.resolve(regionCode, realmSlug, localeOverride)
        val resolveContextMs = elapsedMs(resolveContextStartNanos)
        val normalizedPage = page.coerceAtLeast(0)
        val normalizedPageSize = pageSize.coerceIn(1, 100)
        val otherHouses = context.factionHouses.filterNot { it.selected }
        val normalizedSortBy =
            allowedSorts.firstOrNull {
                it == sortBy && (it != "factionGap" || otherHouses.isNotEmpty()) && (it != "destroyMargin" || context.hasDestroyValues)
            } ?: "itemName"
        val normalizedSortDirection = if (sortDirection.equals("desc", ignoreCase = true)) "desc" else "asc"
        val request =
            AuctionSearchRequest(
                gameVersion = context.gameVersion,
                tsmRegion = context.tsmRegion,
                selectedConnectedRealmId = context.selectedSnapshot.connectedRealmId,
                selectedDate = context.selectedSnapshot.date,
                selectedHour = context.selectedSnapshot.hour,
                commodityConnectedRealmId = context.commoditySnapshot.connectedRealmId,
                commodityDate = context.commoditySnapshot.date,
                commodityHour = context.commoditySnapshot.hour,
                localeColumnSuffix = context.localeColumnSuffix,
                page = normalizedPage,
                pageSize = normalizedPageSize,
                sortBy = normalizedSortBy,
                sortDirection = normalizedSortDirection,
                query = query,
                qualityIds = qualityIds.orEmpty().distinct(),
                itemClassIds = itemClassIds.orEmpty().distinct(),
                itemSubclassIds = itemSubclassIds.orEmpty().distinct(),
                expansionIds = expansionIds.orEmpty().distinct(),
                recipeOnly = recipeOnly,
                minPrice = minPrice,
                maxPrice = maxPrice,
                minQuantity = minQuantity,
                maxQuantity = maxQuantity,
                minSaleRatePercent = minSaleRatePercent,
                maxSaleRatePercent = maxSaleRatePercent,
                minSoldPerDay = minSoldPerDay,
                maxSoldPerDay = maxSoldPerDay,
                ruleFilter = ruleFilter,
                factionHouseIds = otherHouses.map { it.connectedRealmId },
                factionDeal = factionDeal?.lowercase()?.takeIf { it == "buy" || it == "sell" },
                minFactionGapPercent = (minFactionGapPercent ?: DEFAULT_FACTION_GAP_PERCENT).coerceAtLeast(0.0),
                ownSaleSubject = saleStats.ownSaleSubject(authenticatedSubject().takeIf { context.hasContributedSales }),
                destroy = destroy.takeIf { context.hasDestroyValues },
            )
        val repositoryStartNanos = System.nanoTime()
        val result = auctionSearchRepository.search(request)
        val repositoryMs = elapsedMs(repositoryStartNanos)
        val totalPages =
            if (result.totalItems == 0L) {
                0
            } else {
                ((result.totalItems + normalizedPageSize - 1) / normalizedPageSize).toInt()
            }

        val mappingStartNanos = System.nanoTime()
        val response =
            AuctionMarketSearchPage(
                items =
                    result.rows.map { row ->
                        AuctionMarketSearchRow(
                            item =
                                AuctionMarketItem(
                                    id = row.itemId,
                                    name = row.itemName,
                                    mediaUrl = row.itemMediaUrl,
                                    rank = row.itemRank,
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
                                        row.recipeId?.let {
                                            AuctionMarketRecipe(
                                                id = it,
                                                name = row.recipeName.orEmpty(),
                                                mediaUrl = row.recipeMediaUrl,
                                                rank = row.recipeRank,
                                            )
                                        },
                                ),
                            preferredScope = if (row.commodity) "commodity" else "realm",
                            listingPrice = row.price,
                            listingQuantity = row.quantity,
                            commodityOnly = row.commodity,
                            listingKey = AuctionListingKey(row.bonusKey, row.modifierKey, row.petSpeciesId),
                            selectedRealm = context.selectedSnapshot.toMetrics(row.takeUnless { it.commodity }),
                            commodity = context.commoditySnapshot.toMetrics(row.takeIf { it.commodity }),
                            saleRate = row.saleRate,
                            saleRateSource = row.saleRateSource?.let(AuctionMarketSearchRow.SaleRateSource::forValue),
                            soldPerDay = row.soldPerDay,
                            priceChangePercent = changePercent(row.price, row.previousPrice),
                            quantityChangePercent = changePercent(row.quantity, row.previousQuantity),
                            tsmMarketValue = row.tsmMarketValue,
                            tsmHistorical = row.tsmHistorical,
                            usualPrice = row.usualPrice,
                            vendorSellPrice = row.vendorSellPrice,
                            factionPrices =
                                otherHouses.zip(row.factionPrices) { house, price ->
                                    AuctionMarketFactionPrice(
                                        faction = AuctionMarketFactionPrice.Faction.forValue(house.faction.slug),
                                        realmSlug = house.slug,
                                        selected = false,
                                        price = price,
                                    )
                                }.takeIf { otherHouses.isNotEmpty() },
                            factionGapPercent = row.factionGapPercent,
                            destroyAction = row.destroy?.action?.let(AuctionMarketSearchRow.DestroyAction::forValue),
                            destroyValue = row.destroy?.value,
                            destroyMargin = row.destroy?.margin,
                            destroySource = row.destroy?.source?.let(AuctionMarketSearchRow.DestroySource::forValue),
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
        val mappingMs = elapsedMs(mappingStartNanos)
        log.info(
            "Auction market search service completed in {}ms (correlationId={} resolveContext={}ms repository={}ms mapping={}ms region={} realmSlug={} page={} pageSize={} totalItems={} returnedRows={})",
            elapsedMs(totalStartNanos),
            correlationId(),
            resolveContextMs,
            repositoryMs,
            mappingMs,
            regionCode,
            realmSlug,
            normalizedPage,
            normalizedPageSize,
            result.totalItems,
            result.rows.size,
        )
        return response
    }

    fun filters(
        regionCode: String,
        realmSlug: String,
        localeOverride: String?,
    ): AuctionMarketFilterResponse {
        val totalStartNanos = System.nanoTime()
        val resolveContextStartNanos = System.nanoTime()
        val context = auctionContextService.resolve(regionCode, realmSlug, localeOverride)
        val resolveContextMs = elapsedMs(resolveContextStartNanos)
        val cacheKey = buildFiltersCacheKey(regionCode, realmSlug, context)
        val now = Instant.now()
        filtersCache[cacheKey]?.takeIf { now.isBefore(it.expiresAt) }?.let { cached ->
            log.info(
                "Auction market filters service cache hit in {}ms (correlationId={} region={} realmSlug={} locale={})",
                elapsedMs(totalStartNanos),
                correlationId(),
                regionCode,
                realmSlug,
                context.locale.value,
            )
            return cached.response
        }
        filtersCache.entries.removeIf { now.isAfter(it.value.expiresAt) }
        val request =
            AuctionSearchRequest(
                gameVersion = context.gameVersion,
                tsmRegion = context.tsmRegion,
                selectedConnectedRealmId = context.selectedSnapshot.connectedRealmId,
                selectedDate = context.selectedSnapshot.date,
                selectedHour = context.selectedSnapshot.hour,
                commodityConnectedRealmId = context.commoditySnapshot.connectedRealmId,
                commodityDate = context.commoditySnapshot.date,
                commodityHour = context.commoditySnapshot.hour,
                localeColumnSuffix = context.localeColumnSuffix,
                page = 0,
                pageSize = 1,
                sortBy = "itemName",
                sortDirection = "asc",
                query = null,
                qualityIds = emptyList(),
                itemClassIds = emptyList(),
                itemSubclassIds = emptyList(),
                expansionIds = emptyList(),
                recipeOnly = null,
                minPrice = null,
                maxPrice = null,
                minQuantity = null,
                maxQuantity = null,
                minSaleRatePercent = null,
                maxSaleRatePercent = null,
                minSoldPerDay = null,
                maxSoldPerDay = null,
            )
        val mdcSnapshot = MDC.getCopyOfContextMap()
        val parallelStartNanos = System.nanoTime()
        val filterRows =
            runBlocking {
                coroutineScope {
                    val qualityDef =
                        async {
                            withAuctionMdc(mdcSnapshot) {
                                auctionSearchRepository.qualityOptions(request).toDtoOptions()
                            }
                        }
                    val itemClassDef =
                        async {
                            withAuctionMdc(mdcSnapshot) {
                                auctionSearchRepository.itemClassOptions(request.localeColumnSuffix).toDtoOptions()
                            }
                        }
                    val itemSubclassDef =
                        async {
                            withAuctionMdc(mdcSnapshot) {
                                auctionSearchRepository.itemSubclassOptions(request.localeColumnSuffix).toDtoOptions()
                            }
                        }
                    val expansionDef =
                        async {
                            withAuctionMdc(mdcSnapshot) {
                                auctionSearchRepository
                                    .expansionOptions(context.localeColumnSuffix, context.gameVersion)
                                    .toDtoOptions()
                            }
                        }
                    FiltersRepositoryRows(
                        qualityOptions = qualityDef.await(),
                        itemClassOptions = itemClassDef.await(),
                        itemSubclassOptions = itemSubclassDef.await(),
                        expansionOptions = expansionDef.await(),
                    )
                }
            }
        val qualityOptions = filterRows.qualityOptions
        val itemClassOptions = filterRows.itemClassOptions
        val itemSubclassOptions = filterRows.itemSubclassOptions
        val expansionOptions = filterRows.expansionOptions
        val parallelFiltersMs = elapsedMs(parallelStartNanos)

        val response =
            AuctionMarketFilterResponse(
                filters =
                    listOf(
                        AuctionMarketFilter(
                            id = "price",
                            label = "Price",
                            type = AuctionMarketFilter.Type.RANGE,
                            min = null,
                            max = null,
                        ),
                        AuctionMarketFilter(
                            id = "quantity",
                            label = "Quantity",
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
                            id = "qualityIds",
                            label = "Quality",
                            type = AuctionMarketFilter.Type.MULTI_SELECT,
                            options = qualityOptions,
                        ),
                        AuctionMarketFilter(
                            id = "itemClassIds",
                            label = "Item Class",
                            type = AuctionMarketFilter.Type.MULTI_SELECT,
                            options = itemClassOptions,
                        ),
                        AuctionMarketFilter(
                            id = "itemSubclassIds",
                            label = "Item Subclass",
                            type = AuctionMarketFilter.Type.MULTI_SELECT,
                            options = itemSubclassOptions,
                        ),
                        AuctionMarketFilter(
                            id = "expansionIds",
                            label = "Expansion",
                            type = AuctionMarketFilter.Type.MULTI_SELECT,
                            options = expansionOptions,
                        ),
                        AuctionMarketFilter(
                            id = "recipeOnly",
                            label = "Has Recipe",
                            type = AuctionMarketFilter.Type.BOOLEAN,
                        ),
                    ).withOptions() + factionDealFilters(context) + context.destroyFilters(),
            )
        log.info(
            "Auction market filters service completed in {}ms (correlationId={} resolveContext={}ms parallelFilters={}ms region={} realmSlug={} qualityOptionsCount={} itemClassOptionsCount={} itemSubclassOptionsCount={} expansionOptionsCount={})",
            elapsedMs(totalStartNanos),
            correlationId(),
            resolveContextMs,
            parallelFiltersMs,
            regionCode,
            realmSlug,
            qualityOptions.size,
            itemClassOptions.size,
            itemSubclassOptions.size,
            expansionOptions.size,
        )
        filtersCache[cacheKey] = CachedFiltersResponse(response, now.plus(filtersCacheTtl))
        return response
    }

    /** Cross-faction deal filter for WoW Forever houses that have another house in their ruleset. */
    private fun factionDealFilters(context: AuctionContext): List<AuctionMarketFilter> =
        if (context.factionHouses.size < 2) {
            emptyList()
        } else {
            listOf(
                AuctionMarketFilter(
                    id = "factionDeal",
                    label = "Cross-faction",
                    type = AuctionMarketFilter.Type.SELECT,
                    options =
                        listOf(
                            AuctionMarketFilterOption(id = "buy", label = "Cheaper elsewhere"),
                            AuctionMarketFilterOption(id = "sell", label = "Dearer elsewhere"),
                        ),
                ),
            )
        }

    private fun validateRange(
        label: String,
        min: Long?,
        max: Long?,
    ) {
        if (min != null && max != null && min > max) {
            throw ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Invalid $label range: min must be less than or equal to max",
            )
        }
    }

    private fun validateDoubleRange(
        label: String,
        min: Double?,
        max: Double?,
    ) {
        if (min != null && max != null && min > max) {
            throw ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Invalid $label range: min must be less than or equal to max",
            )
        }
    }

    private fun changePercent(
        current: Long,
        previous: Long?,
    ): Double? = previous?.takeIf { it > 0 }?.let { (current - it) * 100.0 / it }

    /** [row] is the listing when it belongs to this snapshot's auction house, else null. */
    private fun AuctionSnapshot.toMetrics(row: AuctionRow?): AuctionMarketMetrics =
        AuctionMarketMetrics(
            connectedRealmId = connectedRealmId,
            timestamp = timestamp,
            date = date,
            hourOfDay = hour,
            price = row?.price,
            p25Price = row?.p25Price,
            p75Price = row?.p75Price,
            quantity = row?.quantity,
        )

    private fun List<net.jonasmf.auctionengine.auction.repository.AuctionFilterOptionRow>.toDtoOptions():
        List<AuctionMarketFilterOption> =
        map {
            AuctionMarketFilterOption(
                id = it.id,
                label = it.label,
                parentId = it.parentId,
                qualityType = it.qualityType,
            )
        }

    private fun elapsedMs(startNanos: Long): Long = (System.nanoTime() - startNanos) / 1_000_000

    private fun correlationId(): String = MDC.get("correlationId") ?: "-"

    private fun buildFiltersCacheKey(
        regionCode: String,
        realmSlug: String,
        context: AuctionContext,
    ): FiltersCacheKey =
        FiltersCacheKey(
            regionCode = regionCode.lowercase(),
            realmSlug = realmSlug.lowercase(),
            locale = context.locale,
            selectedConnectedRealmId = context.selectedSnapshot.connectedRealmId,
            selectedDate = context.selectedSnapshot.date,
            selectedHour = context.selectedSnapshot.hour,
            commodityConnectedRealmId = context.commoditySnapshot.connectedRealmId,
            commodityDate = context.commoditySnapshot.date,
            commodityHour = context.commoditySnapshot.hour,
            factionHouseCount = context.factionHouses.size,
        )

    private suspend fun <T> withAuctionMdc(
        mdc: Map<String, String>?,
        block: () -> T,
    ): T =
        withContext(Dispatchers.IO) {
            val previous = MDC.getCopyOfContextMap()
            try {
                if (mdc != null) {
                    MDC.setContextMap(mdc)
                } else {
                    MDC.clear()
                }
                block()
            } finally {
                if (previous != null) {
                    MDC.setContextMap(previous)
                } else {
                    MDC.clear()
                }
            }
        }

    companion object {
        private const val DEFAULT_FACTION_GAP_PERCENT = 10.0
        private val filtersCacheTtl: Duration = Duration.ofSeconds(30)
        private val allowedSorts =
            setOf(
                "itemName",
                "quality",
                "itemClass",
                "itemSubclass",
                "selectedPrice",
                "commodityPrice",
                "selectedQuantity",
                "commodityQuantity",
                "saleRate",
                "soldPerDay",
                "factionGap",
                "destroyMargin",
            )
    }

    private val filtersCache: MutableMap<FiltersCacheKey, CachedFiltersResponse> = ConcurrentHashMap()
}
