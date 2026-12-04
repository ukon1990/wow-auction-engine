package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.config.JsonMappers
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.generated.model.AddonImport
import net.jonasmf.auctionengine.generated.model.AddonImportRequest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.SimpleJdbcInsert
import org.springframework.stereotype.Repository
import tools.jackson.module.kotlin.readValue
import java.sql.ResultSet
import java.time.ZoneOffset

/** A character to store; [houseId] wins over the retail realm lookup, which needs [realmKey] (realm name without spaces or apostrophes). */
data class AddonCharacterRow(
    val name: String,
    val realm: String,
    val realmKey: String,
    val faction: String,
    val houseId: Int?,
    val skillLineIds: List<Int>,
)

private const val READABLE_PERSONAL = "personal AND $READABLE_IMPORT"

/** The owner's imports, or only the one with the id when it is given: bind subject, id, id. */
private const val OWN_IMPORTS = "owner_subject = ? AND (? IS NULL OR id = ?)"

private val PRIVATE_TABLES = listOf("addon_character", "addon_warband_holding", "addon_ledger_event", "addon_salvage_event")

@Repository
class AddonImportRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    private val importInsert =
        SimpleJdbcInsert(jdbcTemplate)
            .withTableName("addon_import")
            .usingColumns("owner_subject", "game_version_id", "region", "addon_version", "format_versions", "personal", "contribute", "collector_id", "status", "device_id", "device_name", "expected_import_id")
            .usingGeneratedKeyColumns("id")

    /** The collector with [hash], created for [subject] when nobody has sent it yet. */
    fun findOrCreateCollector(
        subject: String,
        hash: String,
    ): Collector {
        jdbcTemplate.update("INSERT IGNORE INTO addon_collector (owner_subject, hash) VALUES (?, ?)", subject, hash)
        return jdbcTemplate.queryForObject("SELECT id, owner_subject, blocked FROM addon_collector WHERE hash = ?", { rs, _ ->
            Collector(rs.getLong("id"), rs.getString("owner_subject"), rs.getBoolean("blocked"))
        }, hash)!!
    }

    fun create(
        subject: String,
        gameVersionId: Int,
        request: AddonImportRequest,
        collectorId: Long?,
    ): Long =
        importInsert
            .executeAndReturnKey(
                mapOf(
                    "owner_subject" to subject,
                    "game_version_id" to gameVersionId,
                    "region" to request.region.value,
                    "addon_version" to request.addonVersion,
                    "format_versions" to JsonMappers.storage.writeValueAsString(request.formats),
                    "personal" to request.personal,
                    "contribute" to request.contribute,
                    "collector_id" to collectorId,
                    "status" to "uploading",
                    "device_id" to request.deviceId,
                    "device_name" to request.deviceName,
                    "expected_import_id" to request.expectedImportId,
                ),
            ).toLong()

    /** Retail characters get the connected realm of their realm and the owner's matching profile character. */
    fun insertCharacters(
        importId: Long,
        subject: String,
        gameVersionId: Int,
        region: String,
        regionDbId: Int,
        characters: List<AddonCharacterRow>,
    ) {
        jdbcTemplate.batchUpdate(
            """
            INSERT INTO addon_character (import_id, game_version_id, region, realm, name, faction, skill_line_ids, house_id, user_character_id)
            VALUES (?, ?, ?, ?, ?, ?, ?,
                COALESCE(?, (SELECT crr.connected_realm_id FROM realm r JOIN connected_realm_realms crr ON crr.realms_id = r.id
                    WHERE r.region_id = ? AND r.game_version_id = ? AND REPLACE(REPLACE(r.name, ' ', ''), '''', '') = ? LIMIT 1)),
                (SELECT uc.id FROM user_character uc WHERE ? = 1 AND uc.owner_subject = ? AND uc.region = ?
                    AND REPLACE(REPLACE(uc.realm_name, ' ', ''), '''', '') = ? AND uc.character_name = ? LIMIT 1))
            """.trimIndent(),
            characters.map {
                arrayOf<Any?>(
                    importId, gameVersionId, region, it.realm, it.name, it.faction, it.skillLineIds.joinToString(","),
                    it.houseId, regionDbId, gameVersionId, it.realmKey,
                    gameVersionId, subject, region, it.realmKey, it.name,
                )
            },
        )
    }

    /** The profession skill lines of [subject]'s characters in their current personal import of [gameVersionId]. */
    fun skillLineIds(
        subject: String,
        gameVersionId: Int,
    ): List<Int> =
        jdbcTemplate
            .queryForList(
                "SELECT c.skill_line_ids FROM addon_character c JOIN addon_import i ON i.id = c.import_id " +
                    "WHERE i.owner_subject = ? AND i.game_version_id = ? AND i.personal AND i.status = 'complete'",
                String::class.java,
                subject,
                gameVersionId,
            ).flatMap { it.orEmpty().split(',') }
            .mapNotNull(String::toIntOrNull)
            .distinct()

    fun list(subject: String): List<AddonImport> = query("i.owner_subject = ? ORDER BY i.created_at DESC, i.id DESC", subject)

    fun find(
        subject: String,
        id: Long,
    ): AddonImport? = query("i.owner_subject = ? AND i.id = ?", subject, id).firstOrNull()

    /** Marks an uploading import complete; false when it is missing, foreign or not uploading. */
    fun complete(
        subject: String,
        id: Long,
    ): Boolean =
        jdbcTemplate.update(
            "UPDATE addon_import SET status = 'complete', completed_at = CURRENT_TIMESTAMP WHERE id = ? AND owner_subject = ? AND status = 'uploading'",
            id,
            subject,
        ) > 0

    /**
     * Locks [subject]'s imports of the game version, so their completes run one at a time, and returns the newest
     * complete personal one and the `expectedImportId` import [id] was created with.
     */
    fun lockForComplete(
        subject: String,
        gameVersionId: Int,
        id: Long,
    ): SyncState {
        var newest: Long? = null
        var expected: Long? = null
        jdbcTemplate.query(
            "SELECT id, personal, status, expected_import_id FROM addon_import WHERE owner_subject = ? AND game_version_id = ? ORDER BY id FOR UPDATE",
            { rs ->
                if (rs.getBoolean("personal") && rs.getString("status") == "complete") newest = rs.getLong("id")
                if (rs.getLong("id") == id) expected = rs.getObject("expected_import_id", Long::class.javaObjectType)
            },
            subject,
            gameVersionId,
        )
        return SyncState(newest, expected)
    }

    /** Only the newest complete personal import per owner and game version stays complete; older ones become `replaced`. */
    fun replaceOlderPersonalImports(
        subject: String,
        gameVersionId: Int,
    ) {
        val scope = "owner_subject = ? AND game_version_id = ? AND personal AND status = 'complete'"
        jdbcTemplate.update(
            "UPDATE addon_import SET status = 'replaced' WHERE $scope AND id < (SELECT newest FROM (SELECT MAX(id) AS newest FROM addon_import WHERE $scope) n)",
            subject,
            gameVersionId,
            subject,
            gameVersionId,
        )
    }

    /** The owner's newest complete or replaced personal import of the game version, other than [excludedId]. */
    fun newestReadablePersonalImport(
        subject: String,
        gameVersionId: Int,
        excludedId: Long? = null,
    ): Long? =
        jdbcTemplate.queryForObject(
            "SELECT MAX(id) FROM addon_import WHERE owner_subject = ? AND game_version_id = ? AND $READABLE_PERSONAL AND NOT id <=> ?",
            Long::class.javaObjectType,
            subject,
            gameVersionId,
            excludedId,
        )

    /**
     * Moves the ledger and salvage events of the owner's other complete or replaced personal imports of the game
     * version to [toId].
     */
    fun moveEvents(
        subject: String,
        gameVersionId: Int,
        toId: Long,
    ) {
        listOf("addon_ledger_event", "addon_salvage_event").forEach { table ->
            jdbcTemplate.update(
                """
                UPDATE $table SET import_id = ?
                WHERE owner_subject = ? AND game_version_id = ? AND import_id <> ? AND import_id IN (
                    SELECT id FROM addon_import WHERE owner_subject = ? AND game_version_id = ? AND $READABLE_PERSONAL)
                """.trimIndent(),
                toId,
                subject,
                gameVersionId,
                toId,
                subject,
                gameVersionId,
            )
        }
    }

    fun hasBlockedCollector(subject: String): Boolean =
        jdbcTemplate.queryForObject("SELECT EXISTS (SELECT 1 FROM addon_collector WHERE owner_subject = ? AND blocked)", Boolean::class.java, subject) == true

    /** Characters (with holdings and income), warband bank, ledger and salvage events of [subject]'s imports, or of import [id] only. */
    fun deletePrivateRows(
        subject: String,
        id: Long? = null,
    ) = PRIVATE_TABLES.forEach {
        jdbcTemplate.update("DELETE FROM $it WHERE import_id IN (SELECT id FROM addon_import WHERE $OWN_IMPORTS)", subject, id, id)
    }

    /**
     * Hands [subject]'s finished contributing imports (or import [id]) to the random [owner]: they stay as the owner of
     * what they contributed, no longer listed or linked to the account. Returns how many.
     */
    fun detach(
        subject: String,
        owner: String,
        id: Long? = null,
    ): Int =
        jdbcTemplate.update(
            "UPDATE addon_import SET owner_subject = ?, personal = FALSE WHERE $OWN_IMPORTS AND contribute AND status <> 'uploading'",
            owner,
            subject,
            id,
            id,
        )

    /** Deletes [subject]'s imports, or import [id]; derived rows go with them through ON DELETE CASCADE. */
    fun delete(
        subject: String,
        id: Long? = null,
    ): Int = jdbcTemplate.update("DELETE FROM addon_import WHERE $OWN_IMPORTS", subject, id, id)

    fun deleteSettings(subject: String) = jdbcTemplate.update("DELETE FROM addon_setting WHERE owner_subject = ?", subject)

    private fun query(
        where: String,
        vararg args: Any,
    ): List<AddonImport> =
        jdbcTemplate.query(
            """
            SELECT i.*, (SELECT COUNT(*) FROM addon_character c WHERE c.import_id = i.id) AS character_count
            FROM addon_import i WHERE $where
            """.trimIndent(),
            { rs, _ -> rs.toAddonImport() },
            *args,
        )

    data class SyncState(
        val newestCompletePersonalImportId: Long?,
        val expectedImportId: Long?,
    )

    data class Collector(
        val id: Long,
        val ownerSubject: String,
        val blocked: Boolean,
    )
}

private fun ResultSet.toAddonImport() =
    AddonImport(
        id = getLong("id"),
        gameVersion = AddonImport.GameVersion.forValue(GameVersion.fromId(getInt("game_version_id")).code),
        region = getString("region"),
        addonVersion = getString("addon_version"),
        personal = getBoolean("personal"),
        contribute = getBoolean("contribute"),
        status = AddonImport.Status.forValue(getString("status")),
        characterCount = getInt("character_count"),
        counts = JsonMappers.storage.readValue(getString("counts")),
        createdAt = getTimestamp("created_at").toInstant().atOffset(ZoneOffset.UTC),
        completedAt = getTimestamp("completed_at")?.toInstant()?.atOffset(ZoneOffset.UTC),
        deviceId = getString("device_id"),
        deviceName = getString("device_name"),
    )
