package net.jonasmf.tradewright.desktop

import kotlin.test.Test
import kotlin.test.assertEquals

class AppConfigTest {
    @Test
    fun `site argument wins over the environment`() {
        val config =
            loadAppConfig(
                env = mapOf("TRADEWRIGHT_URL" to "http://localhost:4200/en/app"),
                args = listOf("--site", "http://localhost:4310/en/app"),
            )

        assertEquals("http://localhost:4310", config.siteOrigin)
        assertEquals("http://localhost:4310/en/app", config.startUrl("de"))
    }

    @Test
    fun `without a site argument the environment and then production apply`() {
        assertEquals("http://localhost:4200", loadAppConfig(mapOf("TRADEWRIGHT_URL" to "http://localhost:4200/en")).siteOrigin)
        assertEquals("https://tw.jonaskf.net/de/app", loadAppConfig(emptyMap(), listOf("--hidden")).startUrl("de"))
    }

    @Test
    fun `the Cognito host is the production one unless the argument or environment names another`() {
        val env = mapOf("TRADEWRIGHT_AUTH_HOST" to "dev.auth.eu-north-1.amazoncognito.com")
        assertEquals(DEFAULT_AUTH_HOST, loadAppConfig(emptyMap()).authHost)
        assertEquals("dev.auth.eu-north-1.amazoncognito.com", loadAppConfig(env).authHost)
        assertEquals("local.example.test", loadAppConfig(env, listOf("--auth-host", "local.example.test")).authHost)
    }
}
