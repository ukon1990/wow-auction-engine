package net.jonasmf.auctionengine.health

import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.net.URI
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class BlizzardApiStatusTrackerTest {
    @Test
    fun `counts outcomes per region and area and writes finished minutes`() {
        val repository = mockk<BlizzardApiStatusRepository>(relaxed = true)
        val clock = MutableClock(Instant.parse("2026-12-05T10:00:30Z"))
        val tracker = BlizzardApiStatusTracker(repository, clock)
        val url = URI("https://eu.api.blizzard.com/data/wow/item/19019")
        listOf(200, 200, 404, 429, 503, null).forEach { tracker.record(url, it, System.nanoTime()) }

        tracker.flush()
        verify(exactly = 0) { repository.add(any(), any()) }

        clock.now = clock.now.plusSeconds(60)
        tracker.flush()
        val counts = slot<BlizzardCallCounts>()
        verify { repository.add(BlizzardCallKey(LocalDateTime.parse("2026-12-05T10:00"), "eu", "item"), capture(counts)) }
        assertEquals(listOf(2, 1, 2, 1), counts.captured.run { listOf(ok, clientErrors, serverErrors, rateLimited) })
    }

    @Test
    fun `a refused token request is a failure, not a client error`() {
        val repository = mockk<BlizzardApiStatusRepository>(relaxed = true)
        val clock = MutableClock(Instant.parse("2026-12-05T10:00:30Z"))
        val tracker = BlizzardApiStatusTracker(repository, clock)
        tracker.record(URI("https://eu.battle.net/oauth/token"), 401, System.nanoTime())

        clock.now = clock.now.plusSeconds(60)
        tracker.flush()

        val counts = slot<BlizzardCallCounts>()
        verify { repository.add(BlizzardCallKey(LocalDateTime.parse("2026-12-05T10:00"), "eu", "oauth"), capture(counts)) }
        assertEquals(listOf(0, 1), counts.captured.run { listOf(clientErrors, serverErrors) })
    }

    @Test
    fun `areas and regions come from the url`() {
        assertEquals("auctions", blizzardArea("/data/wow/connected-realm/1/auctions"))
        assertEquals("media", blizzardArea("/data/wow/media/item/1"))
        assertEquals("oauth", blizzardArea("/oauth/token"))
        assertEquals("profile", blizzardArea("/profile/wow/character/a/b"))
        assertEquals("eu", blizzardRegion(URI("https://eu.battle.net/oauth/token")))
        assertEquals("global", blizzardRegion(URI("http://localhost:8089/x")))
    }
}

private class MutableClock(
    var now: Instant,
) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId?) = this

    override fun instant() = now
}
