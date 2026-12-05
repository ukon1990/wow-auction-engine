package net.jonasmf.auctionengine.health

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import net.jonasmf.auctionengine.health.RuntimeHealthSnapshot
import net.jonasmf.auctionengine.health.RuntimeHealthTracker
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus

class HealthControllerTest {
    private val runtimeHealthTracker = mockk<RuntimeHealthTracker>()
    private val controller = HealthController(runtimeHealthTracker, mockk())

    @Test
    fun `health endpoint returns no content`() {
        every { runtimeHealthTracker.snapshot(any()) } returns RuntimeHealthSnapshot(healthy = true)

        val response = runBlocking { controller.health() }

        assertEquals(HttpStatus.NO_CONTENT, response.statusCode)
    }

    @Test
    fun `health endpoint returns service unavailable when runtime tracker is unhealthy`() {
        every { runtimeHealthTracker.snapshot(any()) } returns
            RuntimeHealthSnapshot(healthy = false, reason = "stalled")

        val response = runBlocking { controller.health() }

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.statusCode)
        assertEquals(null, response.headers.getFirst("X-Health-Reason"))
    }
}
