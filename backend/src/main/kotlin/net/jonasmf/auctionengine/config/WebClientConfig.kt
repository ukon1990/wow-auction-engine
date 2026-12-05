package net.jonasmf.auctionengine.config

import io.micrometer.observation.ObservationRegistry
import net.jonasmf.auctionengine.health.BlizzardApiStatusTracker
import net.jonasmf.auctionengine.integration.blizzard.authHeaderFilterFunction
import net.jonasmf.auctionengine.interceptor.correlationHeadersFilter
import net.jonasmf.auctionengine.integration.blizzard.AuthService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.codec.json.JacksonJsonDecoder
import org.springframework.http.codec.json.JacksonJsonEncoder
import org.springframework.web.reactive.function.client.ExchangeStrategies
import org.springframework.web.reactive.function.client.WebClient

private const val BLIZZARD_WEBCLIENT_MAX_IN_MEMORY_BYTES = 4 * 1024 * 1024

/** Codecs for Blizzard API calls; JSON goes through [JsonMappers.blizzardApi]. */
fun blizzardExchangeStrategies(): ExchangeStrategies =
    ExchangeStrategies
        .builder()
        .codecs { codecs ->
            codecs.defaultCodecs().maxInMemorySize(BLIZZARD_WEBCLIENT_MAX_IN_MEMORY_BYTES)
            codecs.defaultCodecs().jacksonJsonDecoder(JacksonJsonDecoder(JsonMappers.blizzardApi))
            codecs.defaultCodecs().jacksonJsonEncoder(JacksonJsonEncoder(JsonMappers.blizzardApi))
        }.build()

fun blizzardWebClientBuilder(observations: ObservationRegistry = ObservationRegistry.NOOP): WebClient.Builder =
    WebClient.builder().exchangeStrategies(blizzardExchangeStrategies()).observationRegistry(observations)

@Configuration
class WebClientConfig(
    private val blizzardApiProperties: BlizzardApiProperties,
    private val observations: ObservationRegistry,
) {
    @Bean
    fun webClientBuilder(): WebClient.Builder = blizzardWebClientBuilder(observations)

    @Bean
    fun webClientWithAuth(
        authService: AuthService,
        apiStatus: BlizzardApiStatusTracker,
    ): WebClient =
        webClientBuilder()
            .filter(correlationHeadersFilter())
            .filter(apiStatus.filter())
            .filter(authHeaderFilterFunction(authService, blizzardApiProperties))
            .build()
}
