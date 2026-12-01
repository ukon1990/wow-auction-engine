package net.jonasmf.auctionengine.integration.blizzard

import net.jonasmf.auctionengine.config.BlizzardApiProperties
import net.jonasmf.auctionengine.integration.blizzard.AuthService
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ExchangeFilterFunction
import java.net.URI

fun authHeaderFilterFunction(
    authService: AuthService,
    blizzardApiProperties: BlizzardApiProperties,
): ExchangeFilterFunction {
    val apiHost = blizzardApiHost(blizzardApiProperties.baseUrl)
    return ExchangeFilterFunction.ofRequestProcessor { clientRequest ->
        // Match the host, not the game-data base path: profile APIs live under /profile, outside /data/wow.
        val host = clientRequest.url().host.orEmpty()
        if (host != apiHost && !host.endsWith(".$apiHost")) {
            return@ofRequestProcessor reactor.core.publisher.Mono
                .just(clientRequest)
        }

        authService
            .ensureToken()
            .map { token ->
                ClientRequest
                    .from(clientRequest)
                    .header("Authorization", "Bearer $token")
                    .build()
            }
    }
}

internal fun blizzardApiHost(baseUrl: String): String =
    URI.create(if ("://" in baseUrl) baseUrl else "https://$baseUrl").host.orEmpty()
