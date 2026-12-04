package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.generated.model.AddonInventoryCharactersInner
import net.jonasmf.auctionengine.generated.model.AddonInventoryItemsInner
import net.jonasmf.auctionengine.generated.model.AddonItemSummarySalvageInner
import net.jonasmf.auctionengine.generated.model.AddonItemSummarySalvageInnerResultsInner
import net.jonasmf.auctionengine.generated.model.AddonLedgerPageEventsInner
import net.jonasmf.auctionengine.auction.repository.currentUnitPriceSql
import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses
import net.jonasmf.auctionengine.repository.getNullableLong
import net.jonasmf.auctionengine.repository.itemColumns
import net.jonasmf.auctionengine.repository.itemJoin
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

data class LatestPersonalImport(
    val id: Long,
    val region: String,
    val completedAt: OffsetDateTime?,
    val deviceId: String? = null,
    val deviceName: String? = null,
)

/** Who and what a read is for; [locale] is a `locale` table column such as `en_gb`. */
data class AddonReadScope(
    val subject: String,
    val gameVersionId: Int,
    val locale: String,
)

data class LedgerFilter(
    val sinceMs: Long,
    val kinds: List<String>,
    val character: String?,
    val itemId: Int?,
)

data class IncomeRow(
    val day: Int,
    val source: String,
    val gain: Long,
    val spend: Long,
)

data class ItemTradeRow(
    val itemId: Int,
    val name: String?,
    val quality: String?,
    val mediaUrl: String?,
    val sold: Int,
    val bought: Int,
    val posted: Int,
    val saleTotal: Long,
    val salePriced: Int,
    val saleNet: Long,
    val buyTotal: Long,
    val buyPriced: Int,
)

private const val SALVAGE_EVENTS = 100
private const val EVENT_TOTAL = "COALESCE(e.total_copper, e.unit_copper * e.quantity)"

/** Reads of the private addon data; every query is scoped by the owner, directly or through their import. */
@Repository
class AddonDataRepository(
    jdbcTemplate: JdbcTemplate,
) {
    private val jdbc = NamedParameterJdbcTemplate(jdbcTemplate)

    fun latestImport(
        subject: String,
        gameVersionId: Int,
    ): LatestPersonalImport? =
        jdbc
            .query(
                """
                SELECT id, region, completed_at, device_id, device_name FROM addon_import
                WHERE owner_subject = :subject AND game_version_id = :gameVersionId AND personal AND $READABLE_IMPORT
                ORDER BY id DESC LIMIT 1
                """.trimIndent(),
                mapOf("subject" to subject, "gameVersionId" to gameVersionId),
            ) { rs, _ ->
                LatestPersonalImport(
                    id = rs.getLong("id"),
                    region = rs.getString("region"),
                    completedAt = rs.getTimestamp("completed_at")?.toInstant()?.atOffset(ZoneOffset.UTC),
                    deviceId = rs.getString("device_id"),
                    deviceName = rs.getString("device_name"),
                )
            }
            .firstOrNull()

    fun characters(importId: Long): List<AddonInventoryCharactersInner> =
        jdbc.query("SELECT name, realm, money, seen_at FROM addon_character WHERE import_id = :importId ORDER BY id", mapOf("importId" to importId)) { rs, _ ->
            AddonInventoryCharactersInner(
                key = "${rs.getString("name")}-${rs.getString("realm")}",
                name = rs.getString("name"),
                realm = rs.getString("realm"),
                money = rs.getLong("money"),
                seenAt = rs.getNullableLong("seen_at")?.toOffsetDateTime(),
            )
        }

    /**
     * Holdings per item, each character's valued at the cheapest current listing of its own house, else of its
     * commodity house (the Forever house's own, or the region's [commodityId] for retail). The warband bank uses the
     * house of the import's first character with one and is left out when [character] is set.
     */
    fun inventoryItems(
        importId: Long,
        character: String?,
        commodityId: Int,
        scope: AddonReadScope,
    ): List<AddonInventoryItemsInner> =
        jdbc.query(
            """
            WITH held AS (
                SELECT c.house_id, h.item_id, h.bags, h.bank, 0 AS warband
                FROM addon_holding h JOIN addon_character c ON c.id = h.character_id
                WHERE c.import_id = :importId AND (:character IS NULL OR CONCAT(c.name, '-', c.realm) = :character)
                UNION ALL
                SELECT (SELECT c.house_id FROM addon_character c WHERE c.import_id = :importId AND c.house_id IS NOT NULL ORDER BY c.id LIMIT 1),
                       w.item_id, 0, 0, w.count
                FROM addon_warband_holding w
                WHERE w.import_id = :importId AND :character IS NULL
            ),
            price AS (
                SELECT k.house_id, k.item_id, ${currentUnitPriceSql("k.item_id", "k.house_id", "k.commodity_id")} AS unit_price
                FROM (
                    SELECT DISTINCT house_id, item_id, IF(house_id >= ${ForeverHouses.REGION_FACTOR}, -house_id, :commodityId) AS commodity_id FROM held
                ) k
            )
            SELECT g.*, ${itemColumns(scope.locale)}
            FROM (
                SELECT held.item_id, SUM(held.bags) AS bags, SUM(held.bank) AS bank, SUM(held.warband) AS warband,
                       SUM((held.bags + held.bank + held.warband) * p.unit_price) AS value,
                       SUM(IF(p.unit_price IS NULL, 0, held.bags + held.bank + held.warband)) AS priced_quantity
                FROM held JOIN price p ON p.house_id <=> held.house_id AND p.item_id = held.item_id
                GROUP BY held.item_id
            ) g
            ${itemJoin("g.item_id", scope.gameVersionId)}
            ORDER BY g.value IS NULL, g.value DESC, g.item_id
            """.trimIndent(),
            mapOf("importId" to importId, "character" to character, "commodityId" to commodityId),
        ) { rs, _ ->
            val bags = rs.getInt("bags")
            val bank = rs.getInt("bank")
            val warband = rs.getInt("warband")
            val value = rs.getNullableLong("value")
            AddonInventoryItemsInner(
                itemId = rs.getInt("item_id"),
                bags = bags,
                bank = bank,
                warband = warband,
                total = bags + bank + warband,
                name = rs.getString("item_name"),
                quality = rs.getString("item_quality"),
                mediaUrl = rs.getString("item_media_url"),
                unitPrice = value?.let { it / rs.getLong("priced_quantity") },
                value = value,
            )
        }

    /** Units of [itemId] in the import's bags, banks and warband bank, and how many characters hold some. */
    fun stock(
        importId: Long,
        itemId: Int,
    ): Pair<Int, Int> =
        jdbc.queryForObject(
            """
            SELECT COALESCE(SUM(h.bags + h.bank), 0)
                       + COALESCE((SELECT SUM(w.count) FROM addon_warband_holding w WHERE w.import_id = :importId AND w.item_id = :itemId), 0) AS stock,
                   COUNT(DISTINCT IF(h.bags + h.bank > 0, h.character_id, NULL)) AS characters
            FROM addon_holding h JOIN addon_character c ON c.id = h.character_id
            WHERE c.import_id = :importId AND h.item_id = :itemId
            """.trimIndent(),
            mapOf("importId" to importId, "itemId" to itemId),
        ) { rs, _ -> rs.getInt("stock") to rs.getInt("characters") }!!

    /** Ledger events count per kind for [filter], ignoring its kinds. */
    fun ledgerKindCounts(
        scope: AddonReadScope,
        filter: LedgerFilter,
    ): Map<String, Int> =
        jdbc
            .query("SELECT e.kind, COUNT(*) AS events FROM addon_ledger_event e WHERE ${ledgerWhere(filter)} GROUP BY e.kind", ledgerParams(scope, filter)) { rs, _ ->
                rs.getString("kind") to rs.getInt("events")
            }.toMap()

    fun ledgerEvents(
        scope: AddonReadScope,
        filter: LedgerFilter,
        page: Int,
        pageSize: Int,
    ): List<AddonLedgerPageEventsInner> =
        jdbc.query(
            """
            SELECT e.*, ${itemColumns(scope.locale)}
            FROM addon_ledger_event e ${itemJoin("e.item_id", scope.gameVersionId)}
            WHERE ${ledgerWhere(filter)} ${if (filter.kinds.isEmpty()) "" else "AND e.kind IN (:kinds)"}
            ORDER BY e.ts_ms DESC, e.id DESC
            LIMIT :limit OFFSET :offset
            """.trimIndent(),
            ledgerParams(scope, filter) + mapOf("limit" to pageSize, "offset" to page.toLong() * pageSize),
        ) { rs, _ ->
            AddonLedgerPageEventsInner(
                ts = Instant.ofEpochMilli(rs.getLong("ts_ms")).atOffset(ZoneOffset.UTC),
                kind = AddonLedgerPageEventsInner.Kind.forValue(rs.getString("kind")),
                itemId = rs.getInt("item_id"),
                quantity = rs.getInt("quantity"),
                character = rs.getString("character_key"),
                name = rs.getString("item_name"),
                quality = rs.getString("item_quality"),
                mediaUrl = rs.getString("item_media_url"),
                unitCopper = rs.getNullableLong("unit_copper"),
                totalCopper = rs.getNullableLong("total_copper"),
                netCopper = rs.getNullableLong("net_copper"),
                depositCopper = rs.getNullableLong("deposit_copper"),
            )
        }

    /** "Name-Realm" keys of the characters with readable ledger events in the game version. */
    fun ledgerCharacters(scope: AddonReadScope): List<String> {
        val everything = LedgerFilter(0, emptyList(), null, null)
        return jdbc.query(
            "SELECT DISTINCT e.character_key FROM addon_ledger_event e WHERE ${ledgerWhere(everything)} ORDER BY 1",
            ledgerParams(scope, everything),
        ) { rs, _ -> rs.getString("character_key") }
    }

    /** Daily income and spending per source of the import's characters from [fromDay] (days since epoch). */
    fun income(
        importId: Long,
        fromDay: Int,
    ): List<IncomeRow> =
        jdbc.query(
            """
            SELECT i.day, i.source, SUM(i.gain) AS gain, SUM(i.spend) AS spend
            FROM addon_income i JOIN addon_character c ON c.id = i.character_id
            WHERE c.import_id = :importId AND i.day >= :fromDay
            GROUP BY i.day, i.source ORDER BY i.day
            """.trimIndent(),
            mapOf("importId" to importId, "fromDay" to fromDay),
        ) { rs, _ -> IncomeRow(rs.getInt("day"), rs.getString("source"), rs.getLong("gain"), rs.getLong("spend")) }

    /** Auction trades per item since [sinceMs]; [itemId] narrows to one item. */
    fun itemTrades(
        scope: AddonReadScope,
        sinceMs: Long,
        itemId: Int? = null,
    ): List<ItemTradeRow> {
        val filter = LedgerFilter(sinceMs, emptyList(), null, itemId)
        return jdbc.query(
            """
            SELECT g.*, ${itemColumns(scope.locale)}
            FROM (
                SELECT e.item_id,
                       SUM(IF(e.kind = 'sell', e.quantity, 0)) AS sold,
                       SUM(IF(e.kind = 'buy', e.quantity, 0)) AS bought,
                       SUM(IF(e.kind IN ('sell', 'expired', 'cancel'), e.quantity, 0)) AS posted,
                       COALESCE(SUM(IF(e.kind = 'sell', $EVENT_TOTAL, 0)), 0) AS sale_total,
                       SUM(IF(e.kind = 'sell' AND $EVENT_TOTAL IS NOT NULL, e.quantity, 0)) AS sale_priced,
                       COALESCE(SUM(IF(e.kind = 'sell', COALESCE(e.net_copper, $EVENT_TOTAL), 0)), 0) AS sale_net,
                       COALESCE(SUM(IF(e.kind = 'buy', $EVENT_TOTAL, 0)), 0) AS buy_total,
                       SUM(IF(e.kind = 'buy' AND $EVENT_TOTAL IS NOT NULL, e.quantity, 0)) AS buy_priced
                FROM addon_ledger_event e
                WHERE ${ledgerWhere(filter)} AND e.kind IN ('sell', 'buy', 'expired', 'cancel')
                GROUP BY e.item_id
            ) g
            ${itemJoin("g.item_id", scope.gameVersionId)}
            """.trimIndent(),
            ledgerParams(scope, filter),
        ) { rs, _ ->
            ItemTradeRow(
                itemId = rs.getInt("item_id"),
                name = rs.getString("item_name"),
                quality = rs.getString("item_quality"),
                mediaUrl = rs.getString("item_media_url"),
                sold = rs.getInt("sold"),
                bought = rs.getInt("bought"),
                posted = rs.getInt("posted"),
                saleTotal = rs.getLong("sale_total"),
                salePriced = rs.getInt("sale_priced"),
                saleNet = rs.getLong("sale_net"),
                buyTotal = rs.getLong("buy_total"),
                buyPriced = rs.getInt("buy_priced"),
            )
        }
    }

    /** The owner's newest salvage events of the destroyed [itemId] with their results. */
    fun salvage(
        scope: AddonReadScope,
        itemId: Int,
    ): List<AddonItemSummarySalvageInner> =
        jdbc
            .query(
                """
                SELECT e.id, e.ts_ms, e.action, e.inputs, e.casts, e.item_worth, r.item_id, r.quantity, r.worth, ${itemColumns(scope.locale)}
                FROM (
                    SELECT * FROM addon_salvage_event e
                    WHERE e.owner_subject = :subject AND e.game_version_id = :gameVersionId AND e.item_id = :itemId
                      AND e.import_id IN (SELECT id FROM addon_import WHERE owner_subject = :subject AND $READABLE_IMPORT)
                    ORDER BY e.ts_ms DESC, e.id DESC LIMIT $SALVAGE_EVENTS
                ) e
                    JOIN addon_salvage_result r ON r.event_id = e.id
                    ${itemJoin("r.item_id", scope.gameVersionId)}
                ORDER BY e.ts_ms DESC, e.id DESC, r.item_id
                """.trimIndent(),
                mapOf("subject" to scope.subject, "gameVersionId" to scope.gameVersionId, "itemId" to itemId),
            ) { rs, _ ->
                AddonItemSummarySalvageInner(
                    ts = Instant.ofEpochMilli(rs.getLong("ts_ms")).atOffset(ZoneOffset.UTC),
                    action = AddonItemSummarySalvageInner.Action.forValue(rs.getString("action")),
                    inputs = rs.getInt("inputs"),
                    casts = rs.getInt("casts"),
                    itemWorth = rs.getNullableLong("item_worth"),
                    results =
                        listOf(
                            AddonItemSummarySalvageInnerResultsInner(
                                itemId = rs.getInt("item_id"),
                                quantity = rs.getInt("quantity"),
                                worth = rs.getNullableLong("worth"),
                                name = rs.getString("item_name"),
                                quality = rs.getString("item_quality"),
                                mediaUrl = rs.getString("item_media_url"),
                            ),
                        ),
                ) to rs.getLong("id")
            }.groupBy({ it.second }, { it.first })
            .values
            .map { rows ->
                // One row per result: merge them into their event. The worth only when every result has one.
                val results = rows.flatMap { it.results }
                val worth =
                    runCatching {
                        results.fold(0L) { sum, it -> Math.addExact(sum, Math.multiplyExact(requireNotNull(it.worth), it.quantity.toLong())) }
                    }
                rows.first().copy(results = results, resultsWorth = worth.getOrNull())
            }

    private fun ledgerWhere(filter: LedgerFilter): String =
        listOfNotNull(
            "e.owner_subject = :subject AND e.game_version_id = :gameVersionId AND e.ts_ms >= :sinceMs",
            "e.import_id IN (SELECT id FROM addon_import WHERE owner_subject = :subject AND $READABLE_IMPORT)",
            filter.character?.let { "e.character_key = :character" },
            filter.itemId?.let { "e.item_id = :itemId" },
        ).joinToString(" AND ")

    private fun ledgerParams(
        scope: AddonReadScope,
        filter: LedgerFilter,
    ): Map<String, Any?> =
        mapOf(
            "subject" to scope.subject,
            "gameVersionId" to scope.gameVersionId,
            "sinceMs" to filter.sinceMs,
            "character" to filter.character,
            "itemId" to filter.itemId,
            "kinds" to filter.kinds,
        )
}

private fun Long.toOffsetDateTime(): OffsetDateTime = Instant.ofEpochSecond(this).atOffset(ZoneOffset.UTC)
