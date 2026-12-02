package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.generated.model.DashboardDefinition
import net.jonasmf.auctionengine.generated.model.DashboardDefinition.Source
import net.jonasmf.auctionengine.generated.model.DashboardRequest
import net.jonasmf.auctionengine.generated.model.DashboardRule
import net.jonasmf.auctionengine.generated.model.DashboardRule.Condition
import net.jonasmf.auctionengine.generated.model.DashboardRuleGroup
import net.jonasmf.auctionengine.generated.model.DashboardRuleTarget
import net.jonasmf.auctionengine.generated.model.DashboardSort
import net.jonasmf.auctionengine.generated.model.DashboardSort.Direction
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.jdbc.core.ConnectionCallback
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.sql.Connection

/** The item class id of trade goods ("Tradeskill"), the same in every game version. */
private const val TRADE_GOODS_CLASS = "7"

private fun rule(
    field: String,
    condition: Condition,
    value: String,
) = DashboardRule(field, condition, DashboardRuleTarget(value = value))

private fun fieldRule(
    field: String,
    condition: Condition,
    target: String,
    percent: Int? = null,
) = DashboardRule(field, condition, DashboardRuleTarget(field = target, percent = percent))

private fun preset(
    title: String,
    description: String,
    source: Source,
    rules: List<DashboardRule>,
    columns: List<String>,
    sort: DashboardSort,
) = DashboardRequest(
    title = title,
    description = description,
    tags = listOf(source.value),
    isPublic = true,
    isHidden = false,
    definition = DashboardDefinition(source, listOf(DashboardRuleGroup(rules)), columns, sort),
)

private val PROFITABLE_CRAFT_RULES =
    listOf(rule("profit", Condition.GT, "0"), rule("roi", Condition.GE, "10"), rule("outputListingAgeHours", Condition.LT, "24"))
private val CRAFT_COLUMNS = listOf("item", "profit", "roi", "reagentCost", "outputPrice")
private val BY_PROFIT = DashboardSort("profit", Direction.DESC)

/** The first default dashboards, seeded by [DashboardPresetSeeder]. */
val DASHBOARD_PRESETS =
    listOf(
        preset(
            "Profitable crafts",
            "Crafts with a profit and at least 10 % return whose cheapest output listing is less than a day old.",
            Source.CRAFTING,
            PROFITABLE_CRAFT_RULES,
            CRAFT_COLUMNS,
            BY_PROFIT,
        ),
        preset(
            "Profitable crafts you know",
            "Profitable crafts of the professions in your profile.",
            Source.CRAFTING,
            PROFITABLE_CRAFT_RULES + rule("knownRecipe", Condition.EQ, "true"),
            CRAFT_COLUMNS,
            BY_PROFIT,
        ),
        preset(
            "Below vendor sell price",
            "Listings you can sell to a vendor for more than they cost.",
            Source.MARKET,
            listOf(fieldRule("price", Condition.LT, "vendorSellPrice")),
            listOf("item", "price", "vendorSellPrice", "quantity"),
            DashboardSort("price", Direction.ASC),
        ),
        preset(
            "Potential deals",
            "Items that sell at least 5 times a day, listed at 70 % of their TSM market value or less.",
            Source.MARKET,
            listOf(fieldRule("price", Condition.LE, "tsmMarketValue", 70), rule("tsmSoldPerDay", Condition.GE, "5")),
            listOf("item", "price", "tsmMarketValue", "tsmSoldPerDay", "quantity"),
            DashboardSort("tsmSoldPerDay", Direction.DESC),
        ),
        preset(
            "Cheap trade goods",
            "Trade goods listed at 80 % of their TSM market value or less.",
            Source.MARKET,
            listOf(rule("itemClass", Condition.EQ, TRADE_GOODS_CLASS), fieldRule("price", Condition.LE, "tsmMarketValue", 80)),
            listOf("item", "price", "tsmMarketValue", "tsmSoldPerDay", "quantity"),
            DashboardSort("price", Direction.ASC),
        ),
    )

/** One seed lock per schema, so branch databases on the same server do not wait for each other. */
private const val SEED_LOCK_SQL = "CONCAT('dashboard-preset-seed:', MD5(DATABASE()))"

/**
 * Seeds [DASHBOARD_PRESETS] on startup when there are no default dashboards at all, so admin edits are never
 * overwritten. A MariaDB named lock, held on its own connection until the seed transaction has committed, lets only
 * one instance seed; any failure rolls the whole seed back, so the next start retries.
 */
@Component
@ConditionalOnProperty(name = ["app.dashboards.seed-presets"], havingValue = "true", matchIfMissing = true)
class DashboardPresetSeeder(
    private val service: SavedDashboardService,
    private val jdbcTemplate: JdbcTemplate,
    private val transactionTemplate: TransactionTemplate,
) : ApplicationRunner {
    private val log = LoggerFactory.getLogger(DashboardPresetSeeder::class.java)

    override fun run(args: ApplicationArguments) {
        try {
            jdbcTemplate.execute(
                ConnectionCallback { lock ->
                    check(lock.queryInt("SELECT GET_LOCK($SEED_LOCK_SQL, 10)") == 1) {
                        "Timed out waiting for the preset seed lock"
                    }
                    try {
                        transactionTemplate.executeWithoutResult { seedWhenEmpty() }
                    } finally {
                        lock.queryInt("SELECT RELEASE_LOCK($SEED_LOCK_SQL)")
                    }
                },
            )
        } catch (error: Exception) {
            log.warn("Seeding default dashboards failed; the next start retries.", error)
        }
    }

    private fun seedWhenEmpty() {
        if (service.list(DashboardScope.Defaults).isNotEmpty()) return
        // No lock retry inside the transaction: a deadlock fails the whole seed, and the next start retries.
        DASHBOARD_PRESETS.forEach { service.create(DashboardScope.Defaults, it, retryLockConflicts = false) }
        log.info("Seeded {} default dashboards.", DASHBOARD_PRESETS.size)
    }

    private fun Connection.queryInt(sql: String): Int =
        createStatement().use { statement ->
            statement.executeQuery(sql).use { result -> if (result.next()) result.getInt(1) else 0 }
        }
}
