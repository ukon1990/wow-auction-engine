package net.jonasmf.auctionengine.integration.blizzard

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.domain.profession.Profession
import net.jonasmf.auctionengine.domain.profession.SkillTier
import net.jonasmf.auctionengine.profession.dto.ProfessionDTO
import net.jonasmf.auctionengine.profession.dto.ProfessionIndexDTO
import net.jonasmf.auctionengine.profession.dto.SkillTierDTO
import net.jonasmf.auctionengine.item.toDomain
import net.jonasmf.auctionengine.profession.toDomain
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.bodyToMono
import java.time.Duration
import java.time.Instant

private const val PROFESSION_API_RETRY_ATTEMPTS = 3L
private val PROFESSION_API_RETRY_BACKOFF: Duration = Duration.ofSeconds(2)

const val PROFESSION_BASE_PATH = "/data/wow/profession"
const val PROFESSION_INDEX_PATH = "$PROFESSION_BASE_PATH/index"

@Component
class ProfessionApiClient(
    private val blizzardApiSupport: BlizzardApiSupport,
) {
    private val logger: Logger = LoggerFactory.getLogger(ProfessionApiClient::class.java)

    fun getAll(): List<Profession> = getAll(blizzardApiSupport.defaultRegion())

    fun getAll(
        region: Region,
        gameVersion: GameVersion = GameVersion.RETAIL,
    ): List<Profession> {
        val uri =
            blizzardApiSupport.buildRegionalUri(
                region = region,
                path = PROFESSION_INDEX_PATH,
                namespace = blizzardApiSupport.staticNamespace(region, gameVersion),
            )
        val index =
            blizzardApiSupport
                .webClient()
                .get()
                .uri(uri)
                .retrieve()
                .bodyToMono<ProfessionIndexDTO>()
                .onErrorMap { error ->
                    BlizzardApiClientException.from(
                        error = error,
                        operation = "fetch profession index",
                        url = uri,
                        timeout = PROFESSION_API_RETRY_BACKOFF,
                    )
                }.retryTransientBlizzardFailures(
                    maxRetries = PROFESSION_API_RETRY_ATTEMPTS,
                    backoff = PROFESSION_API_RETRY_BACKOFF,
                ).doOnError { error ->
                    logger.logBlizzardHttpFailure(error)
                }.block()!!

        return index.professions.mapNotNull { profession ->
            runCatching { getById(profession.id, region, gameVersion) }
                .onFailure { error ->
                    logger.warn(
                        "Skipping profession {} for region {} after fetch failure: {}",
                        profession.id,
                        region,
                        error.message ?: error::class.simpleName ?: "unknown error",
                    )
                }.getOrNull()
        }
    }

    fun getSkillTier(
        professionId: Int,
        skillTierId: Int,
    ): SkillTier = getSkillTier(professionId, skillTierId, blizzardApiSupport.defaultRegion())

    fun getSkillTier(
        professionId: Int,
        skillTierId: Int,
        region: Region,
        gameVersion: GameVersion = GameVersion.RETAIL,
    ): SkillTier {
        val uri =
            blizzardApiSupport.buildRegionalUri(
                region = region,
                path = "$PROFESSION_BASE_PATH/$professionId/skill-tier/$skillTierId",
                namespace = blizzardApiSupport.staticNamespace(region, gameVersion),
            )
        val skillTier =
            blizzardApiSupport
                .webClient()
                .get()
                .uri(uri)
                .retrieve()
                .bodyToMono<SkillTierDTO>()
                .onErrorMap { error ->
                    BlizzardApiClientException.from(
                        error = error,
                        operation = "fetch profession skill tier",
                        url = uri,
                        timeout = PROFESSION_API_RETRY_BACKOFF,
                    )
                }.retryTransientBlizzardFailures(
                    maxRetries = PROFESSION_API_RETRY_ATTEMPTS,
                    backoff = PROFESSION_API_RETRY_BACKOFF,
                ).doOnError { error ->
                    logger.logBlizzardHttpFailure(error)
                }.block()!!
        return skillTier.toDomain()
    }

    fun getById(id: Int): Profession = getById(id, blizzardApiSupport.defaultRegion())

    fun getById(
        id: Int,
        region: Region,
        gameVersion: GameVersion = GameVersion.RETAIL,
    ): Profession {
        val uri =
            blizzardApiSupport.buildRegionalUri(
                region = region,
                path = "$PROFESSION_BASE_PATH/$id",
                namespace = blizzardApiSupport.staticNamespace(region, gameVersion),
            )
        val response =
            blizzardApiSupport
                .webClient()
                .get()
                .uri(uri)
                .retrieve()
                .toEntity(ProfessionDTO::class.java)
                .onErrorMap { error ->
                    BlizzardApiClientException.from(
                        error = error,
                        operation = "fetch profession",
                        url = uri,
                        timeout = PROFESSION_API_RETRY_BACKOFF,
                    )
                }.retryTransientBlizzardFailures(
                    maxRetries = PROFESSION_API_RETRY_ATTEMPTS,
                    backoff = PROFESSION_API_RETRY_BACKOFF,
                ).doOnError { error ->
                    logger.logBlizzardHttpFailure(error)
                }.block()!!
        val profession = requireNotNull(response.body) { "Profession body missing for $uri" }
        val skillTiers =
            profession.skillTiers.mapNotNull { tier ->
                runCatching { getSkillTier(profession.id, tier.id, region, gameVersion) }
                    .onFailure { error ->
                        logger.warn(
                            "Skipping skill tier {} for profession {} region {} after fetch failure: {}",
                            tier.id,
                            profession.id,
                            region,
                            error.message ?: error::class.simpleName ?: "unknown error",
                        )
                    }.getOrNull()
            }
        return profession.toDomain(
            skillTiers = skillTiers,
            lastModified =
                response.headers.lastModified
                    .takeIf { it > 0 }
                    ?.let(Instant::ofEpochMilli),
        )
    }
}
