package net.jonasmf.auctionengine.admin.background

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.generated.model.AdminMediaEntity
import net.jonasmf.auctionengine.generated.model.AdminMediaFailure
import net.jonasmf.auctionengine.generated.model.AdminMediaFailureCount
import net.jonasmf.auctionengine.generated.model.AdminMediaKind
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.LocalDateTime
import java.time.ZoneOffset

/** Admin view of `blizzard_media_fetch_failure`: what the media backfill gave up on or is waiting to retry. */
@Repository
class AdminMediaFailureRepository(
    private val jdbc: JdbcClient,
) {
    fun counts(): List<AdminMediaFailureCount> =
        jdbc
            .sql(
                """
                SELECT entity_kind, COUNT(*) AS total, SUM(manual_disabled) AS disabled,
                       SUM(manual_disabled = 0 AND next_retry_at > UTC_TIMESTAMP()) AS cooling
                FROM blizzard_media_fetch_failure
                GROUP BY entity_kind
                ORDER BY entity_kind
                """.trimIndent(),
            ).query { rs, _ ->
                AdminMediaFailureCount(
                    AdminMediaKind.forValue(rs.getString("entity_kind")),
                    rs.getLong("total"),
                    rs.getLong("disabled"),
                    rs.getLong("cooling"),
                )
            }.list()

    fun count(
        kind: AdminMediaKind?,
        disabledOnly: Boolean,
    ): Long =
        jdbc
            .sql("SELECT COUNT(*) FROM blizzard_media_fetch_failure WHERE ${where(kind, disabledOnly)}")
            .params(params(kind))
            .query(Long::class.java)
            .single()

    fun page(
        kind: AdminMediaKind?,
        disabledOnly: Boolean,
        page: Int,
        size: Int,
    ): List<AdminMediaFailure> =
        jdbc
            .sql(
                """
                SELECT entity_kind, entity_id, game_version_id, failure_count, last_error_status, last_error_message,
                       last_failed_at, next_retry_at, manual_disabled
                FROM blizzard_media_fetch_failure
                WHERE ${where(kind, disabledOnly)}
                ORDER BY last_failed_at DESC, entity_id
                LIMIT $size OFFSET ${page.toLong() * size}
                """.trimIndent(),
            ).params(params(kind))
            .query { rs, _ ->
                AdminMediaFailure(
                    kind = AdminMediaKind.forValue(rs.getString("entity_kind")),
                    entityId = rs.getInt("entity_id"),
                    gameVersion = GameVersion.fromId(rs.getInt("game_version_id")).code,
                    failureCount = rs.getInt("failure_count"),
                    lastFailedAt = rs.getObject("last_failed_at", LocalDateTime::class.java).atOffset(ZoneOffset.UTC),
                    disabled = rs.getBoolean("manual_disabled"),
                    lastErrorStatus = rs.getString("last_error_status"),
                    lastErrorMessage = rs.getString("last_error_message"),
                    nextRetryAt = rs.getObject("next_retry_at", LocalDateTime::class.java)?.atOffset(ZoneOffset.UTC),
                )
            }.list()

    /** Deletes exactly [entities], or when null every failure matching [kind] and [disabledOnly]; the backfill then tries them again. */
    fun delete(
        kind: AdminMediaKind?,
        disabledOnly: Boolean,
        entities: List<AdminMediaEntity>?,
    ): Int {
        if (entities == null) {
            return jdbc
                .sql("DELETE FROM blizzard_media_fetch_failure WHERE ${where(kind, disabledOnly)}")
                .params(params(kind))
                .update()
        }
        return entities.sumOf { entity ->
            val version = GameVersion.fromCode(entity.gameVersion) ?: return@sumOf 0
            jdbc
                .sql("DELETE FROM blizzard_media_fetch_failure WHERE entity_kind = ? AND entity_id = ? AND game_version_id = ?")
                .params(entity.kind.value, entity.entityId, version.id)
                .update()
        }
    }

    private fun where(
        kind: AdminMediaKind?,
        disabledOnly: Boolean,
    ) = listOfNotNull("1 = 1", kind?.let { "entity_kind = ?" }, "manual_disabled = 1".takeIf { disabledOnly }).joinToString(" AND ")

    private fun params(kind: AdminMediaKind?) = listOfNotNull(kind?.value)
}
