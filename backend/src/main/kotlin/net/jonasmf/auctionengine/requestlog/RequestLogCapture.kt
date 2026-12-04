package net.jonasmf.auctionengine.requestlog

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.spi.LoggerContextListener
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxyUtil
import ch.qos.logback.core.AppenderBase
import jakarta.annotation.PostConstruct
import jakarta.annotation.PreDestroy
import net.jonasmf.auctionengine.interceptor.CORRELATION_ID_MDC_KEY
import net.jonasmf.auctionengine.tracing.TraceCapture
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

data class RequestLogLine(
    val correlationId: String,
    val loggedAt: LocalDateTime,
    val level: String,
    val logger: String,
    val message: String,
)

/**
 * Buffers the log lines of each request by correlation id and keeps them only when the request logged a warning or
 * an error or ended in a 5xx; a scheduled flush writes kept lines to `request_log`. Memory is bounded: open requests,
 * lines per request and line length are capped, and buffers of requests that never finish are decided after a minute.
 */
@Component
class RequestLogCapture(
    private val repository: RequestLogRepository,
    private val clock: Clock,
    private val traces: TraceCapture,
) : AppenderBase<ILoggingEvent>(),
    LoggerContextListener {
    private class Buffer(
        val startedAt: Instant,
    ) {
        val lines = ConcurrentLinkedQueue<RequestLogLine>()
        val size = AtomicInteger()

        @Volatile var important = false
    }

    private val open = ConcurrentHashMap<String, Buffer>()
    private val kept = ConcurrentLinkedQueue<RequestLogLine>()
    private val keptSize = AtomicInteger()

    @Volatile private var attached = false

    @PostConstruct
    fun attach() {
        name = "request-log"
        context = LoggerFactory.getILoggerFactory() as LoggerContext
        start()
        (LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger).addAppender(this)
        (context as LoggerContext).addListener(this)
        attached = true
    }

    // Logging re-initialisation (another Spring context starting) resets Logback and drops this appender.
    override fun isResetResistant() = true

    override fun onReset(context: LoggerContext) {
        if (!attached) return
        start()
        (LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger).addAppender(this)
    }

    override fun onStart(context: LoggerContext) = Unit

    override fun onStop(context: LoggerContext) = Unit

    override fun onLevelChange(
        logger: Logger,
        level: Level,
    ) = Unit

    @PreDestroy
    fun detach() {
        attached = false
        (context as LoggerContext).removeListener(this)
        (LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger).detachAppender(this)
        stop()
    }

    override fun append(event: ILoggingEvent) {
        val correlationId = event.mdcPropertyMap[CORRELATION_ID_MDC_KEY] ?: return
        val buffer =
            open[correlationId]
                ?: if (open.size < MAX_OPEN_REQUESTS) open.computeIfAbsent(correlationId) { Buffer(clock.instant()) } else return
        if (event.level.isGreaterOrEqual(Level.WARN)) {
            buffer.important = true
            traces.markImportant(correlationId)
        }
        if (buffer.size.incrementAndGet() > MAX_LINES_PER_REQUEST) return
        buffer.lines.add(event.toLine(correlationId))
    }

    /** Records an exception that escaped the handler, with its stack trace, since the container logs it without MDC. */
    fun failed(
        correlationId: String,
        error: Throwable,
    ) {
        val buffer = open[correlationId] ?: if (open.size < MAX_OPEN_REQUESTS) open.computeIfAbsent(correlationId) { Buffer(clock.instant()) } else return
        buffer.important = true
        traces.markImportant(correlationId)
        if (buffer.size.incrementAndGet() > MAX_LINES_PER_REQUEST) return
        buffer.lines.add(
            RequestLogLine(
                correlationId = correlationId,
                loggedAt = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC),
                level = Level.ERROR.toString(),
                logger = "request",
                message = ("Request failed: " + error.stackTraceToString()).take(MAX_MESSAGE_LENGTH),
            ),
        )
    }

    /** Called when the request's filter chain returns; keeps its lines when anything went wrong. */
    fun finish(
        correlationId: String,
        status: Int,
    ) {
        val buffer = open.remove(correlationId) ?: return
        if (buffer.important || status >= SERVER_ERROR) keep(buffer)
    }

    @Scheduled(fixedDelayString = "PT5S")
    fun flush() {
        val stale = clock.instant().minusSeconds(STALE_AFTER_SECONDS)
        open.entries.removeIf { (_, buffer) ->
            (buffer.startedAt < stale).also { if (it && buffer.important) keep(buffer) }
        }
        val batch = generateSequence { kept.poll() }.take(MAX_KEPT_LINES).toList()
        keptSize.addAndGet(-batch.size)
        if (batch.isEmpty()) return
        runCatching { repository.insert(batch) }
    }

    private fun keep(buffer: Buffer) {
        for (line in buffer.lines) {
            if (keptSize.incrementAndGet() > MAX_KEPT_LINES) {
                keptSize.decrementAndGet()
                return
            }
            kept.add(line)
        }
    }

    private fun ILoggingEvent.toLine(correlationId: String): RequestLogLine {
        val stack = throwableProxy?.let { "\n" + ThrowableProxyUtil.asString(it) }.orEmpty()
        return RequestLogLine(
            correlationId = correlationId,
            loggedAt = LocalDateTime.ofInstant(instant, ZoneOffset.UTC),
            level = level.toString(),
            logger = loggerName.takeLast(MAX_LOGGER_LENGTH),
            message = (formattedMessage + stack).take(MAX_MESSAGE_LENGTH),
        )
    }

    private companion object {
        const val MAX_OPEN_REQUESTS = 500
        const val MAX_LINES_PER_REQUEST = 50
        const val MAX_KEPT_LINES = 5_000
        const val MAX_MESSAGE_LENGTH = 4_000
        const val MAX_LOGGER_LENGTH = 255
        const val STALE_AFTER_SECONDS = 60L
        const val SERVER_ERROR = 500
    }
}
