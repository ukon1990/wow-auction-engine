package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.generated.model.DashboardDefinition
import net.jonasmf.auctionengine.generated.model.DashboardRequest
import net.jonasmf.auctionengine.generated.model.DashboardRule
import net.jonasmf.auctionengine.generated.model.DashboardRuleGroup
import net.jonasmf.auctionengine.generated.model.DashboardRuleTarget
import net.jonasmf.auctionengine.generated.model.DashboardSort

/** Without a [value], the rule compares against [target] (default: 70 % of the TSM market value). */
fun dashboardRule(
    field: String = "price",
    condition: DashboardRule.Condition = DashboardRule.Condition.LT,
    value: String? = null,
    target: String? = if (value == null) "tsmMarketValue" else null,
    percent: Int? = if (value == null) 70 else null,
): DashboardRule = DashboardRule(field, condition, DashboardRuleTarget(value, target, percent))

fun dashboardDefinition(
    groups: Int = 1,
    rulesPerGroup: Int = 1,
    columns: Int = 2,
): DashboardDefinition =
    DashboardDefinition(
        source = DashboardDefinition.Source.MARKET,
        ruleGroups = List(groups) { DashboardRuleGroup(List(rulesPerGroup) { dashboardRule() }) },
        columns = List(columns) { "column$it" },
        sort = DashboardSort("price", DashboardSort.Direction.ASC),
    )

fun dashboardRequest(title: String = "Deals"): DashboardRequest =
    DashboardRequest(title = title, tags = listOf("gold"), isPublic = false, isHidden = false, definition = dashboardDefinition(), description = "Cheap items")
