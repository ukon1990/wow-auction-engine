package net.jonasmf.auctionengine.gamedata.map

import net.jonasmf.auctionengine.addon.LIVE_BUILDS
import net.jonasmf.auctionengine.constant.GameVersion
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private val TABLES_TTL: Duration = Duration.ofHours(6)
private val RETRY_AFTER_FAILURE: Duration = Duration.ofMinutes(5)
internal const val DEFAULT_GAME_LOCALE = "enUS"

private val PRODUCTS = mapOf(GameVersion.RETAIL to "wow", GameVersion.FOREVER to "wowf")

private class Loaded<T>(
    val value: T,
    val at: Instant,
)

/**
 * The client tables of each game version's newest build, kept in memory for [TABLES_TTL]; after a failed load the older
 * tables stay in use and the next try waits [RETRY_AFTER_FAILURE]. Localized names and continent minimap tile lists
 * are kept per build. Network calls never run inside a map's compute function.
 */
@Component
class GameMapCatalog(
    private val files: GameFiles,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(GameMapCatalog::class.java)
    private val tables = ConcurrentHashMap<GameVersion, Loaded<GameMapTables>>()
    private val failedAt = ConcurrentHashMap<GameVersion, Instant>()
    private val locks = GameVersion.entries.associateWith { Any() }
    private val names = ConcurrentHashMap<String, Map<Int, String>>()
    private val minimaps = ConcurrentHashMap<String, Map<Int, Int>>()
    private val olderTables = ConcurrentHashMap<String, GameMapTables>()
    private val olderFailedAt = ConcurrentHashMap<String, Instant>()

    fun tables(version: GameVersion): GameMapTables? {
        val loaded = tables[version]
        if (!needsLoad(version, loaded)) return loaded?.value
        return synchronized(locks.getValue(version)) {
            val current = tables[version]
            if (!needsLoad(version, current)) return current?.value
            runCatching {
                val build = files.latestBuild(PRODUCTS.getValue(version))
                current?.value?.takeIf { it.build == build } ?: loadGameMapTables(files, build)
            }.onSuccess {
                if (it.build != current?.value?.build) forgetBuild(version)
                tables[version] = Loaded(it, clock.instant())
                failedAt.remove(version)
            }.onFailure {
                failedAt[version] = clock.instant()
                log.warn("Could not load the {} map tables: {}", version.code, it.message)
            }.getOrNull() ?: current?.value
        }
    }

    /** The tables of an older [build] (to compare pictures drawn from it); kept until restart, null when they cannot be loaded (tried again after [RETRY_AFTER_FAILURE]). */
    fun tablesOf(build: String): GameMapTables? {
        olderTables[build]?.let { return it }
        if (olderFailedAt[build]?.plus(RETRY_AFTER_FAILURE)?.isAfter(clock.instant()) == true) return null
        return runCatching { loadGameMapTables(files, build) }
            .onSuccess { olderTables[build] = it }
            .onFailure {
                olderFailedAt[build] = clock.instant()
                log.warn("Could not load the map tables of build {}: {}", build, it.message)
            }.getOrNull()
    }

    /** Map names in the game locale [locale]; empty for English or when they cannot be loaded (tried again later). */
    fun localNames(
        version: GameVersion,
        build: String,
        locale: String,
    ): Map<Int, String> {
        if (locale == DEFAULT_GAME_LOCALE) return emptyMap()
        val key = "${version.code}/$build/$locale"
        names[key]?.let { return it }
        return runCatching { loadUiMapNames(files, build, locale) }
            .onSuccess { names[key] = it }
            .onFailure { log.warn("Could not load {} map names: {}", locale, it.message) }
            .getOrDefault(emptyMap())
    }

    /** The minimap tiles of continent [mapId] (`y * 64 + x` → file id); empty when its WDT has none. */
    fun minimapTiles(
        version: GameVersion,
        tables: GameMapTables,
        mapId: Int,
    ): Map<Int, Int> {
        val key = "${version.code}/${tables.build}/$mapId"
        minimaps[key]?.let { return it }
        val wdt = tables.wdtFileIds[mapId] ?: return emptyMap()
        return files.files(tables.build, listOf(wdt))[wdt]?.let(::minimapTiles).orEmpty().also { minimaps[key] = it }
    }

    /** Keeps [LIVE_BUILDS], the cap of the current contributed patch, fresh without network calls on request threads. */
    @Scheduled(initialDelay = 1, fixedDelay = 60, timeUnit = TimeUnit.MINUTES)
    fun refreshLiveBuilds() =
        PRODUCTS.forEach { (version, product) ->
            runCatching { LIVE_BUILDS[version.id] = files.latestBuild(product).substringAfterLast('.').toInt() }
                .onFailure { log.warn("Could not read the live {} build: {}", version.code, it.message) }
        }

    private fun needsLoad(
        version: GameVersion,
        loaded: Loaded<GameMapTables>?,
    ): Boolean {
        val now = clock.instant()
        if (loaded != null && loaded.at.plus(TABLES_TTL).isAfter(now)) return false
        return failedAt[version]?.plus(RETRY_AFTER_FAILURE)?.isAfter(now) != true
    }

    private fun forgetBuild(version: GameVersion) {
        names.keys.removeIf { it.startsWith("${version.code}/") }
        minimaps.keys.removeIf { it.startsWith("${version.code}/") }
    }
}
