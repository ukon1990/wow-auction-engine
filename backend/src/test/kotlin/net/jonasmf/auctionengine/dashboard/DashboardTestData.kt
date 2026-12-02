package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.generated.model.DashboardDefinition
import net.jonasmf.auctionengine.generated.model.DashboardRequest
import net.jonasmf.auctionengine.generated.model.DashboardRule
import net.jonasmf.auctionengine.generated.model.DashboardRuleGroup
import net.jonasmf.auctionengine.generated.model.DashboardRuleTarget
import net.jonasmf.auctionengine.generated.model.DashboardSort

fun dashboardRule(): DashboardRule = DashboardRule("price", DashboardRule.Condition.LT, DashboardRuleTarget(field = "tsmMarketValue", percent = 70))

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
