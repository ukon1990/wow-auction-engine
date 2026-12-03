package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.gamedata.contributedGameVersion
import net.jonasmf.auctionengine.generated.model.AddonSettings
import net.jonasmf.auctionengine.generated.model.ItemSaleStats
import net.jonasmf.auctionengine.generated.model.WorldProfession
import net.jonasmf.auctionengine.generated.model.ItemSaleStats.Source
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToLong

private const val ITEM_CHUNK = 1000

/**
 * Sale rate (sold ÷ posted) and average sale price over 30 days: the player's own, the community's from contributed
 * sales, else TSM's (retail). Community values are per game version for every region (contributed sales carry no
 * region); see [refresh] for how they are computed.
 */
@Service
class SaleStatsService(
    private val repository: SaleStatsRepository,
    private val salvageStats: SalvageStatsRepository,
    @Value("\${wae.addon.min-sale-players:3}") private val minPlayers: Int,
) {
    private val log = LoggerFactory.getLogger(SaleStatsService::class.java)

    fun itemSaleStats(
        itemId: Int,
        gameVersion: String,
        region: String,
        subject: String?,
    ): ItemSaleStats {
        val version = contributedGameVersion(gameVersion)
        val regionName = runCatching { Region.fromString(region).name }.getOrElse { badRequest("Unsupported region") }
        val own = subject?.let { repository.own(it, version.id, itemId) }
        val community = repository.community(version.id, itemId)
        val tsm = if (version == GameVersion.RETAIL) repository.tsm(regionName, itemId) else null
        val stats = ItemSaleStats(Source.NONE, own = own, community = community, minPlayers = minPlayers)
        return when {
            own != null && own.posts >= OWN_MIN_POSTS && repository.preferOwnSaleRates(requireNotNull(subject)) ->
                stats.copy(source = Source.OWN, saleRate = own.saleRate, avgSalePrice = own.avgSalePrice)
            community?.saleRate != null ->
                stats.copy(source = Source.COMMUNITY, saleRate = community.saleRate, avgSalePrice = community.avgSalePrice)
            tsm != null -> stats.copy(source = Source.TSM, saleRate = tsm.first, avgSalePrice = tsm.second)
            else -> stats
        }
    }

    /** [subject] when they prefer their own sale rates (the default), for market and crafting searches. */
    fun ownSaleSubject(subject: String?): String? = subject?.takeIf { repository.preferOwnSaleRates(it) }

    fun settings(subject: String) = AddonSettings(repository.preferOwnSaleRates(subject), repository.worldProfessions(subject))

    /** The World professions [subject] saved; null when they never did. */
    fun worldProfessions(subject: String): List<WorldProfession>? = repository.worldProfessions(subject)

    @Transactional
    fun saveSettings(
        subject: String,
        settings: AddonSettings,
    ): AddonSettings {
        repository.saveSettings(subject, settings.preferOwnSaleRates, settings.worldProfessions)
        return settings(subject)
    }

    /**
     * Runs [change] to the owner's contributions, then refreshes every item their sales touched before or after it
     * and the salvage yield groups they contributed to before or after it.
     */
    fun <T> refreshingOwner(
        subject: String,
        change: () -> T,
    ): T {
        val before = repository.ownerItems(subject)
        val salvageBefore = salvageStats.ownerGroups(subject)
        val result = change()
        val after = repository.ownerItems(subject)
        val salvageAfter = salvageStats.ownerGroups(subject)
        (before.keys + after.keys).forEach { refresh(it, before[it].orEmpty() + after[it].orEmpty()) }
        (salvageBefore.keys + salvageAfter.keys).forEach {
            salvageStats.refresh(it, salvageBefore[it].orEmpty() + salvageAfter[it].orEmpty())
        }
        return result
    }

    /** Nightly, so the 30-day window rolls; salvage yields too, as a safety net. */
    @Transactional
    fun refreshAll() {
        val yields =
            listOf(GameVersion.RETAIL, GameVersion.FOREVER).sumOf {
                refresh(it.id, null)
                salvageStats.refresh(it.id)
            }
        log.info("Refreshed community sale stats and {} salvage yields", yields)
    }

    /**
     * Recomputes [itemIds] (all items when null). Per account: sale rate = sold ÷ posted quantity and average price =
     * quantity-weighted unit price of sales. Per item: the [robustMedian] of each over the accounts, the rate with at
     * least [minPlayers] posting accounts, the price with at least [minPlayers] selling ones; posts counts auctions. Only
     * current-patch sales when enough accounts posted the item in it (see [SaleStatsRepository.playerSales]).
     */
    private fun refresh(
        gameVersionId: Int,
        itemIds: Set<Int>?,
    ) {
        val sinceMs = Instant.now().minus(SALE_WINDOW).toEpochMilli()
        val chunks = itemIds?.sorted()?.chunked(ITEM_CHUNK) ?: listOf(null)
        chunks.forEach { chunk ->
            val rows =
                repository.playerSales(gameVersionId, sinceMs, chunk, minPlayers).groupBy { it.itemId }.map { (itemId, players) ->
                    val priced = players.filter { it.salePriced > 0 }
                    listOf(
                        itemId,
                        players.takeIf { it.size >= minPlayers }?.let { all -> robustMedian(all.map { it.sold.toDouble() / it.posted }) },
                        // A price shows only when enough players sold, so it never reveals one player's prices.
                        priced.takeIf { it.size >= minPlayers }?.let { all -> robustMedian(all.map { it.saleTotal.toDouble() / it.salePriced }) }?.roundToLong(),
                        players.size,
                        players.sumOf { it.auctions },
                        players.first().dataBuild?.scope?.value,
                        players.first().dataBuild?.build,
                    )
                }
            repository.replace(gameVersionId, chunk, rows)
        }
    }
}

/**
 * Median after dropping values outside Tukey's fences (1.5 × the interquartile range beyond the quartiles), so a few
 * players far off the rest cannot pull it; null for no values.
 */
internal fun robustMedian(values: List<Double>): Double? {
    if (values.isEmpty()) return null
    val sorted = values.sorted()
    val q1 = sorted.quantile(0.25)
    val q3 = sorted.quantile(0.75)
    val fence = 1.5 * (q3 - q1)
    return sorted.filter { it in q1 - fence..q3 + fence }.quantile(0.5)
}

/** Linear interpolation between the closest ranks of a sorted list. */
private fun List<Double>.quantile(fraction: Double): Double {
    val position = fraction * (size - 1)
    val low = this[floor(position).toInt()]
    return low + (this[ceil(position).toInt()] - low) * (position - floor(position))
}
