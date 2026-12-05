package net.jonasmf.auctionengine.gamedata.map

import jakarta.annotation.PreDestroy
import net.jonasmf.auctionengine.config.JsonMappers
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.gamedata.contributedGameVersion
import net.jonasmf.auctionengine.generated.model.AdminMapBuild
import net.jonasmf.auctionengine.generated.model.AdminMapBuildQueued
import net.jonasmf.auctionengine.generated.model.AdminMapBuilds
import net.jonasmf.auctionengine.generated.model.AdminMapFailure
import net.jonasmf.auctionengine.generated.model.GameMapPicture
import net.jonasmf.auctionengine.integration.aws.AmazonS3Service
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Maps span the world, not a region: their pictures live in one bucket. */
private val PICTURE_REGION = Region.Europe
private const val QUEUE_CAPACITY = 500
private const val LARGE_QUEUE_CAPACITY = 50
private const val PROGRESS_TILES = 1000
private const val PARALLEL_SIZE_READS = 8
private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())
private val FAILURE_TTL: Duration = Duration.ofHours(1)
private val SIZE_TTL: Duration = Duration.ofMinutes(5)
private const val PICTURE_QUALITY = 0.85f
private const val MAX_FAILURE_MESSAGE = 300

/** Raised when pictures are drawn differently: pictures of an older format are built again, and their tile URLs change. */
private const val PICTURE_FORMAT = 2

/** The game build and picture format a map's picture was last checked against (and, before fingerprints, stored under). */
internal val GameMapTables.pictureBuild get() = "$build-v$PICTURE_FORMAT"

/**
 * `maps/<gameVersion>/current/<uiMapId>.json`: where the map's picture is ([prefix]), what it was drawn from
 * ([fingerprint], see [PictureJob.fingerprint]; null for a picture from before fingerprints) and the game build
 * ([checkedBuild], [pictureBuild]) whose tables it was last checked against. It is served until a newer check replaces it.
 */
data class StoredPicture(
    val prefix: String,
    val fingerprint: String?,
    val checkedBuild: String,
    val picture: GameMapPicture,
)

sealed interface MapPicture {
    /** JPEG, or PNG for tiles with transparent parts (stored under the same `.jpg` key, told apart by their first bytes). */
    class Ready(
        val bytes: ByteArray,
    ) : MapPicture {
        val png get() = bytes.size >= PNG_SIGNATURE.size && bytes.copyOf(PNG_SIGNATURE.size).contentEquals(PNG_SIGNATURE)
    }

    /** Being built in the background, or the game's tables cannot be read right now: ask again later. */
    data object Pending : MapPicture

    data object Missing : MapPicture
}

/** A queued build (not [startedAt] yet) or a running one: [done] of about [total] tiles (0 until known), [kept] from an interrupted build. */
class MapBuild {
    @Volatile var startedAt: Instant? = null

    @Volatile var kept = 0

    @Volatile var done = 0

    @Volatile var total = 0

    /** Seconds left at the rate of tiles stored since [startedAt]; null until known. */
    fun etaSeconds(now: Instant): Int? {
        val elapsed = Duration.between(startedAt ?: return null, now).toMillis()
        val stored = done - kept
        if (total == 0 || stored <= 0 || elapsed <= 0) return null
        return ((total - done).coerceAtLeast(0).toLong() * elapsed / stored / 1000).toInt()
    }
}

/**
 * Map pictures and their tiles, stored in S3 under `maps/<gameVersion>/pictures/<fingerprint>` (earlier ones under
 * `maps/<gameVersion>/<build>-v<format>/<uiMapId>`), found through [StoredPicture]. A new game build draws only maps whose
 * textures or layout changed; the others keep their picture, and a changed map shows its old one until the new one is
 * built. A request never builds one:
 * it is queued (deduplicated, bounded), and only for maps shown for contributed places ([GameMapTables.shown]). Large
 * maps (continents, many minutes each) have their own worker, so zones and dungeons never wait behind them. A completed
 * contributing import queues the maps it added places to.
 */
@Service
class MapPictureService(
    private val catalog: GameMapCatalog,
    private val builder: MapPictureBuilder,
    private val places: MapPlaceRepository,
    private val s3: AmazonS3Service,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(MapPictureService::class.java)
    private val worker = worker("map-picture-builder", QUEUE_CAPACITY)
    private val largeWorker = worker("map-picture-builder-large", LARGE_QUEUE_CAPACITY)
    private val sizeReads = Executors.newFixedThreadPool(PARALLEL_SIZE_READS) { Thread(it, "map-picture-size").apply { isDaemon = true } }
    private val queued = ConcurrentHashMap<String, MapBuild>()
    private val withoutPicture = ConcurrentHashMap.newKeySet<String>()
    private val failedAt = ConcurrentHashMap<String, Pair<Instant, String?>>()
    private val stored = ConcurrentHashMap<String, Pair<Instant, StoredPicture?>>()

    /** The single picture (at most 2048 px); one built before tiles existed is served until it is rebuilt. */
    fun picture(
        gameVersion: String,
        uiMapId: Int,
    ): MapPicture = serve(gameVersion, uiMapId) { s3.getBytes(PICTURE_REGION, "$it.jpg") }

    /** Tile [column], [row] of the picture's zoom level [zoom], see [size]. */
    fun tile(
        gameVersion: String,
        uiMapId: Int,
        zoom: Int,
        column: Int,
        row: Int,
        pictureVersion: String? = null,
    ): MapPicture {
        val path = "$zoom/$column/$row.jpg"
        // A page that loaded an older picture keeps getting that picture's tiles, so no tile of another one is cached under its URL.
        versionPrefix(gameVersion, uiMapId, pictureVersion)?.let { prefix ->
            s3.getBytes(PICTURE_REGION, "$prefix/$path")?.let { return MapPicture.Ready(it) }
            // A tile of a finished picture that is not there is not there; another picture's tile must not be cached under its URL.
            if (s3.objectExists(PICTURE_REGION, "$prefix/meta.json")) return MapPicture.Missing
        }
        return serve(gameVersion, uiMapId) { s3.getBytes(PICTURE_REGION, "$it/$path") }
    }

    /** The prefix of the picture whose `GameMapPicture.build` is [pictureVersion] (`<fingerprint>-v<format>` or `<build>-v<format>`). */
    private fun versionPrefix(
        gameVersion: String,
        uiMapId: Int,
        pictureVersion: String?,
    ): String? {
        val match = PICTURE_VERSION.matchEntire(pictureVersion ?: return null) ?: return null
        val code = contributedGameVersion(gameVersion).code
        return if (match.groupValues[1].length == FINGERPRINT_LENGTH) "maps/$code/pictures/${match.groupValues[1]}" else "maps/$code/$pictureVersion/$uiMapId"
    }

    /** [size] of each of [ids], read [PARALLEL_SIZE_READS] at a time: a first atlas reads a few hundred. */
    fun sizes(
        version: GameVersion,
        tables: GameMapTables,
        ids: Collection<Int>,
    ): Map<Int, GameMapPicture?> =
        ids
            .associateWith { CompletableFuture.supplyAsync({ size(version, tables, it) }, sizeReads) }
            .mapValues { it.value.join() }

    /** The map's build while it is queued or running, else null. */
    fun buildStatus(
        version: GameVersion,
        tables: GameMapTables,
        uiMapId: Int,
    ): MapBuild? = queued[legacyBase(version, tables, uiMapId)]

    /** Size and zoom levels of the map's picture, also one of an older game build while its new one is checked or built; null when none. */
    fun size(
        version: GameVersion,
        tables: GameMapTables,
        uiMapId: Int,
    ): GameMapPicture? = current(version, tables, uiMapId)?.picture

    /** The map's [StoredPicture], read from S3 at most once per [SIZE_TTL] per map (unless [fresh]); before fingerprints, the build's `meta.json`. */
    private fun current(
        version: GameVersion,
        tables: GameMapTables,
        uiMapId: Int,
        fresh: Boolean = false,
    ): StoredPicture? {
        val key = pointer(version, uiMapId)
        if (!fresh) stored[key]?.takeIf { it.first.plus(SIZE_TTL).isAfter(clock.instant()) }?.let { return it.second }
        val current =
            runCatching {
                // A pointer only ever names a prefix of its own game version's pictures.
                read<StoredPicture>(key)?.takeIf { it.prefix.startsWith("maps/${version.code}/") }
                    ?: legacyBase(version, tables, uiMapId).let { base ->
                        read<GameMapPicture>("$base/meta.json")?.let { StoredPicture(base, null, tables.pictureBuild, it) }
                    }
            }.getOrElse {
                // An S3 hiccup keeps the picture known before, if any, and is read again next time.
                log.warn("Could not read map picture {}: {}", key, it.message)
                return stored[key]?.second
            }
        stored[key] = clock.instant() to current
        return current
    }

    private inline fun <reified T> read(key: String): T? = s3.getBytes(PICTURE_REGION, key)?.let { JsonMappers.storage.readValue(it, T::class.java) }

    /** Reads with [read] from the map's picture; a map without one checked against this game build is queued once it shows contributed places. */
    private fun serve(
        gameVersion: String,
        uiMapId: Int,
        read: (String) -> ByteArray?,
    ): MapPicture {
        val version = contributedGameVersion(gameVersion)
        val tables = catalog.tables(version) ?: return MapPicture.Pending
        if (!tables.hasPicture(uiMapId)) return MapPicture.Missing
        val key = legacyBase(version, tables, uiMapId)
        val current = current(version, tables, uiMapId)
        // Without a picture yet, tiles an unfinished build from before fingerprints stored are served.
        val bytes = read(current?.prefix ?: key)?.let { MapPicture.Ready(it) }
        if (current.isChecked(tables) || key in withoutPicture || failedRecently(key) || uiMapId !in shownMaps(version, tables)) {
            return bytes ?: MapPicture.Missing
        }
        enqueue(key, tables.isLarge(uiMapId)) { build(version, tables, uiMapId, key, rebuild = false) }
        return bytes ?: MapPicture.Pending
    }

    private fun StoredPicture?.isChecked(tables: GameMapTables) = this != null && fingerprint != null && checkedBuild == tables.pictureBuild

    /** The maps shown for contributed places (see [GameMapTables.shown]): only these get a picture. */
    fun shownMaps(
        version: GameVersion,
        tables: GameMapTables,
    ): Set<Int> = tables.shown(places.mapIds(version.id))

    /** Queues the pictures of the maps import [importId] has places on, and of their parents. */
    fun prewarm(
        version: GameVersion,
        importId: Long,
    ) {
        enqueue("prewarm:$importId", large = false) {
            val tables = catalog.tables(version) ?: return@enqueue
            places
                .mapIdsOfImport(importId)
                .flatMap { tables.chain(it) }
                .distinct()
                .filter { tables.hasPicture(it) }
                .forEach { uiMapId ->
                    val base = legacyBase(version, tables, uiMapId)
                    if (base !in withoutPicture && !failedRecently(base)) enqueue(base, tables.isLarge(uiMapId)) { build(version, tables, uiMapId, base, rebuild = false) }
                }
        }
    }

    /** Queued, running and recently failed builds, for the admin status page. */
    fun status(): AdminMapBuilds {
        val now = clock.instant()
        return AdminMapBuilds(
            builds =
                queued.entries
                    .filterNot { it.key.startsWith("prewarm:") }
                    .sortedWith(compareBy({ it.value.startedAt == null }, { it.key }))
                    .map { (key, build) ->
                        AdminMapBuild(key, build.done, build.total, build.kept, build.startedAt?.atOffset(ZoneOffset.UTC), build.etaSeconds(now))
                    },
            failures =
                failedAt.entries
                    .filter { failedRecently(it.key) }
                    .sortedByDescending { it.value.first }
                    .map { (key, failure) -> AdminMapFailure(key, failure.first.atOffset(ZoneOffset.UTC), failure.second) },
            withoutPicture = withoutPicture.size,
        )
    }

    /**
     * Queues [uiMapIds] (every shown map when null or empty), forgetting earlier failures and "no picture" findings.
     * [rebuild] draws them again over the stored tiles; otherwise built maps are skipped and interrupted ones resume.
     */
    fun requestBuilds(
        version: GameVersion,
        uiMapIds: Collection<Int>?,
        rebuild: Boolean,
    ): AdminMapBuildQueued {
        val tables = catalog.tables(version) ?: throw IllegalStateException("Map tables unavailable")
        val ids = uiMapIds?.takeIf { it.isNotEmpty() } ?: shownMaps(version, tables)
        val queuedIds =
            ids.filter { tables.hasPicture(it) }.count { uiMapId ->
                val base = legacyBase(version, tables, uiMapId)
                failedAt.remove(base)
                withoutPicture.remove(base)
                stored.remove(pointer(version, uiMapId))
                enqueue(base, tables.isLarge(uiMapId)) { build(version, tables, uiMapId, base, rebuild) }
            }
        return AdminMapBuildQueued(queuedIds, ids.size - queuedIds)
    }

    @PreDestroy
    fun stop() {
        worker.shutdownNow()
        largeWorker.shutdownNow()
        sizeReads.shutdownNow()
    }

    /**
     * Checks the map's picture against this game build: one drawn from the same [PictureJob] (fingerprint) is kept, else
     * the tiles, the single picture and `meta.json` are uploaded under the fingerprint's prefix, and the [StoredPicture]
     * last. [key] is the queue key ([legacyBase]). [rebuild] draws it again over the stored tiles.
     */
    private fun build(
        version: GameVersion,
        tables: GameMapTables,
        uiMapId: Int,
        key: String,
        rebuild: Boolean,
    ) {
        val status = queued[key]?.apply { startedAt = clock.instant() }
        val current = current(version, tables, uiMapId, fresh = true) ?: olderPicture(version, uiMapId)
        if (!rebuild && current.isChecked(tables)) return
        val job = builder.plan(version, tables, uiMapId)
        if (job == null) {
            withoutPicture += key
            return
        }
        val fingerprint = job.fingerprint(PICTURE_FORMAT)
        val prefix = "maps/${version.code}/pictures/$fingerprint"
        if (!rebuild) {
            samePicture(current, tables, prefix, fingerprint)?.let { return remember(version, uiMapId, it) }
        }
        // A picture of an older build is served while the new one is drawn.
        if (current != null && stored[pointer(version, uiMapId)]?.second == null) remember(version, uiMapId, current)
        val started = clock.millis()
        // Tiles an interrupted build of this picture stored are kept, so it resumes; a rebuild overwrites them.
        val kept =
            if (rebuild) {
                HashSet()
            } else {
                s3.listKeys(PICTURE_REGION, "$prefix/").mapNotNullTo(HashSet()) { tileKey(it.removePrefix("$prefix/")) }
            }
        log.info("Building {} map picture {} as {} ({} tiles kept, rebuild={})", version.code, uiMapId, fingerprint, kept.size, rebuild)
        status?.apply {
            this.kept = kept.size
            done = kept.size
        }
        val storedTiles = StoredTiles(kept) { s3.getBytes(PICTURE_REGION, "$prefix/${it.zoom}/${it.column}/${it.row}.jpg") }
        var uploaded = 0
        val picture =
            builder.render(job, tables, storedTiles, { status?.total = it }) { tile ->
                s3.uploadBytes(PICTURE_REGION, "$prefix/${tile.zoom}/${tile.x}/${tile.y}.jpg", tile.bytes, if (tile.png) "image/png" else "image/jpeg")
                status?.done = kept.size + ++uploaded
                if (uploaded % PROGRESS_TILES == 0) log.info("{} map picture {}: {} tiles stored", version.code, uiMapId, uploaded)
            }
        if (picture == null) {
            withoutPicture += key
            return
        }
        s3.uploadBytes(PICTURE_REGION, "$prefix.jpg", picture.preview.toJpeg(PICTURE_QUALITY), "image/jpeg")
        val size = GameMapPicture(picture.width, picture.height, picture.maxZoom, TILE_SIZE, "$fingerprint-v$PICTURE_FORMAT")
        s3.uploadBytes(PICTURE_REGION, "$prefix/meta.json", JsonMappers.storage.writeValueAsBytes(size), "application/json")
        remember(version, uiMapId, StoredPicture(prefix, fingerprint, tables.pictureBuild, size))
        log.info(
            "Built {} map picture {} ({}x{}, {} tiles) in {} ms",
            version.code,
            uiMapId,
            picture.width,
            picture.height,
            picture.tiles,
            clock.millis() - started,
        )
    }

    /**
     * The map's picture in the newest older build folder from before fingerprints (looked at newest first, at most
     * [OLDER_BUILDS]), with the fingerprint that build's tables give it; null when there is none.
     */
    private fun olderPicture(
        version: GameVersion,
        uiMapId: Int,
    ): StoredPicture? =
        s3
            .listFolders(PICTURE_REGION, "maps/${version.code}/")
            .mapNotNull { LEGACY_FOLDER.matchEntire(it)?.groupValues?.get(1) }
            .sortedByDescending { build -> build.split('.').map { it.toIntOrNull() ?: 0 }.let { it.getOrElse(3) { 0 } } }
            .take(OLDER_BUILDS)
            .firstNotNullOfOrNull { build ->
                val base = "maps/${version.code}/$build-v$PICTURE_FORMAT/$uiMapId"
                read<GameMapPicture>("$base/meta.json")?.let { picture ->
                    val tables = catalog.tablesOf(build)
                    val fingerprint = tables?.let { builder.plan(version, it, uiMapId)?.fingerprint(PICTURE_FORMAT) }
                    StoredPicture(base, fingerprint, "$build-v$PICTURE_FORMAT", picture)
                }
            }

    /**
     * A picture drawn from the same textures and layout, now checked against this build: the current one (one from
     * before fingerprints was drawn from this build), or one already stored under [fingerprint].
     */
    private fun samePicture(
        current: StoredPicture?,
        tables: GameMapTables,
        prefix: String,
        fingerprint: String,
    ): StoredPicture? {
        val same =
            current?.takeIf { it.fingerprint == fingerprint || (it.fingerprint == null && it.checkedBuild == tables.pictureBuild) }
                ?: read<GameMapPicture>("$prefix/meta.json")?.let { StoredPicture(prefix, fingerprint, tables.pictureBuild, it) }
        return same?.copy(fingerprint = fingerprint, checkedBuild = tables.pictureBuild)
    }

    private fun remember(
        version: GameVersion,
        uiMapId: Int,
        picture: StoredPicture,
    ) {
        val key = pointer(version, uiMapId)
        s3.uploadBytes(PICTURE_REGION, key, JsonMappers.storage.writeValueAsBytes(picture), "application/json")
        stored[key] = clock.instant() to picture
    }

    /** Runs [task] once on the (large-map) worker unless [key] is already queued; a full queue drops it (asked again later). */
    private fun enqueue(
        key: String,
        large: Boolean,
        task: () -> Unit,
    ): Boolean {
        if (queued.putIfAbsent(key, MapBuild()) != null) return false
        return try {
            (if (large) largeWorker else worker).execute {
                try {
                    task()
                } catch (failure: Exception) {
                    failedAt[key] = clock.instant() to failure.message?.take(MAX_FAILURE_MESSAGE)
                    log.warn("Could not build map picture {}: {}", key, failure.message)
                } finally {
                    queued.remove(key)
                }
            }
            true
        } catch (_: RejectedExecutionException) {
            queued.remove(key)
            log.warn("Map picture queue is full; {} not queued", key)
            false
        }
    }

    private fun failedRecently(key: String) = failedAt[key]?.first?.plus(FAILURE_TTL)?.isAfter(clock.instant()) == true

    /** The prefix pictures had before fingerprints (`<base>.jpg`, `<base>/<z>/<x>/<y>.jpg`, `<base>/meta.json`); also the map's queue key. */
    private fun legacyBase(
        version: GameVersion,
        tables: GameMapTables,
        uiMapId: Int,
    ) = "maps/${version.code}/${tables.pictureBuild}/$uiMapId"

    private fun pointer(
        version: GameVersion,
        uiMapId: Int,
    ) = "maps/${version.code}/current/$uiMapId.json"
}

private const val OLDER_BUILDS = 3
private val LEGACY_FOLDER = Regex("""maps/[a-z]+/([0-9.]+)-v$PICTURE_FORMAT/""")
private val PICTURE_VERSION = Regex("""([0-9a-f]{$FINGERPRINT_LENGTH}|[0-9]+(?:\.[0-9]+)*)-v[0-9]+""")

private val TILE_PATH = Regex("""(\d+)/(\d+)/(\d+)\.jpg""")

/** A tile's key from its path `<z>/<x>/<y>.jpg` under the map's prefix; null for other objects. */
private fun tileKey(path: String): TileKey? =
    TILE_PATH.matchEntire(path)?.destructured?.let { (zoom, column, row) -> TileKey(zoom.toInt(), column.toInt(), row.toInt()) }

private fun worker(
    name: String,
    capacity: Int,
) = ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, LinkedBlockingQueue(capacity)) { task -> Thread(task, name).apply { isDaemon = true } }
