package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.auction.AuctionContextService
import net.jonasmf.auctionengine.auction.AuctionSearchService
import net.jonasmf.auctionengine.auction.CraftingSearchService
import net.jonasmf.auctionengine.auction.parseLocale
import net.jonasmf.auctionengine.auction.repository.AuctionFilterOptionRow
import net.jonasmf.auctionengine.auction.repository.AuctionSearchRepository
import net.jonasmf.auctionengine.auction.repository.CraftingSearchRepository
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Locale
import net.jonasmf.auctionengine.generated.model.DashboardDefinition
import net.jonasmf.auctionengine.generated.model.DashboardField
import net.jonasmf.auctionengine.generated.model.DashboardFieldOption
import net.jonasmf.auctionengine.generated.model.DashboardRows
import net.jonasmf.auctionengine.generated.model.PageMetadata
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException

private const val PAGE_SIZE = 25

@Service
class DashboardService(
    private val auctionContextService: AuctionContextService,
    private val auctionSearchService: AuctionSearchService,
    private val craftingSearchService: CraftingSearchService,
    private val auctionSearchRepository: AuctionSearchRepository,
    private val craftingSearchRepository: CraftingSearchRepository,
    private val dashboardRepository: DashboardRepository,
) {
    /** The field catalogue of [source]; enum options are named in [locale] (default en_GB) for [gameVersion]. */
    fun fields(
        source: String,
        gameVersion: String,
        locale: String?,
    ): List<DashboardField> {
        val fieldSource =
            DashboardDefinition.Source.entries.firstOrNull { it.value == source }
                ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported source")
        val version = GameVersion.fromCode(gameVersion) ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported game version")
        val loc = (locale?.takeIf { it.isNotBlank() }?.let(::parseLocale) ?: Locale.EN_GB).value.lowercase()
        return DASHBOARD_FIELDS.getValue(fieldSource).values.map { field ->
            DashboardField(
                id = field.id,
                type = field.type,
                conditions = field.type.conditions,
                gameVersions = field.gameVersions.map { DashboardField.GameVersions.forValue(it.code) },
                requiresSignIn = field.requiresSignIn,
                sortable = field.sort != null,
                options = options(field.options, loc, version),
            )
        }
    }

    /** Rows of a saved dashboard the viewer may see; any other answers 404. */
    fun savedRows(
        id: Long,
        region: String,
        realmSlug: String,
        locale: String?,
        page: Int,
        viewerSubject: String?,
    ): DashboardRows {
        val stored =
            dashboardRepository.findVisible(id, viewerSubject)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Dashboard not found")
        return rows(stored.dashboard.definition, region, realmSlug, locale, page, viewerSubject)
    }

    fun rows(
        definition: DashboardDefinition,
        region: String,
        realmSlug: String,
        locale: String?,
        page: Int,
        viewerSubject: String?,
    ): DashboardRows {
        val context = auctionContextService.resolve(region, realmSlug, locale)
        val evaluation = evaluateDashboard(definition, context.gameVersion, viewerSubject, context.localeColumnSuffix)
        val source = DashboardRows.Source.forValue(definition.source.value)
        val filter = evaluation.filter ?: return DashboardRows(source, PageMetadata(page, PAGE_SIZE, 0, 0), evaluation.problems)
        return when (definition.source) {
            DashboardDefinition.Source.MARKET ->
                auctionSearchService
                    .search(region, realmSlug, locale, page, PAGE_SIZE, "itemName", evaluation.sortDirection, ruleFilter = filter)
                    .let { DashboardRows(source, it.page, evaluation.problems, marketRows = it.items) }
            DashboardDefinition.Source.CRAFTING ->
                craftingSearchService
                    .search(
                        region,
                        realmSlug,
                        locale,
                        page,
                        PAGE_SIZE,
                        "itemName",
                        evaluation.sortDirection,
                        actorSubject = viewerSubject,
                        ruleFilter = filter,
                    ).let { DashboardRows(source, it.page, evaluation.problems, craftingRows = it.items) }
        }
    }

    private fun options(
        options: FieldOptions?,
        loc: String,
        gameVersion: GameVersion,
    ): List<DashboardFieldOption> =
        when (options) {
            null -> emptyList()
            FieldOptions.QUALITY -> auctionSearchRepository.qualityOptions(loc).toOptions()
            FieldOptions.ITEM_CLASS -> auctionSearchRepository.itemClassOptions(loc).toOptions()
            FieldOptions.ITEM_SUBCLASS -> auctionSearchRepository.itemSubclassOptions(loc, byInternalId = true).toOptions()
            FieldOptions.EXPANSION -> auctionSearchRepository.expansionOptions(loc, gameVersion).toOptions()
            FieldOptions.PROFESSION -> craftingSearchRepository.professionOptions(loc, gameVersion).toOptions()
            FieldOptions.KNOWN -> KNOWN_VALUES.keys.map { DashboardFieldOption(it, it) } // labelled by the frontend
        }
}

private fun List<AuctionFilterOptionRow>.toOptions() = map { DashboardFieldOption(it.id, it.label, it.parentId) }
