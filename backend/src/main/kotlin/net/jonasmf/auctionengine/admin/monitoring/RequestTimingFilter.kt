package net.jonasmf.auctionengine.admin.monitoring

import jakarta.servlet.AsyncEvent
import jakarta.servlet.AsyncListener
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import net.jonasmf.auctionengine.interceptor.CORRELATION_ID_MDC_KEY
import org.slf4j.MDC
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.servlet.HandlerMapping

private const val NANOS_PER_MILLI = 1_000_000L

/**
 * Times every request into [RequestMetrics]. Runs right after the correlation filter so slow requests keep their
 * correlation id. Suspending controllers complete asynchronously, so those are recorded when the async work ends.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
class RequestTimingFilter(
    private val requestMetrics: RequestMetrics,
) : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val start = System.nanoTime()
        val correlationId = MDC.get(CORRELATION_ID_MDC_KEY)
        val record = {
            requestMetrics.record(
                method = request.method,
                routePattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE) as? String,
                status = response.status,
                durationMs = (System.nanoTime() - start) / NANOS_PER_MILLI,
                correlationId = correlationId,
            )
        }
        try {
            filterChain.doFilter(request, response)
        } finally {
            if (request.isAsyncStarted) request.asyncContext.addListener(OnComplete(record)) else record()
        }
    }

    private class OnComplete(
        private val action: () -> Unit,
    ) : AsyncListener {
        override fun onComplete(event: AsyncEvent) = action()

        override fun onTimeout(event: AsyncEvent) = Unit

        override fun onError(event: AsyncEvent) = Unit

        override fun onStartAsync(event: AsyncEvent) = Unit
    }
}
