package net.jonasmf.auctionengine.media.repository

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository

/** NPC portrait URLs (S3) per NPC and game version, filled by the media backfill for NPCs in contributed data. */
@Repository
class NpcPortraitRepository(
    jdbcTemplate: JdbcTemplate,
) {
    private val jdbc = NamedParameterJdbcTemplate(jdbcTemplate)

    /** Portrait URL per NPC of [npcIds] that has one. */
    fun urls(
        gameVersionId: Int,
        npcIds: Collection<Int>,
    ): Map<Int, String> =
        if (npcIds.isEmpty()) {
            emptyMap()
        } else {
            jdbc
                .query(
                    "SELECT npc_id, media_url FROM npc_portrait WHERE game_version_id = :version AND npc_id IN (:ids)",
                    mapOf("version" to gameVersionId, "ids" to npcIds.distinct()),
                ) { rs, _ -> rs.getInt("npc_id") to rs.getString("media_url") }
                .toMap()
        }

    /** Up to [limit] contributed NPCs above [afterId] without a portrait, by id. */
    fun missing(
        gameVersionId: Int,
        afterId: Int,
        limit: Int,
    ): List<Int> =
        jdbc.query(
            """
            SELECT DISTINCT n.npc_id FROM contrib_npc n
            LEFT JOIN npc_portrait p ON p.npc_id = n.npc_id AND p.game_version_id = n.game_version_id
            WHERE n.game_version_id = :version AND n.npc_id > :afterId AND p.npc_id IS NULL
            ORDER BY n.npc_id LIMIT :limit
            """.trimIndent(),
            mapOf("version" to gameVersionId, "afterId" to afterId, "limit" to limit),
        ) { rs, _ -> rs.getInt("npc_id") }

    fun save(
        npcId: Int,
        gameVersionId: Int,
        mediaUrl: String,
    ) {
        jdbc.update(
            """
            INSERT INTO npc_portrait (npc_id, game_version_id, media_url) VALUES (:npcId, :version, :url)
            ON DUPLICATE KEY UPDATE media_url = VALUES(media_url)
            """.trimIndent(),
            mapOf("npcId" to npcId, "version" to gameVersionId, "url" to mediaUrl),
        )
    }
}
