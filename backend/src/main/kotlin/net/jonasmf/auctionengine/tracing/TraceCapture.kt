package net.jonasmf.auctionengine.tracing

import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.api.trace.StatusCode
import io.opentelemetry.context.Context
import io.opentelemetry.sdk.trace.ReadWriteSpan
import io.opentelemetry.sdk.trace.ReadableSpan
import io.opentelemetry.sdk.trace.SpanProcessor
import io.opentelemetry.sdk.trace.data.SpanData
import net.jonasmf.auctionengine.analytics.AnalyticsProperties
import net.jonasmf.auctionengine.interceptor.CORRELATION_ID_MDC_KEY
import org.slf4j.MDC
import org.springframework.beans.factory.ObjectProvider
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class TraceSpan(
    val correlationId: String,
    val traceId: String,
    val spanId: String,
    val parentId: String?,
    val name: String,
    val startedAt: LocalDateTime,
    val durationMicros: Long,
    val attributes: String,
)

/**
 * Buffers the spans of each trace in memory and keeps them only when the request ended in a 5xx, logged a warning or
 * an error (see [markImportant]), was slower than `trace-slow-ms` or was sampled; jobs only on error. A scheduled
 * flush writes kept spans to `request_trace_span`. Memory is bounded like the request log's: open traces, spans per
 * trace and kept spans are capped, and traces whose root never ends are dropped after a while.
 */
@Component
class TraceCapture(
    /** Lazy: the tracer provider needs this processor before the data source exists. */
    private val repository: ObjectProvider<TraceSpanRepository>,
    private val properties: AnalyticsProperties,
    private val clock: Clock,
) : SpanProcessor {
    private class Buffer(
        val startedAt: Instant,
    ) {
        val spans = ConcurrentLinkedQueue<TraceSpan>()
        val size = AtomicInteger()

        @Volatile var correlationId: String? = null

        @Volatile var important = false
    }

    private val open = ConcurrentHashMap<String, Buffer>()
    private val traceByCorrelation = ConcurrentHashMap<String, String>()
    private val kept = ConcurrentLinkedQueue<TraceSpan>()
    private val keptSize = AtomicInteger()

    override fun isStartRequired() = true

    override fun isEndRequired() = true

    override fun onStart(
        parentContext: Context,
        span: ReadWriteSpan,
    ) {
        val traceId = span.spanContext.traceId
        val buffer =
            open[traceId]
                ?: if (open.size < MAX_OPEN_TRACES) open.computeIfAbsent(traceId) { Buffer(clock.instant()) } else return
        if (buffer.correlationId == null) {
            MDC.get(CORRELATION_ID_MDC_KEY)?.let {
                buffer.correlationId = it
                traceByCorrelation[it] = traceId
            }
        }
    }

    override fun onEnd(span: ReadableSpan) {
        val buffer = open[span.spanContext.traceId] ?: return
        val root = !span.parentSpanContext.isValid || span.parentSpanContext.isRemote
        if (!root && buffer.size.incrementAndGet() > MAX_SPANS_PER_TRACE) return
        val data = span.toSpanData()
        if (data.status.statusCode == StatusCode.ERROR) buffer.important = true
        buffer.spans.add(data.toSpan())
        if (!root) return
        open.remove(data.traceId)
        buffer.correlationId?.let(traceByCorrelation::remove)
        val status = data.attributes.get(STATUS)?.toIntOrNull()?.takeIf { data.kind == SpanKind.SERVER }
        val keep =
            buffer.important ||
                (status != null && status >= SERVER_ERROR) ||
                (
                    status != null &&
                        (
                            data.endEpochNanos - data.startEpochNanos >= TimeUnit.MILLISECONDS.toNanos(properties.traceSlowMs) ||
                                ThreadLocalRandom.current().nextDouble() < properties.traceSampleRate
                        )
                )
        if (keep) keep(buffer, buffer.correlationId ?: data.traceId)
    }

    /** Called by the request log when a request logs a warning or an error, so its trace is kept too. */
    fun markImportant(correlationId: String) {
        traceByCorrelation[correlationId]?.let { open[it] }?.important = true
    }

    @Scheduled(fixedDelayString = "PT5S")
    fun flush() {
        val stale = clock.instant().minusSeconds(STALE_AFTER_SECONDS)
        open.entries.removeIf { (_, buffer) ->
            (buffer.startedAt < stale).also { if (it) buffer.correlationId?.let(traceByCorrelation::remove) }
        }
        val batch = generateSequence { kept.poll() }.take(MAX_KEPT_SPANS).toList()
        keptSize.addAndGet(-batch.size)
        if (batch.isEmpty()) return
        runCatching { repository.getObject().insert(batch) }
    }

    private fun keep(
        buffer: Buffer,
        correlationId: String,
    ) {
        for (span in buffer.spans) {
            if (keptSize.incrementAndGet() > MAX_KEPT_SPANS) {
                keptSize.decrementAndGet()
                return
            }
            kept.add(span.copy(correlationId = correlationId))
        }
    }

    private fun SpanData.toSpan() =
        TraceSpan(
            correlationId = "",
            traceId = traceId,
            spanId = spanId,
            parentId = parentSpanContext.takeIf { it.isValid }?.spanId,
            name = name.take(MAX_NAME_LENGTH),
            startedAt = LocalDateTime.ofEpochSecond(startEpochNanos / NANOS, (startEpochNanos % NANOS).toInt(), ZoneOffset.UTC),
            durationMicros = (endEpochNanos - startEpochNanos) / NANOS_PER_MICRO,
            attributes =
                attributes
                    .asMap()
                    .filterKeys { it.key in SAFE_ATTRIBUTES }
                    .entries
                    .joinToString(", ") { "${it.key.key}=${it.value}" }
                    .take(MAX_ATTRIBUTES_LENGTH),
        )

    private companion object {
        val STATUS: AttributeKey<String> = AttributeKey.stringKey("status")

        /** Route templates, status, masked SQL, host and job or method names; never URLs, headers or bodies. */
        val SAFE_ATTRIBUTES = setOf("status", "method", "uri", "outcome", "exception", "client.name", "sql", "job", "class")
        const val MAX_OPEN_TRACES = 300
        const val MAX_SPANS_PER_TRACE = 150
        const val MAX_KEPT_SPANS = 10_000
        const val MAX_NAME_LENGTH = 255
        const val MAX_ATTRIBUTES_LENGTH = 1_000
        const val STALE_AFTER_SECONDS = 900L
        const val SERVER_ERROR = 500
        const val NANOS = 1_000_000_000L
        const val NANOS_PER_MICRO = 1_000L
    }
}
