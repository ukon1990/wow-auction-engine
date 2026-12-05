package net.jonasmf.auctionengine.integration.blizzard

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.testsupport.BlizzardApiCallSupport.Companion.buildWebClient
import net.jonasmf.auctionengine.testsupport.BlizzardApiCallSupport.Companion.createSupport
import net.jonasmf.auctionengine.testsupport.BlizzardApiCallSupport.Companion.okJson
import net.jonasmf.auctionengine.testsupport.loadFixture
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import reactor.core.publisher.Mono
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ItemApiClientTest {
    @Test
    fun `getById returns item details from fixtures`() {
        val webClient = buildWebClient { handleRequest(it) }
        val client = ItemApiClient(createSupport(webClient))
        val itemIds = listOf(171374, 171388, 171391, 171412, 171428, 171441, 171828, 172230, 180733, 251285)

        val items = itemIds.map { itemId -> client.getById(itemId, Region.Europe) }

        assertEquals(itemIds, items.map { it.id })
        assertEquals("ON_EQUIP", items.first().binding?.type)
        assertEquals(
            "Armor",
            items
                .first()
                .itemClass.name.en_US,
        )
        assertNotNull(items[1].binding)
        assertEquals(true, items[5].isStackable)
        assertEquals(true, items[0].appearances.isNotEmpty())
    }

    @Test
    fun `a Forever item Blizzard lacks in the Forever namespace is read from Classic Era`() {
        val namespaces = mutableListOf<String>()
        val webClient =
            buildWebClient { request ->
                val namespace = request.url().query.substringAfter("namespace=").substringBefore('&')
                namespaces += namespace
                if (namespace == "static-forever-eu") {
                    Mono.just(ClientResponse.create(HttpStatus.NOT_FOUND).build())
                } else {
                    handleRequest(request)
                }
            }

        val item = ItemApiClient(createSupport(webClient)).getById(171374, Region.Europe, GameVersion.FOREVER)

        assertEquals(171374, item.id)
        assertEquals(listOf("static-forever-eu", "static-classic1x-eu"), namespaces)
    }

    @Test
    fun `a Forever 404 in Classic Era too and other Forever errors surface without more calls`() {
        val calls = mutableListOf<String>()
        fun client(status: HttpStatus) =
            ItemApiClient(
                createSupport(
                    buildWebClient { request ->
                        calls += request.url().query.substringAfter("namespace=").substringBefore('&')
                        Mono.just(ClientResponse.create(status).build())
                    },
                ),
            )

        val notFound = assertFailsWith<BlizzardApiClientException> { client(HttpStatus.NOT_FOUND).getById(1, Region.Europe, GameVersion.FOREVER) }
        assertTrue(notFound.isNotFound)
        assertEquals(listOf("static-forever-eu", "static-classic1x-eu"), calls)

        calls.clear()
        assertFailsWith<BlizzardApiClientException> { client(HttpStatus.BAD_REQUEST).getById(1, Region.Europe, GameVersion.FOREVER) }
        assertEquals(listOf("static-forever-eu"), calls)
    }

    private fun itemById(id: Int): String = loadFixture(this, "/blizzard/item/$id-response.json")

    private fun handleRequest(request: ClientRequest): Mono<ClientResponse> {
        val path = request.url().path
        return when {
            path.matches(Regex(".*/item/\\d+$")) -> okJson(itemById(path.substringAfterLast('/').toInt()))
            else -> error("Unexpected request: ${request.method()} ${request.url()}")
        }
    }
}
