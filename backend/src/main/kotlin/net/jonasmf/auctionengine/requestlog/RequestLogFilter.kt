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

private val CORRELATION_ID_ATTRIBUTE = RequestLogFilter::class.java.name + ".correlationId"

/**
 * Runs right inside the correlation filter and tells [RequestLogCapture] how the request ended. Async (suspend)
 * requests are decided when their async dispatch ends, which runs here again with the correlation id restored.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
class RequestLogFilter(
    private val capture: RequestLogCapture,
) : OncePerRequestFilter() {
    override fun shouldNotFilterAsyncDispatch() = false

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val correlationId =
            MDC.get(CORRELATION_ID_MDC_KEY)
                ?: (request.getAttribute(CORRELATION_ID_ATTRIBUTE) as? String)?.also { MDC.put(CORRELATION_ID_MDC_KEY, it) }
                ?: return filterChain.doFilter(request, response)
        request.setAttribute(CORRELATION_ID_ATTRIBUTE, correlationId)
        var status: Int? = null
        try {
            filterChain.doFilter(request, response)
        } catch (error: Exception) {
            // The container turns this into a 500 and logs it later, outside the request's MDC.
            capture.failed(correlationId, error)
            status = SERVER_ERROR
            throw error
        } finally {
            if (!request.isAsyncStarted) capture.finish(correlationId, status ?: response.status)
            if (isAsyncDispatch(request)) MDC.remove(CORRELATION_ID_MDC_KEY)
        }
    }

    private companion object {
        const val SERVER_ERROR = 500
    }
}
