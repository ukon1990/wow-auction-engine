package net.jonasmf.auctionengine.gamedata.map

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository

/** The maps players contributed places on. */
@Repository
class MapPlaceRepository(
    private val jdbc: JdbcTemplate,
) {
    fun mapIds(gameVersionId: Int): Set<Int> =
        jdbc.queryForList("SELECT DISTINCT map_id FROM contrib_place WHERE game_version_id = ?", Int::class.java, gameVersionId).filterNotNull().toSet()

    fun mapIdsOfImport(importId: Long): Set<Int> =
        jdbc.queryForList("SELECT DISTINCT map_id FROM contrib_place WHERE import_id = ?", Int::class.java, importId).filterNotNull().toSet()
}
