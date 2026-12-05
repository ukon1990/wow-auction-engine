package net.jonasmf.auctionengine.realm

import net.jonasmf.auctionengine.auction.snapshot.CommodityRealms
import net.jonasmf.auctionengine.auction.snapshot.AuctionHouseService
import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses
import net.jonasmf.auctionengine.config.BlizzardApiProperties
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Locale
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.dbo.rds.realm.AuctionHouse
import net.jonasmf.auctionengine.dbo.rds.realm.ConnectedRealm
import net.jonasmf.auctionengine.dbo.rds.realm.Realm
import net.jonasmf.auctionengine.dbo.rds.realm.RegionDBO
import net.jonasmf.auctionengine.integration.blizzard.BlizzardRulesetApiClient
import net.jonasmf.auctionengine.integration.blizzard.dto.Href
import net.jonasmf.auctionengine.integration.blizzard.BlizzardConnectedRealmApiClient
import net.jonasmf.auctionengine.realm.repository.ConnectedRealmRepository
import net.jonasmf.auctionengine.realm.repository.RegionRepository
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.core.scheduler.Schedulers
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.collections.emptyList
import kotlin.text.get
import net.jonasmf.auctionengine.auction.repository.AuctionHouseRepository as AuctionHouseEntityRepository

/** Versions with real Blizzard connected realms; WoW Forever houses are synthetic. */
private val REALM_GAME_VERSIONS = listOf(GameVersion.RETAIL, GameVersion.CLASSIC)

@Service
class ConnectedRealmService(
    private val properties: BlizzardApiProperties,
    private val blizzardConnectedRealmApiClient: BlizzardConnectedRealmApiClient,
    private val blizzardRulesetApiClient: BlizzardRulesetApiClient,
    private val regionService: RegionService,
    private val connectedRealmRepository: ConnectedRealmRepository,
    private val regionRepository: RegionRepository,
    private val auctionHouseService: AuctionHouseService,
    private val connectedRealmBulkSyncService: ConnectedRealmBulkSyncService,
    private val auctionHouseEntityRepository: AuctionHouseEntityRepository,
) {
    val log: Logger = LoggerFactory.getLogger(this.javaClass)
    private val seededAt: Instant = Instant.EPOCH
    private val syncInProgress = AtomicBoolean(false)

    /** Returns how many connected realms (with the synthetic commodity and Forever houses) were synced. */
    fun updateRealms(): Int {
        regionService.ensureRegionsExist()
        val configuredRegions = properties.configuredRegions
        val syntheticRealms = connectedRealmBulkSyncService.sync(configuredRegions.flatMap(::buildSyntheticRealms))

        log.info("Checking for updates for configured regions: {}", configuredRegions)
        val connectedRealms =
            listOf(
                syntheticRealms,
                REALM_GAME_VERSIONS.flatMap { gameVersion ->
                    configuredRegions.flatMap { region -> syncConnectedRealms(region, gameVersion) }
                },
            ).flatten()

        for (realm in connectedRealms) {
            auctionHouseService.createIfMissing(realm)
        }
        return connectedRealms.size
    }

    /** One version's realms in one region; a failure is logged so retail and MoP Classic never block each other. */
    private fun syncConnectedRealms(
        region: Region,
        gameVersion: GameVersion,
    ): List<ConnectedRealm> =
        runCatching { getAndUpdate(region, gameVersion).block().orEmpty() }.getOrElse { error ->
            log.error("Failed to sync {} connected realms for region {}: {}", gameVersion.code, region, error.toString())
            emptyList()
        }

    /** The retail and MoP Classic regional commodity houses plus one house and one commodity house per WoW Forever auction house. */
    private fun buildSyntheticRealms(region: Region): List<ConnectedRealm> {
        val commodityId = CommodityRealms.idFor(region)
        val regionDbo =
            regionRepository.findById(-commodityId).orElse(null) ?: run {
                log.error("Region with id {} not found. Cannot create synthetic realms for {}", -commodityId, region)
                return emptyList()
            }
        val commodity = syntheticRealm(regionDbo, commodityId, "Commodity", "commodity", GameVersion.RETAIL)
        val classicCommodity =
            syntheticRealm(
                regionDbo,
                CommodityRealms.idFor(region, GameVersion.CLASSIC),
                "MoP Classic Commodity",
                "classic-commodity",
                GameVersion.CLASSIC,
            )
        val forever =
            foreverHouses(region).flatMap { house ->
                val id = ForeverHouses.connectedId(requireNotNull(regionDbo.id), house.ahId)
                listOf(
                    syntheticRealm(regionDbo, id, house.name, house.slug, GameVersion.FOREVER),
                    syntheticRealm(regionDbo, -id, "${house.name} Commodity", "${house.slug}-commodity", GameVersion.FOREVER),
                )
            }
        return listOf(commodity, classicCommodity) + forever
    }

    /** Known houses of the rulesets Blizzard lists; the house index is the same on every ruleset. */
    private fun foreverHouses(region: Region): List<ForeverHouses.House> =
        runCatching {
            val rulesetIds = blizzardRulesetApiClient.getRulesetIds(region)
            val ahIds = rulesetIds.firstOrNull()?.let { blizzardRulesetApiClient.getAuctionHouseIds(region, it) }.orEmpty()
            val unknownIds = ahIds.filter { ForeverHouses.byAhId(it) == null }
            if (unknownIds.isNotEmpty()) log.warn("Skipping unknown Forever auction houses {} in {}", unknownIds, region)
            val houses = ahIds.mapNotNull(ForeverHouses::byAhId).filter { it.ruleset.id in rulesetIds }
            log.info("Discovered {} Forever auction houses in {}", houses.size, region)
            houses
        }.getOrElse { error ->
            log.error("Failed to discover Forever auction houses for region {}: {}", region, error.toString())
            emptyList()
        }

    private fun syntheticRealm(
        regionDbo: RegionDBO,
        id: Int,
        name: String,
        slug: String,
        gameVersion: GameVersion,
    ) = ConnectedRealm(
        id = id,
        gameVersion = gameVersion,
        realms =
            mutableListOf(
                Realm(
                    id = id,
                    name = name,
                    slug = slug,
                    locale = Locale.EN_GB,
                    region = regionDbo,
                    timezone = "UTC",
                    category = if (id < 0) "Commodity" else "Forever",
                    gameVersion = gameVersion,
                ),
            ),
        auctionHouse =
            AuctionHouse(
                connectedId = id,
                region = regionDbo.type,
                lastModified = seededAt,
                lastRequested = null,
                nextUpdate = seededAt,
                lowestDelay = 60,
                avgDelay = 60,
                highestDelay = 60,
                updateAttempts = 0,
                gameVersion = gameVersion,
            ),
    )

    fun updateLatestDump(
        connectedId: Int,
        lastModified: Instant,
    ) {
        val connectedRealm = connectedRealmRepository.findById(connectedId)
        if (connectedRealm.isPresent) {
            val house = connectedRealm.get().auctionHouse
            house.lastModified = lastModified
            house.nextUpdate = lastModified.plusSeconds(house.avgDelay * 60)
            connectedRealmRepository.save(connectedRealm.get())
        }
    }

    fun getById(id: Int): ConnectedRealm? {
        val connectedRealm = connectedRealmRepository.findById(id).orElse(null) ?: return null
        val authoritativeAuctionHouse =
            auctionHouseEntityRepository
                .findByConnectedId(id)
                .orElse(null) ?: return connectedRealm

        if (connectedRealm.auctionHouse.id == authoritativeAuctionHouse.id) {
            return connectedRealm
        }

        connectedRealm.auctionHouse = authoritativeAuctionHouse
        return connectedRealmRepository.save(connectedRealm)
    }

    fun getAllForRegion(region: Region) = connectedRealmRepository.findAllByRegion(region)

    fun getAndUpdate(
        region: Region,
        gameVersion: GameVersion = GameVersion.RETAIL,
    ): Mono<List<ConnectedRealm>> {
        log.info("Fetching {} connected realms for region: {}", gameVersion.code, region.name)

        return blizzardConnectedRealmApiClient
            .getConnectedRealmIndex(region, gameVersion)
            .doOnError { error ->
                log.error("Failed to fetch connected realm index for region ${region.name}: $error")
            }.flatMapMany { index ->
                log.info(
                    "Successfully fetched connected realm index for region ${region.name}. Found ${index.connectedRealms.size} realms.",
                )

                Flux
                    .fromIterable(index.connectedRealms)
                    .flatMap({ realm -> fetchRealm(realm, region, gameVersion) }, 1)
            }.collectList()
            .flatMap { connectedRealms ->
                Mono
                    .fromCallable { connectedRealmBulkSyncService.sync(connectedRealms) }
                    .subscribeOn(Schedulers.boundedElastic())
            }.doOnSuccess {
                log.info("Successfully processed all connected realms for region: ${region.name}")
            }.doOnError { error ->
                log.error("Error occurred while processing connected realms for region ${region.name}: $error")
            }
    }

    private fun fetchRealm(
        realm: Href,
        region: Region,
        gameVersion: GameVersion,
    ): Mono<ConnectedRealm> =
        blizzardConnectedRealmApiClient
            .getConnectedRealm(realm)
            .doOnSubscribe {
                log.debug("Fetching realm data for ${realm.href}")
            }.doOnError { error ->
                log.error("Failed to fetch realm data for ${realm.href}: $error")
            }.map { connectedRealmDTO ->
                log.debug("Successfully fetched realm data for ${realm.href}")
                val payloadRegions = connectedRealmDTO.realms.mapNotNull { it.payloadRegion() }.toSet()
                if (payloadRegions.isNotEmpty() && payloadRegions != setOf(region)) {
                    log.warn(
                        "Realm {} returned payload regions {} while fetched under {}. Using fetch context as source of truth.",
                        connectedRealmDTO.id,
                        payloadRegions,
                        region,
                    )
                }
                connectedRealmDTO.toDBO(region, gameVersion)
            }
}
