package net.jonasmf.auctionengine.integration.blizzard

import net.jonasmf.auctionengine.config.BlizzardApiProperties
import net.jonasmf.auctionengine.constant.Region
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import reactor.core.publisher.Mono
import java.net.URI

class AuthFilterTest {
    private val authService = mock(AuthService::class.java)
    private val properties =
        BlizzardApiProperties(
            baseUrl = "api.blizzard.com/data/wow/",
            tokenUrl = "https://oauth.blizzard.test/token",
            clientId = "id",
            clientSecret = "secret",
            regions = listOf(Region.Europe),
        )

    @ParameterizedTest
    @CsvSource(
        "https://eu.api.blizzard.com/data/wow/item/1, true",
        "https://eu.api.blizzard.com/profile/wow/character/draenor/name/professions, true",
        "https://public-data.tradeskillmaster.com/retail/items, false",
        "https://api.blizzard.com.example.org/profile, false",
    )
    fun `adds the Blizzard token only for Blizzard API hosts`(
        url: String,
        expectToken: Boolean,
    ) {
        `when`(authService.ensureToken()).thenReturn(Mono.just("token"))
        var sentAuthorization: String? = null
        val filter = authHeaderFilterFunction(authService, properties)

        filter
            .filter(ClientRequest.create(HttpMethod.GET, URI.create(url)).build()) { request ->
                sentAuthorization = request.headers().getFirst("Authorization")
                Mono.just(ClientResponse.create(HttpStatus.OK).build())
            }.block()

        assertThat(sentAuthorization).isEqualTo(if (expectToken) "Bearer token" else null)
    }
}
