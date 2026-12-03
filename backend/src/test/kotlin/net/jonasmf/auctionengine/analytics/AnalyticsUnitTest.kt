package net.jonasmf.auctionengine.analytics

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class AnalyticsUnitTest {
    private class MutableClock(
        var now: Instant,
    ) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId?): Clock = this

        override fun instant(): Instant = now
    }

    @Test
    fun `visitor hash is stable within a day and changes with the next day's salt`() {
        val clock = MutableClock(Instant.parse("2026-12-02T10:00:00Z"))
        val hasher = VisitorHasher(clock)
        val morning = hasher.hash("203.0.113.7", "Firefox")

        clock.now = Instant.parse("2026-12-02T23:59:00Z")
        assertThat(hasher.hash("203.0.113.7", "Firefox")).isEqualTo(morning).hasSize(8)
        assertThat(hasher.hash("203.0.113.8", "Firefox")).isNotEqualTo(morning)

        clock.now = Instant.parse("2026-12-03T00:00:00Z")
        assertThat(hasher.hash("203.0.113.7", "Firefox")).isNotEqualTo(morning)
    }

    @Test
    fun `classifies user agents into coarse families`() {
        val iphone =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 Version/17.0 Mobile Safari/604.1"
        val edge = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/131.0 Safari/537.36 Edg/131.0"
        val tablet = "Mozilla/5.0 (Linux; Android 14; SM-X710) AppleWebKit/537.36 Chrome/131.0 Safari/537.36"

        assertThat(UserAgentClassifier.classify(iphone)).isEqualTo(UserAgentInfo("mobile", "Safari", "iOS", false))
        assertThat(UserAgentClassifier.classify(edge)).isEqualTo(UserAgentInfo("desktop", "Edge", "Windows", false))
        assertThat(UserAgentClassifier.classify(tablet).device).isEqualTo("tablet")
        assertThat(UserAgentClassifier.classify("curl/8.5.0").bot).isTrue()
        assertThat(UserAgentClassifier.classify(null).bot).isTrue()
    }

    @Test
    fun `keeps only the referrer host`() {
        assertThat(referrerHost("https://www.Google.com/search?q=secret")).isEqualTo("google.com")
        assertThat(referrerHost("not a url")).isNull()
        assertThat(referrerPath("https://www.reddit.com/r/wow/?q=secret")).isEqualTo("/r/wow")
        assertThat(referrerPath("https://www.reddit.com/")).isNull()
    }

    @Test
    fun `normalizes server and browser routes to the same shape`() {
        assertThat(normalizeRoute("/api/admin/items/{itemId}/recipes/{recipeId}")).isEqualTo("/admin/items/{id}/recipes/{id}")
        assertThat(normalizeRoute("/realms/{id}/{id}?x=1")).isEqualTo("/realms/{id}/{id}")
    }
}

class CountryLookupTest {
    @Test
    fun `returns no country without a database`() {
        assertThat(CountryLookup(AnalyticsProperties()).country("8.8.8.8")).isNull()
    }

    /** Runs only where the DB-IP file was downloaded (`backend/.geoip/`, see docs/analytics.md). */
    @Test
    fun `looks up the country code from a local database`() {
        val file = java.io.File(".geoip/dbip-country-lite.mmdb")
        org.junit.jupiter.api.Assumptions.assumeTrue(file.isFile)
        val lookup = CountryLookup(AnalyticsProperties(geoIpDatabase = file.path))

        assertThat(lookup.country("8.8.8.8")).isEqualTo("US")
        assertThat(lookup.country("not an ip")).isNull()
        lookup.close()
    }
}
