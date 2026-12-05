package net.jonasmf.auctionengine.addon.export

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import net.jonasmf.auctionengine.addon.export.AddonMarketExportService.Target
import net.jonasmf.auctionengine.config.JsonMappers
import net.jonasmf.auctionengine.integration.aws.AmazonS3Service
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

private const val INDEX_MAX_AGE_SECONDS = 60

/** One house in `index.json`: its files' `updatedAt` (as in their `TradewrightData.Load` calls) and Blizzard's next update. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AddonDataIndexHouse(
    val market: Long? = null,
    val history: Long? = null,
    val recent: Long? = null,
    val nextUpdate: Long? = null,
)

/** `addon-data/v1/<gameVersion>/<region>/index.json`, epoch seconds; houses keyed by house id. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AddonDataIndex(
    val updatedAt: Long = 0,
    val houses: Map<String, AddonDataIndexHouse> = emptyMap(),
)

/**
 * Keeps one small `index.json` per game version and region next to the house files, so the desktop app polls one
 * file at the houses' next update instead of every file (`docs/addon-data-export.md`).
 */
@Service
class AddonDataIndexService(
    private val s3: AmazonS3Service,
    private val jdbcTemplate: JdbcTemplate,
) {
    private val indexes = mutableMapOf<String, AddonDataIndex>()

    /** Sets [target]'s file times ([market], [history] or [recent] when a file was written) and its next update; rewrites the index. */
    @Synchronized
    fun record(
        target: Target,
        market: Long? = null,
        history: Long? = null,
        recent: Long? = null,
    ) {
        val key = target.indexObjectKey
        val current = indexes[key] ?: load(target)
        val id = target.houseId.toString()
        val old = current.houses[id] ?: AddonDataIndexHouse()
        val house = AddonDataIndexHouse(market ?: old.market, history ?: old.history, recent ?: old.recent, nextUpdate(target))
        val index = AddonDataIndex(Instant.now().epochSecond, current.houses + (id to house))
        s3.uploadBytes(
            region = target.region,
            key = key,
            bytes = JsonMappers.storage.writeValueAsBytes(index),
            contentType = "application/json",
            cacheControl = "public, max-age=$INDEX_MAX_AGE_SECONDS",
        )
        indexes[key] = index
    }

    private fun load(target: Target): AddonDataIndex =
        s3.getBytes(target.region, target.indexObjectKey)?.let { JsonMappers.storage.readValue(it, AddonDataIndex::class.java) }
            ?: AddonDataIndex()

    /** When the backend expects Blizzard's next snapshot of [target] (`auction_house.next_update`), epoch seconds. */
    fun nextUpdate(target: Target): Long? =
        jdbcTemplate
            .query(
                "SELECT next_update FROM auction_house WHERE connected_id = ? AND game_version_id = ?",
                { rs, _ -> rs.getObject(1, LocalDateTime::class.java) },
                target.houseId,
                target.gameVersion.id,
            ).firstOrNull()
            ?.toEpochSecond(ZoneOffset.UTC)

}
