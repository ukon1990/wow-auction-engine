package net.jonasmf.auctionengine.analytics

import net.jonasmf.auctionengine.generated.api.AdminAnalyticsApi
import net.jonasmf.auctionengine.generated.api.AnalyticsApi
import net.jonasmf.auctionengine.generated.model.AdminAnalyticsReport
import net.jonasmf.auctionengine.generated.model.AdminAnalyticsSummary
import net.jonasmf.auctionengine.generated.model.AdminRequestLogLine
import net.jonasmf.auctionengine.generated.model.AnalyticsEventBatch
import net.jonasmf.auctionengine.requestlog.RequestLogRepository
import net.jonasmf.auctionengine.generated.model.AdminAnalyticsMinute
import net.jonasmf.auctionengine.requestlog.RequestLogLine
import net.jonasmf.auctionengine.generated.model.AdminTraceSpan
import net.jonasmf.auctionengine.tracing.TraceSpan
import net.jonasmf.auctionengine.tracing.TraceSpanRepository
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes

@RestController
class AnalyticsController(
    private val ingest: AnalyticsIngestService,
    private val reports: AnalyticsReportService,
    private val requestLogs: RequestLogRepository,
    private val traceSpans: TraceSpanRepository,
) : AnalyticsApi,
    AdminAnalyticsApi {
    /** Runs on the request thread up to its first suspension, so the request and security context are still bound. */
    override suspend fun recordAnalyticsEvents(analyticsEventBatch: AnalyticsEventBatch): ResponseEntity<Unit> {
        ingest.record(analyticsEventBatch.events, currentClient(), analyticsEventBatch.limited == true)
        return ResponseEntity.noContent().build()
    }

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun getAdminAnalyticsReport(
        range: String,
        excludeAdmins: Boolean,
    ): ResponseEntity<AdminAnalyticsReport> = ResponseEntity.ok(reports.report(range, excludeAdmins))

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun getAdminAnalyticsSummary(): ResponseEntity<AdminAnalyticsSummary> =
        ResponseEntity.ok(reports.summary())

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun getAdminRequestLog(correlationId: UUID): ResponseEntity<List<AdminRequestLogLine>> =
        ResponseEntity.ok(requestLogs.find(correlationId.toString()).map { it.toApi() })

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun getAdminTrace(correlationId: String): ResponseEntity<List<AdminTraceSpan>> =
        ResponseEntity.ok(traceSpans.find(correlationId).map { it.toApi() })

    @PreAuthorize("hasAuthority('admin')")
    override suspend fun getAdminAnalyticsMinute(at: OffsetDateTime): ResponseEntity<AdminAnalyticsMinute> {
        val minute = at.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime().truncatedTo(ChronoUnit.MINUTES)
        return ResponseEntity.ok(
            AdminAnalyticsMinute(
                apiRoutes = reports.routesAround(minute),
                logs = requestLogs.findBetween(minute, minute.plusMinutes(1)).map { it.toApi() },
                spans = traceSpans.findRootedBetween(minute, minute.plusMinutes(1)).map { it.toApi() },
            ),
        )
    }
}

private fun currentClient(): AnalyticsClient {
    val request = (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request
    val forwarded = request?.getHeader("X-Forwarded-For")?.substringBefore(',')?.trim()?.takeIf { it.isNotEmpty() }
    val authentication = SecurityContextHolder.getContext().authentication as? JwtAuthenticationToken
    val role =
        when {
            authentication == null -> "anonymous"
            authentication.authorities.any { it.authority == "admin" } -> "admin"
            else -> "user"
        }
    return AnalyticsClient(forwarded ?: request?.remoteAddr, request?.getHeader("User-Agent"), role)
}

private fun RequestLogLine.toApi() =
    AdminRequestLogLine(loggedAt.atOffset(ZoneOffset.UTC), level, logger, message, correlationId)

private fun TraceSpan.toApi() =
    AdminTraceSpan(
        correlationId = correlationId,
        traceId = traceId,
        spanId = spanId,
        name = name,
        startedAt = startedAt.atOffset(ZoneOffset.UTC),
        durationMicros = durationMicros,
        attributes = attributes,
        parentId = parentId,
    )
