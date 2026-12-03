package net.jonasmf.auctionengine.auction.repository

import net.jonasmf.auctionengine.addon.OWN_MIN_POSTS
import net.jonasmf.auctionengine.addon.ownSalesSql
import net.jonasmf.auctionengine.auction.ItemQualityOrder
import net.jonasmf.auctionengine.constant.GameVersion
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository

@Repository
class AuctionSearchRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    private val logger = LoggerFactory.getLogger(AuctionSearchRepository::class.java)

    /**
     * One row per priced variant in the latest snapshot of the selected realm and of the region's commodity
     * house. A single statement sorts and counts on the few columns that need every row, cuts the page, and only
     * then joins the wide item view for the rows it returns.
     */
    fun search(request: AuctionSearchRequest): AuctionSearchResult {
        val startNanos = System.nanoTime()
        val (sql, params) = buildSearchSql(request)
        val rows = jdbcTemplate.query(sql, auctionSearchRowMapper, *params)
        // A page past the last row has no row to carry the total, so count separately.
        val totalItems = rows.firstOrNull()?.totalItems ?: if (request.page == 0) 0L else count(request)

        logger.info(
            "Auction market search repository completed in {}ms (correlationId={} selectedRealm={} selectedDate={} selectedHour={} commodityRealm={} commodityDate={} commodityHour={} totalItems={} returnedRows={})",
            elapsedMs(startNanos),
            correlationId(),
            request.selectedConnectedRealmId,
            request.selectedDate,
            request.selectedHour,
            request.commodityConnectedRealmId,
            request.commodityDate,
            request.commodityHour,
            totalItems,
            rows.size,
        )

        return AuctionSearchResult(rows = rows, totalItems = totalItems)
    }

    private fun count(request: AuctionSearchRequest): Long {
        val params = ArrayList<Any?>()
        val sql = "${buildSearchKeysCte(request, params)} SELECT COUNT(*) FROM search_keys"
        return jdbcTemplate.queryForObject(sql, Long::class.java, *params.toTypedArray()) ?: 0L
    }

    fun qualityOptions(request: AuctionSearchRequest): List<AuctionFilterOptionRow> =
        qualityOptions(request.localeColumnSuffix)

    fun qualityOptions(localeColumnSuffix: String): List<AuctionFilterOptionRow> {
        val qualityOrderSql = ItemQualityOrder.sqlOrderByCase("iq.type")
        val rows =
            jdbcTemplate.query(
                """
                SELECT
                    CAST(iq.internal_id AS CHAR) AS id,
                    COALESCE(l.$localeColumnSuffix, l.en_gb, l.en_us, iq.type, CAST(iq.internal_id AS CHAR)) AS label,
                    NULL AS parent_id,
                    iq.type AS quality_type
                FROM item_quality iq
                    LEFT JOIN locale l ON l.id = iq.name_id
                WHERE iq.type IS NOT NULL
                ORDER BY $qualityOrderSql, iq.internal_id
                """.trimIndent(),
                auctionQualityOptionRowMapper,
            )
        return rows
            .groupBy { it.qualityType?.uppercase() }
            .values
            .mapNotNull { group -> group.minByOrNull { ItemQualityOrder.rank(it.qualityType) } }
            .sortedBy { ItemQualityOrder.rank(it.qualityType) }
    }

    fun itemClassOptions(localeColumnSuffix: String): List<AuctionFilterOptionRow> =
        jdbcTemplate.query(
            """
            SELECT
                CAST(ic.id AS CHAR) AS id,
                COALESCE(l.$localeColumnSuffix, l.en_gb, l.en_us, CAST(ic.id AS CHAR)) AS label,
                NULL AS parent_id
            FROM item_class ic
                LEFT JOIN locale l ON l.id = ic.name_id
            ORDER BY label
            """.trimIndent(),
            auctionOptionRowMapper,
        )

    /** Ids are `subclass_id` (unique per class), or with [byInternalId] the `internal_id` that `item` stores. */
    fun itemSubclassOptions(
        localeColumnSuffix: String,
        byInternalId: Boolean = false,
    ): List<AuctionFilterOptionRow> =
        jdbcTemplate.query(
            """
            SELECT
                CAST(isc.${if (byInternalId) "internal_id" else "subclass_id"} AS CHAR) AS id,
                COALESCE(l.$localeColumnSuffix, l.en_gb, l.en_us, CAST(isc.subclass_id AS CHAR)) AS label,
                CAST(isc.class_id AS CHAR) AS parent_id
            FROM item_subclass isc
                LEFT JOIN locale l ON l.id = isc.display_name_id
            ORDER BY label
            """.trimIndent(),
            auctionOptionRowMapper,
        )

    /** Only expansions that have items in [gameVersion], so a version without expansion data gets none. */
    fun expansionOptions(
        localeColumnSuffix: String,
        gameVersion: GameVersion,
    ): List<AuctionFilterOptionRow> =
        jdbcTemplate.query(
            """
            SELECT
                CAST(e.id AS CHAR) AS id,
                COALESCE(l.$localeColumnSuffix, l.en_gb, l.en_us, e.slug) AS label,
                NULL AS parent_id
            FROM expansion e
                LEFT JOIN locale l ON l.id = e.name_id
            WHERE EXISTS (SELECT 1 FROM item i WHERE i.expansion_id = e.id AND i.game_version_id = ${gameVersion.id})
            ORDER BY e.display_order, e.id
            """.trimIndent(),
            auctionOptionRowMapper,
        )

    private fun buildSearchSql(request: AuctionSearchRequest): Pair<String, Array<Any?>> {
        val params = ArrayList<Any?>()
        val keysCte = buildSearchKeysCte(request, params)
        params.add(request.pageSize)
        params.add(request.page * request.pageSize)
        params.add(java.sql.Date.valueOf(request.commodityDate.minusDays(1)))
        params.add(java.sql.Date.valueOf(request.selectedDate.minusDays(1)))
        params.add(request.tsmRegion)
        params.addAll(ownSaleParams(request.ownSaleSubject))
        val loc = request.localeColumnSuffix
        val destroy = request.destroySql()
        val previous = { column: String ->
            "CASE WHEN page.commodity THEN ash.$column${hourSuffix(request.commodityHour)} " +
                "ELSE ash.$column${hourSuffix(request.selectedHour)} END"
        }
        val sql =
            """
            $keysCte
            SELECT
                page.item_id,
                ${localizedItemNameSql({ "d.item_name_$it" }, loc, "page.item_id")} AS item_name,
                d.item_media_url,
                d.item_rank,
                d.quality_id,
                d.quality_type,
                COALESCE(d.quality_name_$loc, d.quality_name_en_gb, d.quality_name_en_us) AS quality_name,
                d.item_class_id,
                COALESCE(d.item_class_name_$loc, d.item_class_name_en_gb, d.item_class_name_en_us) AS item_class_name,
                d.item_subclass_id,
                COALESCE(d.item_subclass_name_$loc, d.item_subclass_name_en_gb, d.item_subclass_name_en_us) AS item_subclass_name,
                d.recipe_id,
                d.recipe_rank,
                COALESCE(d.recipe_name_$loc, d.recipe_name_en_gb, d.recipe_name_en_us) AS recipe_name,
                d.recipe_media_url,
                page.commodity,
                a.bonus_key,
                a.modifier_key,
                COALESCE(a.pet_species_id, -1) AS pet_species_id,
                a.buyout AS price,
                a.p25 AS p25_price,
                a.p75 AS p75_price,
                a.quantity,
                ${previous("price")} AS previous_price,
                ${previous("quantity")} AS previous_quantity,
                $SALE_RATE AS sale_rate,
                $SALE_RATE_SOURCE AS sale_rate_source,
                $SOLD_PER_DAY AS sold_per_day,
                tsm.market_value AS tsm_market_value,
                tsm.historical AS tsm_historical,
                ${RecipeReagentPricingSql.MARKET_USUAL_PRICE_SQL} AS usual_price,
                d.vendor_sell_price,
                page.faction_price_0,
                page.faction_price_1,
                page.faction_gap,
                ${destroy.columns(DESTROY_MARGIN)},
                page.total_items
            FROM (
                SELECT k.*, COUNT(*) OVER () AS total_items
                FROM search_keys k
                ${buildOrderBySql(request, "k")}
                LIMIT ? OFFSET ?
            ) page
                STRAIGHT_JOIN auction a ON a.id = page.id
                -- LEFT JOIN: items Blizzard has no catalogue entry for still list, named "Item #id".
                LEFT JOIN v_auction_market_item_details d
                    ON d.item_id = page.item_id AND d.game_version_id = ${request.gameVersion.id}
                -- Primary-key lookup per page row: the same variant one day earlier.
                LEFT JOIN auction_stats_hourly ash
                    ON ash.connected_realm_id = a.connected_realm_id
                    AND ash.date = CASE WHEN page.commodity THEN ? ELSE ? END
                    AND ash.item_id = a.item_id
                    AND ash.pet_species_id = COALESCE(a.pet_species_id, -1)
                    AND ash.modifier_key = a.modifier_key
                    AND ash.bonus_key = a.bonus_key
                LEFT JOIN tsm_region_metric tsm
                    ON tsm.region = ?
                    AND tsm.subject_type = 'ITEM'
                    AND tsm.subject_id = page.item_id
                ${saleStatJoin(request.gameVersion, "page.item_id", request.ownSaleSubject)}
                ${destroy.join("page.item_id")}
            ${buildOrderBySql(request, "page")}
            """.trimIndent()
        return sql to params.toTypedArray()
    }

    /**
     * CTE `search_keys`: the id of every matching variant row plus only the columns this request filters or
     * sorts on, so MariaDB sorts narrow rows and reads `auction` through its snapshot index. Everything shown
     * is joined afterwards for the page rows alone. Item names come from the wide item view only when the text
     * query or a dimension sort needs them; a name sort reads just the name.
     */
    private fun buildSearchKeysCte(
        request: AuctionSearchRequest,
        params: MutableList<Any?>,
    ): String {
        val loc = request.localeColumnSuffix
        val gameVersionId = request.gameVersion.id
        val sortColumn = request.ruleFilter?.sort ?: MARKET_SORT_COLUMNS[request.sortBy]
        val dimensionSortColumn = DIMENSION_SORT_COLUMNS[request.sortBy]
        val hasQuery = !request.query.isNullOrBlank()
        val (nameJoins, itemName) = itemNameSql(request, sortColumn, usesDetails = hasQuery || dimensionSortColumn != null)
        val dimensionSort =
            dimensionSortColumn?.let { "COALESCE(d.${it}_$loc, d.${it}_en_gb, d.${it}_en_us)" } ?: "NULL"

        params.add(request.selectedConnectedRealmId)
        params.add(request.commodityConnectedRealmId)
        val factionCtes = AuctionFactionSql.ctes(request, params)
        val destroy = request.destroySql()
        val destroyCtes = if (destroy.enabled) ",\n" + destroy.ctes(request.selectedConnectedRealmId, request.commodityConnectedRealmId) else ""
        params.addAll(destroy.params)
        val predicates = mutableListOf("a.buyout IS NOT NULL")
        val rangeParams = ArrayList<Any?>()
        addRangePredicates(request, predicates, rangeParams)
        request.ruleFilter?.let { filter ->
            filter.where?.let(predicates::add)
            rangeParams.addAll(filter.params)
        }
        AuctionFactionSql.addPredicate(request, predicates, rangeParams)
        val destroyFilter = destroyPredicate(request.destroy, "dv.value", DESTROY_MARGIN)?.also(predicates::add)
        val usesTsm = (predicates + listOfNotNull(sortColumn)).any { "tsm." in it }
        val destroyJoin = if (destroyFilter != null || sortColumn == DESTROY_MARGIN) destroy.join("a.item_id", "i") else ""
        if (usesTsm) params.add(request.tsmRegion)
        val saleRateJoin = keysSaleRateJoin(request, sortColumn, predicates, params)
        if (hasQuery) {
            val recipeName = "COALESCE(d.recipe_name_$loc, d.recipe_name_en_gb, d.recipe_name_en_us)"
            predicates.add("($itemName LIKE ? ESCAPE '!' OR $recipeName LIKE ? ESCAPE '!')")
            val like = "%${request.query.orEmpty().trim().escapeLike()}%"
            rangeParams.add(like)
            rangeParams.add(like)
        }
        params.addAll(rangeParams)
        appendItemDimensionFilterParams(params, request)
        val tsmJoin =
            if (usesTsm) {
                "LEFT JOIN tsm_region_metric tsm ON tsm.region = ? AND tsm.subject_type = 'ITEM' AND tsm.subject_id = a.item_id"
            } else {
                ""
            }

        return """
            WITH
            latest_history AS (
                SELECT FALSE AS commodity, connected_realm_id, MAX(id) AS update_history_id
                FROM connected_realm_update_history
                WHERE connected_realm_id = ?
                GROUP BY connected_realm_id
                UNION ALL
                SELECT TRUE AS commodity, connected_realm_id, MAX(id) AS update_history_id
                FROM connected_realm_update_history
                WHERE connected_realm_id = ?
                GROUP BY connected_realm_id
            )$factionCtes$destroyCtes,
            search_keys AS (
                SELECT
                    a.id,
                    lh.commodity,
                    a.item_id,
                    ${sortColumn?.let { "$it AS sort_value," } ?: ""}
                    ${AuctionFactionSql.columns(request)}
                    CAST($itemName AS CHAR($SORT_NAME_LENGTH)) AS item_name,
                    CAST($dimensionSort AS CHAR($SORT_NAME_LENGTH)) AS dimension_sort
                FROM auction a
                    INNER JOIN latest_history lh
                        ON lh.connected_realm_id = a.connected_realm_id
                        AND lh.update_history_id = a.update_history_id
                    LEFT JOIN v_item i ON i.id = a.item_id AND i.game_version_id = $gameVersionId
                    $nameJoins
                    $tsmJoin
                    ${AuctionFactionSql.join(request)}
                    $saleRateJoin
                    $destroyJoin
                WHERE ${predicates.joinToString(" AND ")}
                ${buildItemDimensionFilterSql(request)}
            )
            """.trimIndent()
    }

    /** Joins and expression of the item name; `locale i_l` is also joined when a dashboard rule or sort reads it. */
    private fun itemNameSql(
        request: AuctionSearchRequest,
        sortColumn: String?,
        usesDetails: Boolean,
    ): Pair<String, String> {
        val loc = request.localeColumnSuffix
        val (detailsJoin, itemName) =
            when {
                usesDetails ->
                    "LEFT JOIN v_auction_market_item_details d ON d.item_id = a.item_id AND d.game_version_id = ${request.gameVersion.id}" to
                        localizedItemNameSql({ "d.item_name_$it" }, loc, "a.item_id")
                sortColumn != null -> "" to "NULL"
                else -> "" to localizedItemNameSql({ "i_l.$it" }, loc, "a.item_id")
            }
        val ruleSql = request.ruleFilter?.let { listOfNotNull(it.where, it.sort).joinToString(" ") }.orEmpty()
        val localeJoin = if ("i_l." in itemName || "i_l." in ruleSql) "LEFT JOIN locale i_l ON i_l.id = i.name_id" else ""
        return "$detailsJoin $localeJoin" to itemName
    }

    /** The sale rate joins for the key step, only when it sorts or filters on the sale rate. */
    private fun keysSaleRateJoin(
        request: AuctionSearchRequest,
        sortColumn: String?,
        predicates: List<String>,
        params: MutableList<Any?>,
    ): String {
        if (sortColumn != SALE_RATE && predicates.none { "css." in it }) return ""
        params.addAll(ownSaleParams(request.ownSaleSubject))
        return saleStatJoin(request.gameVersion, "a.item_id", request.ownSaleSubject)
    }

    /** MariaDB has no NULLS LAST; `IS NULL` as the first sort key puts items without a sale figure last. */
    private fun buildOrderBySql(
        request: AuctionSearchRequest,
        alias: String,
    ): String {
        val dir = if (request.sortDirection.equals("desc", ignoreCase = true)) "DESC" else "ASC"
        val primary =
            when {
                request.ruleFilter?.sort != null || request.sortBy in MARKET_SORT_COLUMNS ->
                    "($alias.sort_value IS NULL), $alias.sort_value $dir, $alias.item_name"
                request.sortBy in DIMENSION_SORT_COLUMNS -> "$alias.dimension_sort $dir, $alias.item_name"
                else -> "$alias.item_name $dir"
            }
        return "ORDER BY $primary, $alias.item_id, $alias.id"
    }

    /** IDs match `d.item_subclass_id` (subclass_id), not `item.item_subclass_id` (internal_id). */
    private fun buildItemDimensionFilterSql(request: AuctionSearchRequest): String {
        val parts = mutableListOf<String>()
        if (request.qualityIds.isNotEmpty()) {
            parts.add("i.quality_id IN (${request.qualityIds.joinToString(",") { "?" }})")
        }
        if (request.itemClassIds.isNotEmpty()) {
            parts.add("i.item_class_id IN (${request.itemClassIds.joinToString(",") { "?" }})")
        }
        if (request.itemSubclassIds.isNotEmpty()) {
            val placeholders = request.itemSubclassIds.joinToString(",") { "?" }
            parts.add(
                "EXISTS (SELECT 1 FROM item_subclass isc WHERE isc.internal_id = i.item_subclass_id AND isc.class_id <=> i.item_class_id AND isc.subclass_id IN ($placeholders))",
            )
        }
        if (request.expansionIds.isNotEmpty()) {
            parts.add("i.expansion_id IN (${request.expansionIds.joinToString(",") { "?" }})")
        }
        if (request.recipeOnly == true) {
            parts.add(
                "EXISTS (SELECT 1 FROM v_recipe_crafted_output r WHERE r.crafted_item_id = i.id AND r.game_version_id = i.game_version_id)",
            )
        }
        return if (parts.isEmpty()) "" else "  AND " + parts.joinToString(" AND ")
    }

    private fun appendItemDimensionFilterParams(
        params: MutableList<Any?>,
        request: AuctionSearchRequest,
    ) {
        if (request.qualityIds.isNotEmpty()) params.addAll(request.qualityIds)
        if (request.itemClassIds.isNotEmpty()) params.addAll(request.itemClassIds)
        if (request.itemSubclassIds.isNotEmpty()) params.addAll(request.itemSubclassIds)
        if (request.expansionIds.isNotEmpty()) params.addAll(request.expansionIds)
    }

    private fun addRangePredicates(
        request: AuctionSearchRequest,
        predicates: MutableList<String>,
        params: MutableList<Any?>,
    ) {
        fun add(
            predicate: String,
            value: Any?,
        ) {
            if (value == null) return
            predicates.add(predicate)
            params.add(value)
        }
        add("a.buyout >= ?", request.minPrice)
        add("a.buyout <= ?", request.maxPrice)
        add("a.quantity >= ?", request.minQuantity)
        add("a.quantity <= ?", request.maxQuantity)
        add("$SALE_RATE >= ?", request.minSaleRatePercent?.div(100.0))
        add("$SALE_RATE <= ?", request.maxSaleRatePercent?.div(100.0))
        add("$SOLD_PER_DAY >= ?", request.minSoldPerDay)
        add("$SOLD_PER_DAY <= ?", request.maxSoldPerDay)
    }

    private fun hourSuffix(hour: Int): String {
        require(hour in 0..23) { "Hour must be between 0 and 23: $hour" }
        return hour.toString().padStart(2, '0')
    }

    private fun elapsedMs(startNanos: Long): Long = (System.nanoTime() - startNanos) / 1_000_000

    private fun correlationId(): String = MDC.get("correlationId") ?: "-"

    /** For integration tests: `EXPLAIN` / `EXPLAIN ANALYZE` against real MariaDB. */
    internal fun buildAuctionSearchPagedSqlForExplain(request: AuctionSearchRequest): Pair<String, Array<Any?>> =
        buildSearchSql(request)

    internal fun buildQualityOptionsSqlForExplain(request: AuctionSearchRequest): Pair<String, Array<Any?>> {
        val qualityOrderSql = ItemQualityOrder.sqlOrderByCase("iq.type")
        return Pair(
            """
            SELECT
                CAST(iq.internal_id AS CHAR) AS id,
                COALESCE(l.${request.localeColumnSuffix}, l.en_gb, l.en_us, iq.type, CAST(iq.internal_id AS CHAR)) AS label,
                NULL AS parent_id,
                iq.type AS quality_type
            FROM item_quality iq
                LEFT JOIN locale l ON l.id = iq.name_id
            WHERE iq.type IS NOT NULL
            ORDER BY $qualityOrderSql, iq.internal_id ASC
            """.trimIndent(),
            emptyArray(),
        )
    }

    internal fun buildItemClassOptionsSqlForExplain(request: AuctionSearchRequest): Pair<String, Array<Any?>> =
        Pair(
            """
            SELECT
                CAST(ic.id AS CHAR) AS id,
                COALESCE(l.${request.localeColumnSuffix}, l.en_gb, l.en_us, CAST(ic.id AS CHAR)) AS label,
                NULL AS parent_id
            FROM item_class ic
                LEFT JOIN locale l ON l.id = ic.name_id
            ORDER BY label ASC
            """.trimIndent(),
            emptyArray(),
        )

    internal fun buildItemSubclassOptionsSqlForExplain(request: AuctionSearchRequest): Pair<String, Array<Any?>> =
        Pair(
            """
            SELECT
                CAST(isc.subclass_id AS CHAR) AS id,
                COALESCE(l.${request.localeColumnSuffix}, l.en_gb, l.en_us, CAST(isc.subclass_id AS CHAR)) AS label,
                CAST(isc.class_id AS CHAR) AS parent_id
            FROM item_subclass isc
                LEFT JOIN locale l ON l.id = isc.display_name_id
            ORDER BY label ASC
            """.trimIndent(),
            emptyArray(),
        )
}

/**
 * The caller's own sale rate, else the community's where enough players contributed sales, else TSM's or the
 * house's snapshot estimate ([SaleMetricSql], picked by [scope]). Needs the `tsm` join and [saleStatJoin].
 */
internal fun saleRateSql(scope: String) = "COALESCE(own.sale_rate, css.sale_rate, ${SaleMetricSql.saleRate(scope)})"

/** Source of [saleRateSql]; null for the snapshot estimate, which has no source of its own. */
internal const val SALE_RATE_SOURCE =
    "CASE WHEN own.sale_rate IS NOT NULL THEN 'own' WHEN css.sale_rate IS NOT NULL THEN 'community' " +
        "WHEN tsm.sale_rate IS NOT NULL THEN 'tsm' END"

/**
 * Joins `css` (`contrib_sale_stat`, a sale rate only from enough players) and `own`, the [ownSubject]'s own sale rate
 * from at least [OWN_MIN_POSTS] auctions; without a subject `own` is empty. Needs [ownSaleParams] at its position.
 */
internal fun saleStatJoin(
    gameVersion: GameVersion,
    itemId: String,
    ownSubject: String?,
): String {
    val own = if (ownSubject == null) "SELECT NULL AS sale_rate" else ownSalesSql(gameVersion.id)
    val ownOn = if (ownSubject == null) "FALSE" else "own.item_id = $itemId AND own.posts >= $OWN_MIN_POSTS"
    return "LEFT JOIN contrib_sale_stat css ON css.game_version_id = ${gameVersion.id} AND css.item_id = $itemId " +
        "LEFT JOIN ($own) own ON $ownOn"
}

internal fun ownSaleParams(ownSubject: String?) = listOfNotNull(ownSubject, ownSubject)

/** Sale figures of the variant row `a`; they need the `tsm` join and [saleStatJoin]. */
private val SALE_RATE = saleRateSql("s.auction_id = a.id")
private val SOLD_PER_DAY = SaleMetricSql.soldPerDay("s.auction_id = a.id")

/** Sort keys answered from the auction row or its sale figures alone, mapped to their SQL expression. */
private val MARKET_SORT_COLUMNS =
    mapOf(
        "selectedPrice" to "a.buyout",
        "commodityPrice" to "a.buyout",
        "selectedQuantity" to "a.quantity",
        "commodityQuantity" to "a.quantity",
        "saleRate" to SALE_RATE,
        "soldPerDay" to SOLD_PER_DAY,
        // Only requested for WoW Forever houses, where the search joins `faction_prices` (see AuctionFactionSql).
        "factionGap" to AuctionFactionSql.GAP,
        "destroyMargin" to DESTROY_MARGIN,
    )

private const val DESTROY_MARGIN = "dv.value - a.buyout"

private fun AuctionSearchRequest.destroySql() = DestroyValueSql(gameVersion, ownSaleSubject)

/** Sort keys that are a localized name column prefix of `v_auction_market_item_details`. */
private val DIMENSION_SORT_COLUMNS =
    mapOf(
        "quality" to "quality_name",
        "itemClass" to "item_class_name",
        "itemSubclass" to "item_subclass_name",
    )

/** Names are `TEXT`; a bounded `CHAR` sort key keeps the sort in memory. Longest item name is under 70. */
private const val SORT_NAME_LENGTH = 120

/** The item name in [loc], then en_GB, en_US and `Item #<id>`; empty names count as missing. [column] names a locale's column. */
internal fun localizedItemNameSql(
    column: (String) -> String,
    loc: String,
    itemId: String,
): String = "COALESCE(${listOf(loc, "en_gb", "en_us").joinToString { "NULLIF(${column(it)}, '')" }}, CONCAT('Item #', $itemId))"

/** Escapes LIKE wildcards for `LIKE ? ESCAPE '!'`; shared with the crafting search. */
internal fun String.escapeLike(): String =
    replace("!", "!!")
        .replace("%", "!%")
        .replace("_", "!_")
