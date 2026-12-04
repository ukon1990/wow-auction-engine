package net.jonasmf.auctionengine.auction.repository

import net.jonasmf.auctionengine.constant.GameVersion
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import kotlin.math.roundToLong

/** The addon's default when the sale rate is unknown. */
private const val UNKNOWN_SALE_RATE = 0.5

/** Median over contributors of the auction deposit per unit of [itemId] (`contrib_item_deposit`); null when unknown. */
internal fun depositPerUnitSql(
    gameVersion: GameVersion,
    itemId: String,
) = "(SELECT MEDIAN(d.deposit) OVER () FROM contrib_item_deposit d " +
    "WHERE d.game_version_id = ${gameVersion.id} AND d.item_id = $itemId LIMIT 1)"

/**
 * The addon's `FlipLogic.ExpectedDepositLoss` in whole copper; its `saleChance` is our sale rate (sold ÷ posted). A
 * posting is made 1 ÷ rate times per sale and each unsold one forfeits [deposit]: deposit × (1 − rate) ÷ rate, the
 * rate at most 1 and [UNKNOWN_SALE_RATE] when unknown or not above 0. No known deposit loses nothing.
 */
internal fun depositLossSql(
    deposit: String,
    saleRate: String,
): String {
    val rate = "LEAST(1, IF($saleRate > 0, $saleRate, $UNKNOWN_SALE_RATE))"
    return "COALESCE(CAST(ROUND($deposit * (1 - $rate) / $rate) AS SIGNED), 0)"
}

/** [depositLossSql] for [quantity] units of [depositPerUnit]. */
internal fun expectedDepositLoss(
    depositPerUnit: Double?,
    quantity: Int,
    saleRate: Double?,
): Long {
    val rate = saleRate?.takeIf { it > 0 }?.coerceAtMost(1.0) ?: UNKNOWN_SALE_RATE
    return depositPerUnit?.let { (it * quantity * (1 - rate) / rate).roundToLong() } ?: 0
}

@Repository
class DepositLossRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    /** [depositPerUnitSql] of [itemId]. */
    fun depositPerUnit(
        gameVersion: GameVersion,
        itemId: Int,
    ): Double? = jdbcTemplate.queryForObject("SELECT ${depositPerUnitSql(gameVersion, "$itemId")}", Double::class.javaObjectType)
}
