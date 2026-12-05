package net.jonasmf.auctionengine.config

import io.micrometer.observation.ObservationRegistry
import net.jonasmf.auctionengine.health.BlizzardApiStatusTracker
import net.jonasmf.auctionengine.interceptor.correlationHeadersFilter
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.reactive.function.client.WebClient

@Configuration
class AuthWebClientConfig(
    private val blizzardApiProperties: BlizzardApiProperties,
    private val observations: ObservationRegistry,
) {
    @Bean
    fun authWebClient(apiStatus: BlizzardApiStatusTracker): WebClient =
        blizzardWebClientBuilder(observations)
            .baseUrl(blizzardApiProperties.tokenUrl) // You can set a base URL specific to auth if needed
            .filter(correlationHeadersFilter())
            .filter(apiStatus.filter())
            .build()
}
