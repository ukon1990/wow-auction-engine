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

/** The game build and picture format a map's picture is stored and served under (`GameMapPicture.build`, the tiles' `?v=`). */
internal val GameMapTables.pictureBuild get() = "$build-v$PICTURE_FORMAT"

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
 * Map pictures and their tiles, stored in S3 under `maps/<gameVersion>/<build>-v<format>/<uiMapId>`. A request never builds one:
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
    private val sizes = ConcurrentHashMap<String, Pair<Instant, GameMapPicture?>>()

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
    ): MapPicture = serve(gameVersion, uiMapId) { s3.getBytes(PICTURE_REGION, "$it/$zoom/$column/$row.jpg") }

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
    ): MapBuild? = queued[base(version, tables, uiMapId)]

    /** Size and zoom levels of the built picture, or null; read from S3 at most once per [SIZE_TTL] per map. */
    fun size(
        version: GameVersion,
        tables: GameMapTables,
        uiMapId: Int,
    ): GameMapPicture? {
        val base = base(version, tables, uiMapId)
        sizes[base]?.takeIf { it.first.plus(SIZE_TTL).isAfter(clock.instant()) }?.let { return it.second }
        // An S3 hiccup leaves the map without tiles for a while instead of failing the map listing.
        val size =
            runCatching { s3.getBytes(PICTURE_REGION, "$base/meta.json") }
                .onFailure { log.warn("Could not read map picture size {}: {}", base, it.message) }
                .getOrNull()
                ?.let { JsonMappers.storage.readValue(it, GameMapPicture::class.java) }
        sizes[base] = clock.instant() to size
        return size
    }

    /** Reads with [read] from the map's S3 prefix; a map without tiles yet is queued once it shows contributed places. */
    private fun serve(
        gameVersion: String,
        uiMapId: Int,
        read: (String) -> ByteArray?,
    ): MapPicture {
        val version = contributedGameVersion(gameVersion)
        val tables = catalog.tables(version) ?: return MapPicture.Pending
        if (!tables.hasPicture(uiMapId)) return MapPicture.Missing
        val base = base(version, tables, uiMapId)
        val stored = read(base)?.let { MapPicture.Ready(it) }
        if (size(version, tables, uiMapId) != null || base in withoutPicture || failedRecently(base)) {
            return stored ?: MapPicture.Missing
        }
        if (uiMapId !in shownMaps(version, tables)) return stored ?: MapPicture.Missing
        enqueue(base, tables.isLarge(uiMapId)) { build(version, tables, uiMapId, base, rebuild = false) }
        return stored ?: MapPicture.Pending
    }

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
                    val base = base(version, tables, uiMapId)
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
                val base = base(version, tables, uiMapId)
                failedAt.remove(base)
                withoutPicture.remove(base)
                sizes.remove(base)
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

    /** Uploads the tiles, the single picture and last `meta.json`, which marks the map as built. */
    private fun build(
        version: GameVersion,
        tables: GameMapTables,
        uiMapId: Int,
        base: String,
        rebuild: Boolean,
    ) {
        if (!rebuild && s3.objectExists(PICTURE_REGION, "$base/meta.json")) {
            sizes.remove(base)
            return
        }
        val started = clock.millis()
        // Tiles an interrupted build of this map and game build stored are kept, so it resumes; a rebuild overwrites them.
        val kept =
            if (rebuild) {
                HashSet()
            } else {
                s3.listKeys(PICTURE_REGION, "$base/").mapNotNullTo(HashSet()) { tileKey(it.removePrefix("$base/")) }
            }
        if (tables.isLarge(uiMapId) || kept.isNotEmpty() || rebuild) {
            log.info("Building {} map picture {} ({} tiles kept, rebuild={})", version.code, uiMapId, kept.size, rebuild)
        }
        val status = queued[base]?.apply {
            this.kept = kept.size
            done = kept.size
            startedAt = clock.instant()
        }
        val stored = StoredTiles(kept) { s3.getBytes(PICTURE_REGION, "$base/${it.zoom}/${it.column}/${it.row}.jpg") }
        var uploaded = 0
        val picture =
            builder.build(version, tables, uiMapId, stored, { status?.total = it }) { tile ->
                s3.uploadBytes(PICTURE_REGION, "$base/${tile.zoom}/${tile.x}/${tile.y}.jpg", tile.bytes, if (tile.png) "image/png" else "image/jpeg")
                status?.done = kept.size + ++uploaded
                if (uploaded % PROGRESS_TILES == 0) log.info("{} map picture {}: {} tiles stored", version.code, uiMapId, uploaded)
            }
        if (picture == null) {
            withoutPicture += base
            return
        }
        s3.uploadBytes(PICTURE_REGION, "$base.jpg", picture.preview.toJpeg(PICTURE_QUALITY), "image/jpeg")
        val size = GameMapPicture(picture.width, picture.height, picture.maxZoom, TILE_SIZE, tables.pictureBuild)
        s3.uploadBytes(PICTURE_REGION, "$base/meta.json", JsonMappers.storage.writeValueAsBytes(size), "application/json")
        sizes[base] = clock.instant() to size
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

    /** The map's S3 prefix: the picture is `<base>.jpg`, tiles `<base>/<z>/<x>/<y>.jpg`, sizes `<base>/meta.json`. */
    private fun base(
        version: GameVersion,
        tables: GameMapTables,
        uiMapId: Int,
    ) = "maps/${version.code}/${tables.pictureBuild}/$uiMapId"
}

private val TILE_PATH = Regex("""(\d+)/(\d+)/(\d+)\.jpg""")

/** A tile's key from its path `<z>/<x>/<y>.jpg` under the map's prefix; null for other objects. */
private fun tileKey(path: String): TileKey? =
    TILE_PATH.matchEntire(path)?.destructured?.let { (zoom, column, row) -> TileKey(zoom.toInt(), column.toInt(), row.toInt()) }

private fun worker(
    name: String,
    capacity: Int,
) = ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, LinkedBlockingQueue(capacity)) { task -> Thread(task, name).apply { isDaemon = true } }
