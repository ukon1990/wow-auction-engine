package net.jonasmf.auctionengine.integration.blizzard

import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses
import net.jonasmf.auctionengine.config.JsonMappers
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.auction.dto.AuctionDTO
import net.jonasmf.auctionengine.auction.dto.AuctionDataResponse
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.core.io.buffer.DataBuffer
import org.springframework.core.io.buffer.DataBufferUtils
import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Component
import reactor.core.publisher.Mono
import reactor.core.scheduler.Schedulers
import tools.jackson.core.JsonToken
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Duration
import kotlin.io.path.createTempFile

private const val AUCTION_DEFAULT_LOCALE = "en_US"
private const val FAR_FUTURE_IF_MODIFIED_SINCE = "Sat, 14 Mar 3000 20:07:10 GMT"
private val AUCTION_METADATA_TIMEOUT: Duration = Duration.ofSeconds(30)
private val AUCTION_DOWNLOAD_TIMEOUT: Duration = Duration.ofMinutes(3)

data class DownloadedAuctionPayload(
    val path: Path,
    val contentLength: Long?,
)

@Component
class BlizzardAuctionApiClient(
    private val blizzardApiSupport: BlizzardApiSupport,
) {
    private val logger: Logger = LoggerFactory.getLogger(BlizzardAuctionApiClient::class.java)

    fun getLatestAuctionDump(
        id: Int,
        region: Region,
        gameVersion: GameVersion = GameVersion.RETAIL,
    ): Mono<AuctionDataResponse> {
        val foreverHouse = ForeverHouses.byConnectedId(id).takeIf { gameVersion == GameVersion.FOREVER }
        val path =
            when {
                foreverHouse != null ->
                    "ruleset/${foreverHouse.ruleset.id}/auctions/${foreverHouse.ahId}" + if (id < 0) "/commodities" else ""
                id < 0 -> "auctions/commodities"
                else -> "connected-realm/$id/auctions"
            }
        val url =
            blizzardApiSupport.buildRegionalUri(
                region = region,
                path = path,
                namespace = blizzardApiSupport.dynamicNamespace(region, gameVersion),
                locale = AUCTION_DEFAULT_LOCALE,
            )

        logger.debug("Fetching latest auction dump for id={}, region={}, path={}", id, region, path)

        return blizzardApiSupport
            .webClient()
            .get()
            .uri(url)
            .header(HttpHeaders.IF_MODIFIED_SINCE, FAR_FUTURE_IF_MODIFIED_SINCE)
            .retrieve()
            .toBodilessEntity()
            .timeout(AUCTION_METADATA_TIMEOUT)
            .onErrorMap { error ->
                BlizzardApiClientException.from(
                    error = error,
                    operation = "fetch latest auction dump metadata",
                    url = url,
                    realmId = id,
                    timeout = AUCTION_METADATA_TIMEOUT,
                )
            }.doOnError { error ->
                logger.logBlizzardHttpFailure(error)
            }.map { response ->
                AuctionDataResponse(
                    lastModified = response.headers.lastModified,
                    url = url,
                )
            }.doOnNext {
                logger.info("Fetched latest auction dump metadata for id={} with lastModified={}", id, it.lastModified)
            }.subscribeOn(Schedulers.boundedElastic())
    }

    /** Empty Forever houses answer without an `auctions` key; [allowMissingAuctions] accepts that. */
    fun downloadAuctionData(
        url: String,
        allowMissingAuctions: Boolean = false,
    ): Mono<DownloadedAuctionPayload> =
        Mono
            .fromCallable { createTempFile(prefix = "auction-payload-", suffix = ".json") }
            .flatMap { tempFile ->
                blizzardApiSupport
                    .webClient()
                    .get()
                    .uri(url)
                    .exchangeToMono { response ->
                        if (response.statusCode().isError) {
                            response.createException().flatMap { Mono.error(it) }
                        } else {
                            val contentLength =
                                response
                                    .headers()
                                    .contentLength()
                                    .takeIf { it.isPresent }
                                    ?.asLong
                            logger.info(
                                "Starting auction payload download from {} with contentLength={}B into {}",
                                url,
                                contentLength ?: "unknown",
                                tempFile,
                            )
                            DataBufferUtils
                                .write(
                                    response.bodyToFlux(DataBuffer::class.java),
                                    tempFile,
                                    StandardOpenOption.CREATE,
                                    StandardOpenOption.TRUNCATE_EXISTING,
                                ).thenReturn(
                                    DownloadedAuctionPayload(
                                        path = tempFile,
                                        contentLength = contentLength,
                                    ),
                                )
                        }
                    }.timeout(AUCTION_DOWNLOAD_TIMEOUT)
                    .onErrorResume { error ->
                        tempFile.toFile().delete()
                        Mono.error(error)
                    }.flatMap { payload ->
                        try {
                            validateDownloadedPayload(payload, allowMissingAuctions)
                            Mono.just(payload)
                        } catch (error: Exception) {
                            payload.path.toFile().delete()
                            Mono.error(error)
                        }
                    }
            }.doOnNext { payload ->
                logger.info(
                    "Completed auction payload download from {} into {} with contentLength={}B",
                    url,
                    payload.path,
                    payload.contentLength ?: "unknown",
                )
            }.onErrorMap { error ->
                BlizzardApiClientException.from(
                    error = error,
                    operation = "download auction payload",
                    url = url,
                    timeout = AUCTION_DOWNLOAD_TIMEOUT,
                )
            }.doOnError { error ->
                logger.logBlizzardHttpFailure(error)
            }

    private fun validateDownloadedPayload(
        payload: DownloadedAuctionPayload,
        allowMissingAuctions: Boolean,
    ) {
        val mapper = JsonMappers.storage
        payload.path.toFile().inputStream().use { input ->
            mapper.createParser(input).use { parser ->
                require(parser.nextToken() == JsonToken.START_OBJECT) {
                    "Auction payload root must be a JSON object"
                }
                var foundAuctionsArray = false
                while (parser.nextToken() != JsonToken.END_OBJECT) {
                    val fieldName = parser.currentName()
                    parser.nextToken()
                    if (fieldName == "auctions") {
                        foundAuctionsArray = true
                        require(parser.currentToken() == JsonToken.START_ARRAY) {
                            "Auction payload field 'auctions' must be an array"
                        }
                        while (parser.nextToken() != JsonToken.END_ARRAY) {
                            mapper.readValue(parser, AuctionDTO::class.java)
                        }
                    } else {
                        parser.skipChildren()
                    }
                }
                require(foundAuctionsArray || allowMissingAuctions) { "Auction payload did not contain an 'auctions' array" }
            }
        }
    }
}
