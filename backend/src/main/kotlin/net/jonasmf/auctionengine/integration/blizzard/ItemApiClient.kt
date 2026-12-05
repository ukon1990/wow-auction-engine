package net.jonasmf.auctionengine.integration.blizzard

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.domain.item.Item
import net.jonasmf.auctionengine.item.dto.ItemDTO
import net.jonasmf.auctionengine.item.toDomain
import net.jonasmf.auctionengine.profession.toDomain
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Duration

private const val ITEM_API_RETRY_ATTEMPTS = 3L
private val ITEM_API_RETRY_BACKOFF: Duration = Duration.ofSeconds(2)

const val ITEM_BASE_PATH = "/data/wow/item"
private const val CLASSIC_ERA_NAMESPACE_CODE = "classic1x"

interface ItemApiLookup {
    fun getById(
        id: Int,
        gameVersion: GameVersion,
    ): Item
}

@Component
class ItemApiClient(
    private val blizzardApiSupport: BlizzardApiSupport,
) : ItemApiLookup {
    private val logger: Logger = LoggerFactory.getLogger(ItemApiClient::class.java)

    override fun getById(
        id: Int,
        gameVersion: GameVersion,
    ): Item = getById(id, blizzardApiSupport.defaultRegion(), gameVersion)

    /**
     * Blizzard's Forever namespace lacks many vanilla items that its auction houses list; Classic Era
     * (`static-classic1x`), the game Forever is built on, has them, so a Forever 404 asks there.
     */
    fun getById(
        id: Int,
        region: Region,
        gameVersion: GameVersion = GameVersion.RETAIL,
    ): Item {
        val namespace = blizzardApiSupport.staticNamespace(region, gameVersion)
        if (gameVersion != GameVersion.FOREVER) return fetch(id, region, namespace)
        return try {
            fetch(id, region, namespace, logNotFound = false)
        } catch (error: BlizzardApiClientException) {
            if (!error.isNotFound) throw error
            fetch(id, region, "static-$CLASSIC_ERA_NAMESPACE_CODE-${region.code}")
        }
    }

    private fun fetch(
        id: Int,
        region: Region,
        namespace: String,
        logNotFound: Boolean = true,
    ): Item {
        val uri = blizzardApiSupport.buildRegionalUri(region = region, path = "$ITEM_BASE_PATH/$id", namespace = namespace)
        val item =
            blizzardApiSupport
                .webClient()
                .get()
                .uri(uri)
                .retrieve()
                .bodyToMono(ItemDTO::class.java)
                .onErrorMap { error ->
                    BlizzardApiClientException.from(
                        error = error,
                        operation = "fetch item",
                        url = uri,
                        timeout = ITEM_API_RETRY_BACKOFF,
                    )
                }.retryTransientBlizzardFailures(
                    maxRetries = ITEM_API_RETRY_ATTEMPTS,
                    backoff = ITEM_API_RETRY_BACKOFF,
                ).doOnError { error ->
                    if (logNotFound || (error as? BlizzardApiClientException)?.isNotFound != true) {
                        logger.logBlizzardHttpFailure(error)
                    }
                }.block()!!
        return item.toDomain()
    }
}
