package net.jonasmf.auctionengine.dashboard

import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import org.springframework.web.server.ResponseStatusException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class DashboardRateLimiterTest {
    private val limiter =
        DashboardRateLimiter(previewLimit = 2, rowsLimit = 3, searchLimit = 1).apply { clock = Clock.fixed(Instant.parse("2026-05-01T12:00:30Z"), ZoneOffset.UTC) }

    @AfterEach
    fun clearRequest() = RequestContextHolder.resetRequestAttributes()

    @Test
    fun `a spoofed left-most forwarded hop does not get a fresh bucket`() {
        acquireFrom("spoofed-1, 203.0.113.7")
        acquireFrom("spoofed-2, 203.0.113.7")

        assertThatThrownBy { acquireFrom("spoofed-3, 203.0.113.7") }.isInstanceOf(ResponseStatusException::class.java)
        assertThatCode { acquireFrom("198.51.100.1") }.doesNotThrowAnyException()
    }

    @Test
    fun `new callers share one bucket once the map is full`() {
        repeat(10_000) { acquireFrom("10.0.${it / 256}.${it % 256}") }
        acquireFrom("192.0.2.1")
        acquireFrom("192.0.2.2")

        assertThatThrownBy { acquireFrom("192.0.2.3") }.isInstanceOf(ResponseStatusException::class.java)
        assertThatCode { acquireFrom("10.0.0.0") }.doesNotThrowAnyException()
    }

    @Test
    fun `saved dashboard rows and searches have their own budgets`() {
        repeat(2) { acquireFrom("203.0.113.7") }

        repeat(3) { acquireFrom("203.0.113.7", rows = true) }
        assertThatThrownBy { acquireFrom("203.0.113.7", rows = true) }.isInstanceOf(ResponseStatusException::class.java)
        limiter.acquireSearch("user-1")
        assertThatThrownBy { limiter.acquireSearch("user-1") }.isInstanceOf(ResponseStatusException::class.java)
    }

    private fun acquireFrom(
        forwardedFor: String,
        rows: Boolean = false,
    ) {
        val request = MockHttpServletRequest().apply { addHeader("X-Forwarded-For", forwardedFor) }
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))
        if (rows) limiter.acquireRows(viewerSubject = null) else limiter.acquirePreview(viewerSubject = null)
    }
}
