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

/** A preset whose [groups] are joined by OR. */
@JvmName("presetOfGroups")
private fun preset(
    title: String,
    description: String,
    source: Source,
    groups: List<List<DashboardRule>>,
    columns: List<String>,
    sort: DashboardSort,
) = preset(title, description, source, groups.first(), columns, sort).let {
    it.copy(definition = it.definition.copy(ruleGroups = groups.map(::DashboardRuleGroup)))
}

/** One gold in copper: the smallest price or profit worth acting on (the addon's minimum-profit default). */
private const val ONE_GOLD = "10000"

/** A fresh output price: the cheapest output listing appeared less than a day ago. */
private val FRESH_OUTPUT = rule("outputListingAgeHours", Condition.LT, "24")

/**
 * Above 2,000 % return the output price is almost always a listing nobody will pay; real outliers on production
 * (cooldown goods such as Mooncloth) stay under it.
 */
private val REALISTIC_RETURN = rule("roi", Condition.LE, "2000")

/**
 * Profit is before the 5 % auction cut, so 20 % return leaves about 15 %. A 10 % sale rate is CraftSim's queue
 * threshold; 3 sold a day is where a sale estimate stops resting on one or two vanished listings.
 */
private val PROFITABLE_CRAFT_RULES =
    listOf(
        rule("profit", Condition.GE, ONE_GOLD),
        rule("roi", Condition.GE, "20"),
        rule("saleRate", Condition.GE, "10"),
        rule("soldPerDay", Condition.GE, "3"),
        FRESH_OUTPUT,
        REALISTIC_RETURN,
    )
private val CRAFT_COLUMNS = listOf("item", "profit", "roi", "reagentCost", "outputPrice", "saleRate", "soldPerDay")
private val BY_PROFIT = DashboardSort("profit", Direction.DESC)

/**
 * Guards of a flip: worth at least a gold, a market value of 5× the vendor price or more (below that the deposit
 * eats the margin), and proven demand, so a high price nobody pays does not count as value.
 */
private val FLIP_GUARDS =
    listOf(
        rule("price", Condition.GE, ONE_GOLD),
        fieldRule("marketValue", Condition.GE, "vendorSellPrice", 500),
        rule("saleRate", Condition.GE, "20"),
        rule("soldPerDay", Condition.GE, "3"),
    )
private val FLIP_COLUMNS = listOf("item", "price", "marketValue", "usualPrice", "saleRate", "soldPerDay", "quantity")
/** The item class ids of armor and weapons, the same in every game version. */
private const val GEAR_ARMOR = "4"
private const val GEAR_WEAPON = "2"

/** A cross-faction flip needs a gold of value and demand; the neutral house's cut is unknown, so 30 % is the margin. */
private val CROSS_FACTION_GUARDS =
    listOf(rule("price", Condition.GE, ONE_GOLD), rule("saleRate", Condition.GE, "20"), rule("soldPerDay", Condition.GE, "3"))
private val CROSS_FACTION_COLUMNS = listOf("item", "price", "otherFactionPrice", "saleRate", "soldPerDay", "quantity")
private val REGION_COLUMNS = listOf("item", "price", "tsmMarketValue", "tsmHistorical", "tsmSaleRate", "tsmSoldPerDay", "quantity")
private val BY_SOLD_PER_DAY = DashboardSort("soldPerDay", Direction.DESC)

/**
 * The default dashboards, seeded by [DashboardPresetSeeder]. The thresholds are the community conventions collected
 * in the Tradewright addon's market research, checked against production data (docs/dashboards.md, "Presets").
 */
val DASHBOARD_PRESETS =
    listOf(
        preset(
            "Profitable crafts that sell",
            "Crafts with at least 1g profit and 20 % to 2,000 % return (unrealistic prices are left out) whose output " +
                "sells: sale rate 10 % or more, 3 or more sold a day, and a price less than a day old.",
            Source.CRAFTING,
            PROFITABLE_CRAFT_RULES,
            CRAFT_COLUMNS,
            BY_PROFIT,
        ),
        preset(
            "Profitable crafts you know",
            "Profitable crafts that sell, for the professions in your profile.",
            Source.CRAFTING,
            PROFITABLE_CRAFT_RULES + rule("knownRecipe", Condition.EQ, "true"),
            CRAFT_COLUMNS,
            BY_PROFIT,
        ),
        preset(
            "Fast-selling crafts",
            "Small margin, high volume: crafts with a profit and at least 10 % return whose output sells 20 or more a day at a " +
                "sale rate of 30 % or more.",
            Source.CRAFTING,
            listOf(
                rule("profit", Condition.GT, "0"),
                rule("roi", Condition.GE, "10"),
                rule("saleRate", Condition.GE, "30"),
                rule("soldPerDay", Condition.GE, "20"),
                FRESH_OUTPUT,
                REALISTIC_RETURN,
            ),
            CRAFT_COLUMNS,
            BY_SOLD_PER_DAY,
        ),
        preset(
            "Deals below market value",
            "Items in demand whose cheapest listing is at 70 % or less of both their market value and their usual price. " +
                "Check how many are listed at that price before buying.",
            Source.MARKET,
            listOf(fieldRule("price", Condition.LE, "marketValue", 70), fieldRule("price", Condition.LE, "usualPrice", 70)) + FLIP_GUARDS,
            FLIP_COLUMNS,
            BY_SOLD_PER_DAY,
        ),
        preset(
            "Trade goods under market value",
            "Materials in demand listed at 80 % or less of both their market value and their usual price: about 15 % left " +
                "after the auction cut when resold at the usual price, or cheap input for your crafts.",
            Source.MARKET,
            listOf(rule("itemClass", Condition.EQ, TRADE_GOODS_CLASS), fieldRule("price", Condition.LE, "marketValue", 80), fieldRule("price", Condition.LE, "usualPrice", 80)) + FLIP_GUARDS,
            FLIP_COLUMNS,
            BY_SOLD_PER_DAY,
        ),
        preset(
            "Dips below the region average",
            "Items at 75 % or less of their 14-day region value while that value holds up against the 60-day one: a " +
                "temporary dip rather than a falling market.",
            Source.MARKET,
            listOf(
                fieldRule("price", Condition.LE, "tsmMarketValue", 75),
                fieldRule("tsmMarketValue", Condition.GE, "tsmHistorical", 90),
                rule("price", Condition.GE, ONE_GOLD),
                rule("tsmSaleRate", Condition.GE, "20"),
                rule("tsmSoldPerDay", Condition.GE, "3"),
            ),
            REGION_COLUMNS,
            DashboardSort("tsmSoldPerDay", Direction.DESC),
        ),
        preset(
            "Expensive items at half the region value",
            "Listings of 1,000g or more at half or less of both the 14-day and the 60-day region value. Slow sellers: " +
                "buy only what you can wait on.",
            Source.MARKET,
            listOf(
                rule("price", Condition.GE, "10000000"),
                fieldRule("price", Condition.LE, "tsmMarketValue", 50),
                fieldRule("price", Condition.LE, "tsmHistorical", 50),
                rule("tsmSaleRate", Condition.GE, "5"),
            ),
            REGION_COLUMNS,
            DashboardSort("price", Direction.DESC),
        ),
        preset(
            "Gear flips",
            "Armor and weapons listed at 60 % of their usual price or less. Gear sells slowly, so a sale rate of 5 % is enough " +
                "here: buy only what you can wait on.",
            Source.MARKET,
            listOf(GEAR_ARMOR, GEAR_WEAPON).map { gearClass ->
                listOf(
                    rule("itemClass", Condition.EQ, gearClass),
                    fieldRule("price", Condition.LE, "usualPrice", 60),
                    rule("price", Condition.GE, ONE_GOLD),
                    rule("saleRate", Condition.GE, "5"),
                )
            },
            listOf("item", "price", "usualPrice", "saleRate", "soldPerDay", "quantity"),
            DashboardSort("price", Direction.DESC),
        ),
        preset(
            "Cross-faction: buy here, sell elsewhere",
            "Items in demand that cost 70 % or less of the cheapest listing on the ruleset's other houses. The demand " +
                "figures are this house's; check the other house before you carry goods over.",
            Source.MARKET,
            listOf(fieldRule("price", Condition.LE, "otherFactionPrice", 70)) + CROSS_FACTION_GUARDS,
            CROSS_FACTION_COLUMNS,
            BY_SOLD_PER_DAY,
        ),
        preset(
            "Cross-faction: buy elsewhere, sell here",
            "Items in demand here that another house of the ruleset lists at 70 % of this house's price or less.",
            Source.MARKET,
            listOf(fieldRule("otherFactionPrice", Condition.LE, "price", 70)) + CROSS_FACTION_GUARDS,
            CROSS_FACTION_COLUMNS,
            BY_SOLD_PER_DAY,
        ),
        preset(
            "Nearly sold out",
            "Items in demand with less than a day of sales listed: worth farming, crafting or posting now.",
            Source.MARKET,
            listOf(
                fieldRule("quantity", Condition.LE, "soldPerDay"),
                rule("price", Condition.GE, ONE_GOLD),
                rule("saleRate", Condition.GE, "30"),
                rule("soldPerDay", Condition.GE, "3"),
            ),
            FLIP_COLUMNS,
            BY_SOLD_PER_DAY,
        ),
        preset(
            "Below vendor sell price",
            "Listings you can sell to a vendor for more than they cost: no auction cut, no deposit, no risk.",
            Source.MARKET,
            listOf(fieldRule("price", Condition.LT, "vendorSellPrice")),
            listOf("item", "price", "vendorSellPrice", "quantity"),
            DashboardSort("vendorSellPrice", Direction.DESC),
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
