package net.jonasmf.auctionengine.gamedata.map

import io.micrometer.observation.ObservationRegistry
import net.jonasmf.auctionengine.interceptor.correlationHeadersFilter
import org.springframework.core.ParameterizedTypeReference
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientResponseException
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.util.retry.Retry
import java.time.Duration
import java.util.concurrent.atomic.AtomicLong

private const val WAGO = "https://wago.tools"
private const val MAX_IN_MEMORY_BYTES = 32 * 1024 * 1024
private const val PARALLEL_DOWNLOADS = 2
private val TIMEOUT: Duration = Duration.ofMinutes(15)

/**
 * wago.tools answers 429 with `Retry-After: 9` beyond about 20 quick requests; waiting is all it takes. The limit is
 * shared by every request (both map builders), so a 429 pauses all of them, not only the one that got it.
 */
private const val MAX_RETRIES = 20L
private val DEFAULT_RETRY_AFTER: Duration = Duration.ofSeconds(10)

/** The game's own client tables and files, per build. */
interface GameFiles {
    /** The newest build of a product (`wow`, `wowf`), like `12.1.7.71240`. */
    fun latestBuild(product: String): String

    /** A client table as CSV with a header row; `_lang` columns in [locale] (`enUS`, `deDE`…). [NoSuchElementException] when the build has none. */
    fun table(
        name: String,
        build: String,
        locale: String = "enUS",
    ): String

    /** File contents by file data id; files the build does not have are left out. */
    fun files(
        build: String,
        fileIds: Collection<Int>,
    ): Map<Int, ByteArray>
}

/** [GameFiles] from wago.tools, which serves every build's tables and files without authentication. */
@Component
class WagoGameFiles(
    observations: ObservationRegistry,
) : GameFiles {
    private val webClient =
        WebClient
            .builder()
            .observationRegistry(observations)
            .baseUrl(WAGO)
            .codecs { it.defaultCodecs().maxInMemorySize(MAX_IN_MEMORY_BYTES) }
            .filter(correlationHeadersFilter())
            .build()

    /** Epoch millis until which no request is sent, set by the latest 429. */
    private val pausedUntil = AtomicLong()

    override fun latestBuild(product: String): String {
        val builds =
            webClient
                .get()
                .uri("/api/builds")
                .retrieve()
                .bodyToMono(object : ParameterizedTypeReference<Map<String, List<Map<String, Any?>>>>() {})
                .whenThrottled()
                .block(TIMEOUT)
        return checkNotNull(builds?.get(product)?.firstOrNull()?.get("version") as? String) { "wago.tools lists no $product build" }
    }

    override fun table(
        name: String,
        build: String,
        locale: String,
    ): String =
        checkNotNull(
            webClient
                .get()
                .uri("/db2/{name}/csv?build={build}&locale={locale}", name, build, locale)
                .retrieve()
                .bodyToMono(String::class.java)
                .whenThrottled()
                // wago.tools answers 400 "Table not found." for tables the build lacks.
                .onErrorMap(WebClientResponseException.BadRequest::class.java) { NoSuchElementException("No $name table in $build") }
                .block(TIMEOUT),
        ) { "Empty $name table" }

    override fun files(
        build: String,
        fileIds: Collection<Int>,
    ): Map<Int, ByteArray> =
        Flux
            .fromIterable(fileIds.distinct())
            .flatMap({ id ->
                webClient
                    .get()
                    .uri("/api/casc/{id}?version={build}", id, build)
                    .retrieve()
                    .bodyToMono(ByteArray::class.java)
                    .whenThrottled()
                    .map { id to it }
                    .onErrorResume(WebClientResponseException.NotFound::class.java) { Mono.empty() }
            }, PARALLEL_DOWNLOADS)
            .collectMap({ it.first }, { it.second })
            .block(TIMEOUT)
            .orEmpty()

    /** Waits out a pause before each attempt; a 429 starts a pause of its `Retry-After` for every request, then retries. */
    private fun <T : Any> Mono<T>.whenThrottled(): Mono<T> =
        Mono
            .defer {
                val wait = pausedUntil.get() - System.currentTimeMillis()
                if (wait > 0) Mono.delay(Duration.ofMillis(wait)).then(this) else this
            }.doOnError(WebClientResponseException.TooManyRequests::class.java) { pause(it) }
            .retryWhen(Retry.max(MAX_RETRIES).filter { it is WebClientResponseException.TooManyRequests })

    private fun pause(throttled: WebClientResponseException) {
        val retryAfter = throttled.headers.getFirst("Retry-After")?.toLongOrNull()?.let(Duration::ofSeconds) ?: DEFAULT_RETRY_AFTER
        pausedUntil.accumulateAndGet(System.currentTimeMillis() + retryAfter.toMillis(), ::maxOf)
    }
}
