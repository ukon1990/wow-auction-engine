package net.jonasmf.auctionengine.gamedata

import jakarta.validation.ConstraintViolationException
import net.jonasmf.auctionengine.addon.SaleStatsService
import net.jonasmf.auctionengine.auction.ItemDestroyService
import net.jonasmf.auctionengine.config.authenticatedSubject
import net.jonasmf.auctionengine.gamedata.map.GameMapService
import net.jonasmf.auctionengine.gamedata.map.MapPicture
import net.jonasmf.auctionengine.gamedata.map.MapPictureService
import net.jonasmf.auctionengine.gamedata.route.RouteService
import net.jonasmf.auctionengine.generated.api.GameDataApi
import net.jonasmf.auctionengine.generated.model.GameMap
import net.jonasmf.auctionengine.generated.model.ItemDestroy
import net.jonasmf.auctionengine.generated.model.ItemSaleStats
import net.jonasmf.auctionengine.generated.model.ItemSources
import net.jonasmf.auctionengine.generated.model.WorldAtlas
import net.jonasmf.auctionengine.generated.model.WorldDungeonDetail
import net.jonasmf.auctionengine.generated.model.WorldDungeons
import net.jonasmf.auctionengine.generated.model.WorldProfession
import net.jonasmf.auctionengine.generated.model.WorldRoutes
import net.jonasmf.auctionengine.generated.model.WorldSearch
import net.jonasmf.auctionengine.generated.model.WorldSource
import net.jonasmf.auctionengine.generated.model.WorldZone
import net.jonasmf.auctionengine.generated.model.WorldZonePlaces
import org.springframework.core.convert.converter.Converter
import org.springframework.core.io.ByteArrayResource
import org.springframework.core.io.Resource
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestController
import java.time.Duration

private val PICTURE_MAX_AGE: Duration = Duration.ofDays(1)

/** A first picture takes one to three minutes to build. */
private const val RETRY_AFTER_SECONDS = "60"

/** Public game data: contributed item sources, sale stats, destroy value, the game's maps and the contributed world. */
@RestController
class GameDataController(
    private val itemSources: ItemSourceService,
    private val itemDestroy: ItemDestroyService,
    private val maps: GameMapService,
    private val pictures: MapPictureService,
    private val saleStats: SaleStatsService,
    private val world: WorldService,
    private val routes: RouteService,
    private val dungeons: DungeonService,
) : GameDataApi {
    override suspend fun getItemSources(
        itemId: Int,
        gameVersion: String,
        locale: String?,
    ): ResponseEntity<ItemSources> = ResponseEntity.ok(itemSources.sources(itemId, gameVersion, locale))

    override suspend fun getItemSaleStats(
        itemId: Int,
        gameVersion: String,
        region: String,
    ): ResponseEntity<ItemSaleStats> = ResponseEntity.ok(saleStats.itemSaleStats(itemId, gameVersion, region, authenticatedSubject()))

    override suspend fun getItemDestroy(
        itemId: Int,
        region: String,
        realmSlug: String,
        locale: String?,
    ): ResponseEntity<ItemDestroy> = ResponseEntity.ok(itemDestroy.itemDestroy(itemId, region, realmSlug, locale, authenticatedSubject()))

    override suspend fun listGameMaps(
        gameVersion: String,
        ids: List<Int>,
        locale: String?,
    ): ResponseEntity<List<GameMap>> = ResponseEntity.ok(maps.maps(gameVersion, ids, locale))

    override suspend fun getGameMapPicture(
        gameVersion: String,
        uiMapId: Int,
    ): ResponseEntity<Resource> = pictureResponse(pictures.picture(gameVersion, uiMapId))

    override suspend fun getGameMapTile(
        gameVersion: String,
        uiMapId: Int,
        z: Int,
        x: Int,
        y: Int,
        v: String?,
    ): ResponseEntity<Resource> = pictureResponse(pictures.tile(gameVersion, uiMapId, z, x, y, v))

    private fun pictureResponse(picture: MapPicture): ResponseEntity<Resource> =
        when (picture) {
            is MapPicture.Ready ->
                ResponseEntity
                    .ok()
                    .contentType(if (picture.png) MediaType.IMAGE_PNG else MediaType.IMAGE_JPEG)
                    .cacheControl(CacheControl.maxAge(PICTURE_MAX_AGE).cachePublic())
                    .body(ByteArrayResource(picture.bytes))
            MapPicture.Pending ->
                ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS).build()
            MapPicture.Missing -> ResponseEntity.notFound().build()
        }

    /** Parameters outside their OpenAPI bounds (such as a one-letter search) answer 400 instead of 500. */
    @ExceptionHandler(ConstraintViolationException::class)
    fun handleConstraintViolation(): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid request parameter")

    override suspend fun getWorldAtlas(
        gameVersion: String,
        locale: String?,
        itemId: Int?,
    ): ResponseEntity<WorldAtlas> = ResponseEntity.ok(world.atlas(gameVersion, locale, itemId))

    override suspend fun listWorldZones(
        gameVersion: String,
        locale: String?,
    ): ResponseEntity<List<WorldZone>> = ResponseEntity.ok(world.zones(gameVersion, locale))

    override suspend fun getWorldZonePlaces(
        gameVersion: String,
        mapId: Int,
        locale: String?,
        region: String?,
        realmSlug: String?,
        professions: List<WorldProfession>?,
    ): ResponseEntity<WorldZonePlaces> =
        ResponseEntity.ok(world.zonePlaces(gameVersion, mapId, region, realmSlug, professions, authenticatedSubject()))

    override suspend fun searchWorld(
        gameVersion: String,
        q: String,
        locale: String?,
    ): ResponseEntity<WorldSearch> = ResponseEntity.ok(world.search(gameVersion, q, locale))

    override suspend fun getWorldNpc(
        gameVersion: String,
        npcId: Int,
        locale: String?,
        region: String?,
        realmSlug: String?,
        professions: List<WorldProfession>?,
    ): ResponseEntity<WorldSource> =
        ResponseEntity.ok(world.source(WorldSourceKind.NPC, npcId, gameVersion, locale, region, realmSlug, professions, authenticatedSubject()))

    override suspend fun getWorldObject(
        gameVersion: String,
        objectId: Int,
        locale: String?,
        region: String?,
        realmSlug: String?,
        professions: List<WorldProfession>?,
    ): ResponseEntity<WorldSource> =
        ResponseEntity.ok(world.source(WorldSourceKind.OBJECT, objectId, gameVersion, locale, region, realmSlug, professions, authenticatedSubject()))

    override suspend fun listWorldRoutes(
        gameVersion: String,
        region: String,
        realmSlug: String,
        locale: String?,
        goal: String,
        itemId: Int?,
        mapId: Int?,
        professions: List<WorldProfession>?,
        level: Int?,
    ): ResponseEntity<WorldRoutes> =
        ResponseEntity.ok(
            routes.routes(gameVersion, locale, region, realmSlug, goal, itemId, mapId, professions, level, authenticatedSubject()),
        )

    override suspend fun listWorldDungeons(
        gameVersion: String,
        locale: String?,
        region: String?,
        realmSlug: String?,
        professions: List<WorldProfession>?,
    ): ResponseEntity<WorldDungeons> = ResponseEntity.ok(dungeons.dungeons(gameVersion, region, realmSlug, professions, authenticatedSubject()))

    override suspend fun getWorldDungeon(
        gameVersion: String,
        instanceId: Int,
        locale: String?,
        region: String?,
        realmSlug: String?,
        professions: List<WorldProfession>?,
    ): ResponseEntity<WorldDungeonDetail> =
        ResponseEntity.ok(dungeons.dungeon(gameVersion, instanceId, locale, region, realmSlug, professions, authenticatedSubject()))
}

/** Binds `professions` query values by their API value (`skinning`); an unknown one is a 400. */
@Component
class WorldProfessionConverter : Converter<String, WorldProfession> {
    override fun convert(source: String): WorldProfession = WorldProfession.forValue(source)
}
