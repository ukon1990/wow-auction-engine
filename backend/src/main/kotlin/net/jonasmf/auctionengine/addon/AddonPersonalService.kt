package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.admin.expansion.AdminExpansionRepository
import net.jonasmf.auctionengine.auction.snapshot.CommodityRealms
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.generated.model.AddonDataExport
import net.jonasmf.auctionengine.generated.model.AddonImport
import net.jonasmf.auctionengine.generated.model.AddonInventory
import net.jonasmf.auctionengine.generated.model.AddonItemSummary
import net.jonasmf.auctionengine.generated.model.AddonLedgerPage
import net.jonasmf.auctionengine.generated.model.AddonLedgerPageEventsInner
import net.jonasmf.auctionengine.generated.model.AddonPersonalSection
import net.jonasmf.auctionengine.generated.model.AddonProfit
import net.jonasmf.auctionengine.generated.model.AddonProfitDaysInner
import net.jonasmf.auctionengine.generated.model.AddonProfitItemsInner
import org.slf4j.LoggerFactory
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import java.time.Clock
import java.time.LocalDate
import java.time.OffsetDateTime

private const val MILLIS_PER_DAY = 86_400_000L
private const val ITEM_SUMMARY_DAYS = 30

/** The private part of an upload: storing it and the owner's inventory, ledger, profit and item summary. */
@Service
class AddonPersonalService(
    private val importRepository: AddonImportRepository,
    private val personalRepository: AddonPersonalRepository,
    private val dataRepository: AddonDataRepository,
    private val exportRepository: AddonExportRepository,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(AddonPersonalService::class.java)

    @Transactional
    fun store(
        subject: String,
        importId: Long,
        section: AddonPersonalSection,
    ) {
        val import = importRepository.find(subject, importId) ?: notFound()
        if (import.status != AddonImport.Status.UPLOADING) throw ResponseStatusException(HttpStatus.CONFLICT, "Import is not uploading")
        if (!import.personal) badRequest("The import is not personal")
        val characterIds = personalRepository.characterIds(importId)
        val keys =
            section.holdings.map { it.character } + section.ledgerEvents.map { it.character } + section.income.map { it.character } +
                section.salvageLog.orEmpty().map { it.character }
        if (!characterIds.keys.containsAll(keys)) badRequest("Every character must be one of the import's characters")
        val gameVersion = requireNotNull(GameVersion.fromCode(import.gameVersion.value))
        val counts = personalRepository.store(importId, subject, gameVersion.id, section, characterIds)
        log.info("Stored personal section of addon import {} {}", importId, counts)
    }

    fun inventory(
        subject: String,
        gameVersion: String,
        character: String?,
    ): AddonInventory {
        val scope = scope(subject, gameVersion)
        val latest =
            dataRepository.latestImport(subject, scope.gameVersionId)
                ?: return AddonInventory(emptyList(), emptyList(), totalValue = 0, money = 0, itemCount = 0, unpricedCount = 0)
        val characters = dataRepository.characters(latest.id)
        val items = dataRepository.inventoryItems(latest.id, character, CommodityRealms.idFor(Region.fromString(latest.region)), scope)
        return AddonInventory(
            characters = characters,
            items = items,
            totalValue = items.sumOf { it.value ?: 0 },
            money = characters.filter { character == null || it.key == character }.sumOf { it.money },
            itemCount = items.size,
            unpricedCount = items.count { it.value == null },
            importedAt = latest.completedAt,
        )
    }

    fun ledger(
        subject: String,
        gameVersion: String,
        days: Int,
        kinds: List<String>?,
        character: String?,
        itemId: Int?,
        page: Int,
        pageSize: Int,
    ): AddonLedgerPage {
        val scope = scope(subject, gameVersion)
        val wanted = kinds.orEmpty().map { kind -> AddonLedgerPageEventsInner.Kind.entries.firstOrNull { it.value == kind }?.value ?: badRequest("Unknown kind: $kind") }
        val filter = LedgerFilter(sinceMs(days), wanted, character, itemId)
        val kindCounts = dataRepository.ledgerKindCounts(scope, filter)
        return AddonLedgerPage(
            events = dataRepository.ledgerEvents(scope, filter, page, pageSize),
            total = kindCounts.filterKeys { wanted.isEmpty() || it in wanted }.values.sum(),
            kindCounts = kindCounts,
            characters = dataRepository.ledgerCharacters(scope),
        )
    }

    fun profit(
        subject: String,
        gameVersion: String,
        days: Int,
    ): AddonProfit {
        val scope = scope(subject, gameVersion)
        val fromDay = fromDay(days)
        val income = dataRepository.latestImport(subject, scope.gameVersionId)?.let { dataRepository.income(it.id, fromDay) }.orEmpty()
        val items =
            dataRepository.itemTrades(scope, sinceMs(days)).map {
                AddonProfitItemsInner(
                    itemId = it.itemId,
                    name = it.name,
                    quality = it.quality,
                    mediaUrl = it.mediaUrl,
                    sold = it.sold,
                    bought = it.bought,
                    posted = it.posted,
                    profit = it.saleNet - it.buyTotal,
                    avgSale = it.saleTotal.averageOver(it.salePriced),
                    avgBuy = it.buyTotal.averageOver(it.buyPriced),
                    saleRate = it.saleRate(),
                )
            }
        val totalIncome = income.sumOf { it.gain }
        val totalSpent = income.sumOf { it.spend }
        return AddonProfit(
            income = totalIncome,
            spent = totalSpent,
            profit = totalIncome - totalSpent,
            incomeBySource = income.groupBy { it.source }.mapValues { (_, rows) -> rows.sumOf { it.gain } },
            spentBySource = income.groupBy { it.source }.mapValues { (_, rows) -> rows.sumOf { it.spend } },
            days =
                income.groupBy { it.day }.map { (day, rows) ->
                    AddonProfitDaysInner(LocalDate.ofEpochDay(day.toLong()), rows.sumOf { it.gain }, rows.sumOf { it.spend })
                },
            items = items.sortedByDescending { it.profit },
        )
    }

    fun itemSummary(
        subject: String,
        gameVersion: String,
        itemId: Int,
    ): AddonItemSummary {
        val scope = scope(subject, gameVersion)
        val (inStock, characters) = dataRepository.latestImport(subject, scope.gameVersionId)?.let { dataRepository.stock(it.id, itemId) } ?: (0 to 0)
        val trades = dataRepository.itemTrades(scope, sinceMs(ITEM_SUMMARY_DAYS), itemId).firstOrNull()
        return AddonItemSummary(
            inStock = inStock,
            characters = characters,
            sold = trades?.sold ?: 0,
            bought = trades?.bought ?: 0,
            posted = trades?.posted ?: 0,
            avgSale = trades?.let { it.saleTotal.averageOver(it.salePriced) },
            avgBuy = trades?.let { it.buyTotal.averageOver(it.buyPriced) },
            saleRate = trades?.saleRate(),
            salvage = dataRepository.salvage(scope, itemId),
        )
    }

    /**
     * The caller's newest complete personal import of [gameVersion] (characters, holdings, warband bank, income) and
     * every ledger and salvage entry kept for them, in the upload's shapes.
     */
    @Transactional(readOnly = true)
    fun export(
        subject: String,
        gameVersion: String,
    ): AddonDataExport {
        val scope = scope(subject, gameVersion)
        val latest = dataRepository.latestImport(subject, scope.gameVersionId) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "No personal import")
        val rows = exportRepository.export(latest.id, subject, scope.gameVersionId)
        return AddonDataExport(
            gameVersion = AddonDataExport.GameVersion.forValue(gameVersion),
            region = AddonDataExport.Region.forValue(latest.region),
            exportedAt = OffsetDateTime.now(clock),
            importId = latest.id,
            uploadedAt = checkNotNull(latest.completedAt) { "Readable import ${latest.id} has no completion time" },
            deviceId = latest.deviceId,
            deviceName = latest.deviceName,
            characters = rows.characters,
            personal = rows.personal,
        )
    }

    private fun scope(
        subject: String,
        gameVersion: String,
    ): AddonReadScope {
        val version = GameVersion.fromCode(gameVersion)?.takeIf { it != GameVersion.CLASSIC } ?: badRequest("Unsupported game version: $gameVersion")
        return AddonReadScope(subject, version.id, AdminExpansionRepository.resolveLocaleColumnSuffix(LocaleContextHolder.getLocale().toString()))
    }

    /** First day (days since epoch, UTC) of a period of [days] days ending today. */
    private fun fromDay(days: Int): Int = LocalDate.now(clock).toEpochDay().toInt() - days + 1

    private fun sinceMs(days: Int): Long = fromDay(days) * MILLIS_PER_DAY
}

private fun Long.averageOver(quantity: Int): Long? = if (quantity > 0) this / quantity else null

private fun ItemTradeRow.saleRate(): Double? = if (posted > 0) sold.toDouble() / posted else null
