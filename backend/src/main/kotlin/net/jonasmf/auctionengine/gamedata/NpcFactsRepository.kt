package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.generated.model.NpcFacts
import net.jonasmf.auctionengine.generated.model.NpcReaction
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet

/** Categorical facts: the value of the newest import that has one. */
private val NEWEST_FACTS =
    listOf(
        "title", "classification", "creature_type_id", "creature_type", "family", "race", "skin",
        "reaction_alliance", "reaction_horde",
    ).joinToString(",\n") { "SUBSTRING_INDEX(GROUP_CONCAT($it ORDER BY import_id DESC SEPARATOR '\\n'), '\\n', 1) AS $it" }

/** What collectors' addons read about NPCs, aggregated on read: widest level range, most seen, newest other facts. */
@Repository
class NpcFactsRepository(
    jdbcTemplate: JdbcTemplate,
) {
    private val jdbc = NamedParameterJdbcTemplate(jdbcTemplate)

    /** Facts per NPC of [npcIds]; NPCs without any are left out. */
    fun facts(
        gameVersionId: Int,
        npcIds: Collection<Int>,
    ): Map<Int, NpcFacts> =
        if (npcIds.isEmpty()) {
            emptyMap()
        } else {
            jdbc
                .query(
                    """
                    SELECT npc_id, MIN(level_min) AS level_min, MAX(level_max) AS level_max, MAX(seen_at_once) AS seen_at_once,
                           MAX(seen_in_window) AS seen_in_window, $NEWEST_FACTS
                    FROM contrib_npc WHERE game_version_id = :gameVersionId AND npc_id IN (:ids)
                    GROUP BY npc_id
                    """.trimIndent(),
                    mapOf("gameVersionId" to gameVersionId, "ids" to npcIds.distinct()),
                ) { rs, _ -> rs.getInt("npc_id") to rs.npcFacts() }
                .filter { it.second != NpcFacts() }
                .toMap()
        }
}

private fun ResultSet.npcFacts(): NpcFacts {
    fun int(column: String) = getInt(column).takeUnless { wasNull() }
    return NpcFacts(
        title = getString("title"),
        levelMin = int("level_min"),
        levelMax = int("level_max"),
        classification = getString("classification")?.let { NpcFacts.Classification.forValue(it) },
        creatureTypeId = int("creature_type_id"),
        creatureType = getString("creature_type"),
        family = getString("family"),
        race = getString("race"),
        skin = getString("skin")?.let { NpcFacts.Skin.forValue(it) },
        reactionAlliance = getString("reaction_alliance")?.let { NpcReaction.forValue(it) },
        reactionHorde = getString("reaction_horde")?.let { NpcReaction.forValue(it) },
        seenAtOnce = int("seen_at_once"),
        seenInWindow = int("seen_in_window"),
    )
}
