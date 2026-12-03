package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.generated.model.AddonPersonalSection
import net.jonasmf.auctionengine.generated.model.AddonPersonalSectionLedgerEventsInner
import net.jonasmf.auctionengine.generated.model.AddonPersonalSectionSalvageLogInner
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository

/** Writes the private part of an upload. */
@Repository
class AddonPersonalRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    /** The import's characters by their "Name-Realm" key. */
    fun characterIds(importId: Long): Map<String, Long> =
        jdbcTemplate
            .query("SELECT id, CONCAT(name, '-', realm) AS character_key FROM addon_character WHERE import_id = ?", { rs, _ ->
                rs.getString("character_key") to rs.getLong("id")
            }, importId)
            .toMap()

    /**
     * Replaces the import's holdings, warband bank and income, adds its new ledger and salvage events and returns the
     * counts. Events already stored stay with their import until this one completes (see [AddonImportRepository.moveEvents]).
     */
    fun store(
        importId: Long,
        subject: String,
        gameVersionId: Int,
        section: AddonPersonalSection,
        characterIds: Map<String, Long>,
    ): Map<String, Int> {
        val ofImport = "SELECT id FROM addon_character WHERE import_id = ?"
        listOf("addon_holding", "addon_income").forEach {
            jdbcTemplate.update("DELETE FROM $it WHERE character_id IN ($ofImport)", importId)
        }
        jdbcTemplate.update("DELETE FROM addon_warband_holding WHERE import_id = ?", importId)
        jdbcTemplate.batchUpdate(
            "UPDATE addon_character SET money = ?, seen_at = ? WHERE id = ?",
            section.holdings.map { arrayOf<Any?>(it.money, it.seenAt, characterIds.getValue(it.character)) },
        )
        val holdings =
            section.holdings.flatMap { holding ->
                holding.items.map { listOf(characterIds.getValue(holding.character), it.itemId, it.bags, it.bank) }
            }
        val counts =
            mapOf(
                "holdings" to jdbcTemplate.insertRows("addon_holding (character_id, item_id, bags, bank)", holdings),
                "warbandBank" to
                    jdbcTemplate.insertRows(
                        "addon_warband_holding (import_id, item_id, count)",
                        section.warbandBank.map { listOf(importId, it.itemId, it.count) },
                    ),
                "income" to
                    jdbcTemplate.insertRows(
                        "addon_income (character_id, day, source, gain, spend)",
                        section.income.map {
                            listOf(characterIds.getValue(it.character), it.day, it.source.value, it.gain, it.spend)
                        },
                    ),
                "ledgerEvents" to storeLedger(importId, subject, gameVersionId, section.ledgerEvents),
                "salvageLog" to storeSalvage(importId, subject, gameVersionId, section.salvageLog.orEmpty()),
            )
        jdbcTemplate.mergeImportCounts(importId, counts)
        return counts
    }

    /** Identical events get increasing seq numbers (see [withSeq]). */
    private fun storeLedger(
        importId: Long,
        subject: String,
        gameVersionId: Int,
        events: List<AddonPersonalSectionLedgerEventsInner>,
    ): Int {
        val rows =
            events
                .withSeq { listOf(it.character, it.ts, it.kind, it.itemId, it.quantity, it.unitCopper, it.totalCopper) }
                .map { (event, seq) ->
                    listOf(
                        importId, subject, gameVersionId, event.character, event.ts, event.kind.value, event.itemId,
                        event.quantity, event.unitCopper, event.totalCopper, event.netCopper, event.depositCopper,
                        event.source, seq,
                    )
                }
        return jdbcTemplate.insertRows(
            "addon_ledger_event (import_id, owner_subject, game_version_id, character_key, ts_ms, kind, item_id, quantity, " +
                "unit_copper, total_copper, net_copper, deposit_copper, source, seq)",
            rows,
        )
    }

    /**
     * Like [storeLedger], keyed without the worths, which a re-upload updates as the addon reprices its log; results
     * of one item are summed.
     * Returns how many events are new.
     */
    private fun storeSalvage(
        importId: Long,
        subject: String,
        gameVersionId: Int,
        entries: List<AddonPersonalSectionSalvageLogInner>,
    ): Int {
        if (entries.isEmpty()) return 0
        val keyed = entries.withSeq(::salvageKey).map { (entry, seq) -> entry to salvageKey(entry) + seq }
        jdbcTemplate.insertRows(
            "addon_salvage_event (import_id, owner_subject, game_version_id, character_key, ts_ms, action, item_id, inputs, casts, " +
                "seq, item_worth, scan_at)",
            keyed.map { (entry, key) -> listOf(importId, subject, gameVersionId) + key + listOf(entry.itemWorth, entry.scanAt) },
            "item_worth = VALUES(item_worth), scan_at = VALUES(scan_at)",
        )
        val ids =
            jdbcTemplate
                .query(
                    "SELECT id, character_key, ts_ms, action, item_id, inputs, casts, seq FROM addon_salvage_event " +
                        "WHERE owner_subject = ? AND game_version_id = ? AND ts_ms >= ?",
                    { rs, _ ->
                        listOf<Any>(rs.getString(2), rs.getLong(3), rs.getString(4), rs.getInt(5), rs.getInt(6), rs.getInt(7), rs.getInt(8)) to
                            rs.getLong(1)
                    },
                    subject,
                    gameVersionId,
                    entries.minOf { it.ts },
                ).toMap()
        // Replaces the events' results, so a re-upload listing fewer results leaves none behind.
        val eventIds = keyed.map { (_, key) -> ids.getValue(key) }
        jdbcTemplate.update(
            "DELETE FROM addon_salvage_result WHERE event_id IN (${eventIds.joinToString { "?" }})",
            *eventIds.toTypedArray(),
        )
        jdbcTemplate.insertRows(
            "addon_salvage_result (event_id, item_id, quantity, worth)",
            keyed.flatMap { (entry, key) ->
                entry.results.groupBy { it.itemId }.map { (itemId, same) ->
                    listOf(ids.getValue(key), itemId, same.sumOf { it.quantity }, same.firstNotNullOfOrNull { it.worth })
                }
            },
        )
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM addon_salvage_event WHERE import_id = ?", Int::class.java, importId) ?: 0
    }
}

private fun salvageKey(entry: AddonPersonalSectionSalvageLogInner): List<Any> =
    listOf(entry.character, entry.ts, entry.action.value, entry.itemId, entry.inputs, entry.casts)
