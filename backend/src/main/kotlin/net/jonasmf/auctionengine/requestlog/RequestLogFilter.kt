package net.jonasmf.auctionengine.requestlog

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import net.jonasmf.auctionengine.interceptor.CORRELATION_ID_MDC_KEY
import org.slf4j.MDC
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/** Runs right inside the correlation filter and tells [RequestLogCapture] how the request ended. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
class RequestLogFilter(
    private val capture: RequestLogCapture,
) : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        try {
            filterChain.doFilter(request, response)
        } finally {
            // Async (suspend) handlers finish later; their buffers are decided by the stale sweep instead.
            if (!request.isAsyncStarted) MDC.get(CORRELATION_ID_MDC_KEY)?.let { capture.finish(it, response.status) }
        }
    }
}
