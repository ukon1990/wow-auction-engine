package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses
import net.jonasmf.auctionengine.generated.model.AddonCharacterRequest
import net.jonasmf.auctionengine.generated.model.AddonPersonalSection
import net.jonasmf.auctionengine.generated.model.AddonPersonalSectionHoldingsInner
import net.jonasmf.auctionengine.generated.model.AddonPersonalSectionHoldingsInnerItemsInner
import net.jonasmf.auctionengine.generated.model.AddonPersonalSectionIncomeInner
import net.jonasmf.auctionengine.generated.model.AddonPersonalSectionLedgerEventsInner
import net.jonasmf.auctionengine.generated.model.AddonPersonalSectionSalvageLogInner
import net.jonasmf.auctionengine.generated.model.AddonPersonalSectionSalvageLogInnerResultsInner
import net.jonasmf.auctionengine.generated.model.AddonPersonalSectionWarbandBankInner
import net.jonasmf.auctionengine.repository.getNullableInt
import net.jonasmf.auctionengine.repository.getNullableLong
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository

/** The owner's events of the game version that a readable import carries: bind subject, game version, subject. */
private const val OWN_EVENTS = "e.owner_subject = ? AND e.game_version_id = ? AND e.import_id IN ($OWN_READABLE_IMPORT_IDS)"

/** An import's characters and the owner's private data, in the upload's shapes. */
data class AddonExportRows(
    val characters: List<AddonCharacterRequest>,
    val personal: AddonPersonalSection,
)

/** Reads an owner's private addon data back in the upload's shapes. */
@Repository
class AddonExportRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    /** The import's characters, holdings, warband bank and income, plus every readable ledger and salvage entry of the owner. */
    fun export(
        importId: Long,
        subject: String,
        gameVersionId: Int,
    ): AddonExportRows {
        val characters = characters(importId)
        return AddonExportRows(
            characters = characters.map { it.first },
            personal =
                AddonPersonalSection(
                    holdings = characters.mapNotNull { it.second },
                    warbandBank =
                        jdbcTemplate.query("SELECT item_id, count FROM addon_warband_holding WHERE import_id = ? ORDER BY item_id", { rs, _ ->
                            AddonPersonalSectionWarbandBankInner(rs.getInt("item_id"), rs.getInt("count"))
                        }, importId),
                    ledgerEvents = ledger(subject, gameVersionId),
                    income = income(importId),
                    salvageLog = salvage(subject, gameVersionId),
                ),
        )
    }

    /** Each character with its holdings, null when nothing was recorded. */
    private fun characters(importId: Long): List<Pair<AddonCharacterRequest, AddonPersonalSectionHoldingsInner?>> {
        val items =
            jdbcTemplate
                .query(
                    "SELECT h.* FROM addon_holding h JOIN addon_character c ON c.id = h.character_id WHERE c.import_id = ? ORDER BY h.item_id",
                    { rs, _ ->
                        rs.getLong("character_id") to AddonPersonalSectionHoldingsInnerItemsInner(rs.getInt("item_id"), rs.getInt("bags"), rs.getInt("bank"))
                    },
                    importId,
                ).groupBy({ it.first }, { it.second })
        return jdbcTemplate.query("SELECT * FROM addon_character WHERE import_id = ? ORDER BY id", { rs, _ ->
            val character =
                AddonCharacterRequest(
                    name = rs.getString("name"),
                    realm = rs.getString("realm"),
                    faction = AddonCharacterRequest.Faction.forValue(rs.getString("faction")),
                    foreverRuleset =
                        rs.getNullableInt("house_id")?.let(ForeverHouses::byConnectedId)?.let {
                            AddonCharacterRequest.ForeverRuleset.forValue(it.ruleset.slug)
                        },
                    professions = rs.getString("skill_line_ids")?.split(',')?.mapNotNull(String::toIntOrNull),
                )
            val holding =
                AddonPersonalSectionHoldingsInner(
                    character = "${character.name}-${character.realm}",
                    items = items[rs.getLong("id")].orEmpty(),
                    money = rs.getNullableLong("money"),
                    seenAt = rs.getNullableLong("seen_at"),
                )
            character to holding.takeIf { it.money != null || it.seenAt != null || it.items.isNotEmpty() }
        }, importId)
    }

    private fun income(importId: Long) =
        jdbcTemplate.query(
            "SELECT CONCAT(c.name, '-', c.realm) AS character_key, i.* FROM addon_income i JOIN addon_character c ON c.id = i.character_id " +
                "WHERE c.import_id = ? ORDER BY c.id, i.day, i.source",
            { rs, _ ->
                AddonPersonalSectionIncomeInner(
                    character = rs.getString("character_key"),
                    day = rs.getInt("day"),
                    source = AddonPersonalSectionIncomeInner.Source.forValue(rs.getString("source")),
                    gain = rs.getLong("gain"),
                    spend = rs.getLong("spend"),
                )
            },
            importId,
        )

    private fun ledger(
        subject: String,
        gameVersionId: Int,
    ) = jdbcTemplate.query("SELECT e.* FROM addon_ledger_event e WHERE $OWN_EVENTS ORDER BY e.ts_ms, e.id", { rs, _ ->
        AddonPersonalSectionLedgerEventsInner(
            character = rs.getString("character_key"),
            ts = rs.getLong("ts_ms"),
            kind = AddonPersonalSectionLedgerEventsInner.Kind.forValue(rs.getString("kind")),
            itemId = rs.getInt("item_id"),
            quantity = rs.getInt("quantity"),
            unitCopper = rs.getNullableLong("unit_copper"),
            totalCopper = rs.getNullableLong("total_copper"),
            netCopper = rs.getNullableLong("net_copper"),
            depositCopper = rs.getNullableLong("deposit_copper"),
            source = rs.getString("source"),
        )
    }, subject, gameVersionId, subject)

    private fun salvage(
        subject: String,
        gameVersionId: Int,
    ) = jdbcTemplate
        .query(
            "SELECT e.*, r.item_id AS result_item_id, r.quantity AS result_quantity, r.worth AS result_worth " +
                "FROM addon_salvage_event e JOIN addon_salvage_result r ON r.event_id = e.id WHERE $OWN_EVENTS ORDER BY e.ts_ms, e.id, r.item_id",
            { rs, _ ->
                rs.getLong("id") to
                    AddonPersonalSectionSalvageLogInner(
                        character = rs.getString("character_key"),
                        ts = rs.getLong("ts_ms"),
                        action = AddonPersonalSectionSalvageLogInner.Action.forValue(rs.getString("action")),
                        itemId = rs.getInt("item_id"),
                        inputs = rs.getInt("inputs"),
                        casts = rs.getInt("casts"),
                        itemWorth = rs.getNullableLong("item_worth"),
                        scanAt = rs.getNullableLong("scan_at"),
                        results =
                            listOf(
                                AddonPersonalSectionSalvageLogInnerResultsInner(
                                    rs.getInt("result_item_id"),
                                    rs.getInt("result_quantity"),
                                    rs.getNullableLong("result_worth"),
                                ),
                            ),
                    )
            },
            subject,
            gameVersionId,
            subject,
        ).groupBy({ it.first }, { it.second })
        .values
        .map { rows -> rows.first().copy(results = rows.flatMap { it.results }) }
}
