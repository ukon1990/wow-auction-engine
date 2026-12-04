package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.auction.repository.AuctionFactionSql
import net.jonasmf.auctionengine.auction.repository.RecipeReagentPricingSql
import net.jonasmf.auctionengine.auction.repository.SaleMetricSql
import net.jonasmf.auctionengine.auction.repository.localizedItemNameSql
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.generated.model.DashboardDefinition
import net.jonasmf.auctionengine.generated.model.DashboardDefinition.Source
import net.jonasmf.auctionengine.generated.model.DashboardField.Conditions
import net.jonasmf.auctionengine.generated.model.DashboardField.Type
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException

private val NUMERIC_CONDITIONS = listOf(Conditions.GT, Conditions.GE, Conditions.EQ, Conditions.LE, Conditions.LT, Conditions.NE)

/** Conditions a rule may use per field type. */
val Type.conditions: List<Conditions>
    get() =
        when (this) {
            Type.GOLD, Type.NUMBER, Type.PERCENT -> NUMERIC_CONDITIONS
            Type.TEXT -> listOf(Conditions.EQ, Conditions.NE, Conditions.CONTAINS, Conditions.NOT_CONTAINS)
            Type.ENUM -> listOf(Conditions.EQ, Conditions.NE)
        }

/** Where an enum field's options come from. */
enum class FieldOptions { QUALITY, ITEM_CLASS, ITEM_SUBCLASS, EXPANSION, PROFESSION, KNOWN }

/**
 * One dashboard field. [sql] is a fixed expression inside the market search (`a` auction, `i` v_item, `tsm` TSM
 * metric, `i_l` item name locale) or the crafting search (`c` computed row); `{loc}` becomes the locale column, and a [requiresSignIn]
 * field's one `?` is bound to the viewer's subject. [sort] is the ORDER BY expression, null when not sortable.
 */
data class DashboardFieldDefinition(
    val id: String,
    val type: Type,
    val sql: String,
    val sort: String?,
    val gameVersions: Set<GameVersion>,
    val requiresSignIn: Boolean = false,
    val options: FieldOptions? = null,
)

private val ALL_VERSIONS = GameVersion.entries.toSet()
private val RETAIL_ONLY = setOf(GameVersion.RETAIL)
private val CRAFTING_VERSIONS = setOf(GameVersion.RETAIL, GameVersion.FOREVER)

private fun market(
    id: String,
    type: Type,
    sql: String,
    gameVersions: Set<GameVersion> = ALL_VERSIONS,
    options: FieldOptions? = null,
) = DashboardFieldDefinition(id, type, sql, sql, gameVersions, options = options)

private fun crafting(
    id: String,
    type: Type,
    column: String,
    sortColumn: String = column,
    options: FieldOptions? = null,
) = DashboardFieldDefinition(id, type, "c.$column", "wrapped.$sortColumn", CRAFTING_VERSIONS, options = options)

/** Same match as the crafting search's profile fit: a character with a profile for the profession and expansion. */
private const val KNOWN_RECIPE_SQL = """EXISTS (
    SELECT 1 FROM user_character uc
        INNER JOIN user_character_profession_profile ucp ON ucp.character_id = uc.id
        INNER JOIN profession_skill_tree pst ON pst.id = ucp.tree_id
    WHERE uc.owner_subject = ? AND ucp.profession_id = c.profession_id AND pst.expansion_id = c.expansion_id)"""

/** The market search's displayed item name; the search joins `locale i_l` whenever a rule or sort uses it. */
val MARKET_ITEM_NAME_SQL = localizedItemNameSql({ "i_l.$it" }, "{loc}", "a.item_id")

/** Our sale figures of the market row `a`: TSM where present, else our own estimate (the `tsm.` part joins TSM). */
private const val MARKET_SALE_SCOPE = "s.auction_id = a.id"

/** The only source of rule SQL: field id to fixed expression, per source. */
val DASHBOARD_FIELDS: Map<Source, Map<String, DashboardFieldDefinition>> =
    mapOf(
        Source.MARKET to
            listOf(
                market("item", Type.TEXT, MARKET_ITEM_NAME_SQL),
                market("price", Type.GOLD, "a.buyout"),
                market("marketValue", Type.GOLD, "COALESCE(a.p25, a.buyout)"),
                market("usualPrice", Type.GOLD, RecipeReagentPricingSql.MARKET_USUAL_PRICE_SQL),
                market("otherFactionPrice", Type.GOLD, AuctionFactionSql.BEST_OTHER, setOf(GameVersion.FOREVER)),
                market("quantity", Type.NUMBER, "a.quantity"),
                market("vendorSellPrice", Type.GOLD, "i.sell_price"),
                market("itemQuality", Type.ENUM, "i.quality_id", options = FieldOptions.QUALITY),
                market("itemClass", Type.ENUM, "i.item_class_id", options = FieldOptions.ITEM_CLASS),
                market("itemSubclass", Type.ENUM, "i.item_subclass_id", options = FieldOptions.ITEM_SUBCLASS),
                market("expansion", Type.ENUM, "i.expansion_id", options = FieldOptions.EXPANSION),
                market("saleRate", Type.PERCENT, "${SaleMetricSql.saleRate(MARKET_SALE_SCOPE)} * 100"),
                market("soldPerDay", Type.NUMBER, SaleMetricSql.soldPerDay(MARKET_SALE_SCOPE)),
                market("tsmMarketValue", Type.GOLD, "tsm.market_value", RETAIL_ONLY),
                market("tsmHistorical", Type.GOLD, "tsm.historical", RETAIL_ONLY),
                market("tsmSaleRate", Type.PERCENT, "tsm.sale_rate * 100", RETAIL_ONLY),
                market("tsmSoldPerDay", Type.NUMBER, "tsm.sold_per_day", RETAIL_ONLY),
            ),
        Source.CRAFTING to
            listOf(
                crafting("item", Type.TEXT, "item_name"),
                crafting("profit", Type.GOLD, "profit_copper"),
                crafting("roi", Type.PERCENT, "roi_percent"),
                crafting("reagentCost", Type.GOLD, "reagent_cost"),
                crafting("outputPrice", Type.GOLD, "output_unit_price"),
                crafting("outputListingAgeHours", Type.NUMBER, "output_listing_age_hours"),
                crafting("craftedQuantity", Type.NUMBER, "crafted_quantity"),
                DashboardFieldDefinition("saleRate", Type.PERCENT, "c.sale_rate * 100", "wrapped.sale_rate", CRAFTING_VERSIONS),
                crafting("soldPerDay", Type.NUMBER, "sold_per_day"),
                crafting("profession", Type.ENUM, "profession_id", sortColumn = "profession_name", options = FieldOptions.PROFESSION),
                DashboardFieldDefinition("knownRecipe", Type.ENUM, KNOWN_RECIPE_SQL, null, RETAIL_ONLY, requiresSignIn = true, options = FieldOptions.KNOWN),
            ),
    ).mapValues { (_, fields) -> fields.associateBy { it.id } }

/** The source with [value] as its id; 400 for an unknown one. */
fun parseDashboardSource(value: String): Source =
    Source.entries.firstOrNull { it.value == value } ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported source")

/** Every field id the definition names: rule fields and targets, columns and the sort. */
fun DashboardDefinition.fieldIds(): List<String> =
    columns + listOfNotNull(sort?.field) + ruleGroups.flatMap { group -> group.rules.flatMap { listOfNotNull(it.field, it.target.field) } }

/** The game versions the source and every known field of the definition support; unknown fields are ignored. */
fun DashboardDefinition.gameVersions(): List<GameVersion> {
    val fields = DASHBOARD_FIELDS.getValue(source)
    val ids = fieldIds()
    val sourceVersions = if (source == Source.CRAFTING) CRAFTING_VERSIONS else ALL_VERSIONS
    return GameVersion.entries.filter { version -> version in sourceVersions && ids.all { fields[it]?.gameVersions?.contains(version) ?: true } }
}
