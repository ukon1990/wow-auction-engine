package net.jonasmf.tradewright.desktop

import kotlinx.serialization.KSerializer
import java.io.IOException
import java.io.OutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.MessageDigest
import java.security.PublicKey
import java.time.Duration
import java.util.HexFormat
import java.util.zip.GZIPInputStream

sealed interface Fetched {
    data object NotModified : Fetched

    data object NotFound : Fetched

    class Body(
        val bytes: ByteArray,
        val etag: String?,
    ) : Fetched
}

/** GETs `https://` and `file://` URLs (the latter for local testing of manifests and data files). */
class Downloader(
    private val client: HttpClient =
        HttpClient
            .newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20))
            .build(),
) {
    fun fetch(
        uri: URI,
        etag: String? = null,
    ): Fetched = if (uri.scheme == "file") fetchFile(Path.of(uri), etag) else fetchHttp(uri, etag)

    fun fetchBytes(uri: URI): ByteArray =
        when (val result = fetch(uri)) {
            is Fetched.Body -> result.bytes
            else -> throw IOException("$uri not found")
        }

    /**
     * A release manifest, used only when `<uri>.sig` is a valid signature of its exact bytes by [key]; otherwise 409
     * (no key, or an unsigned or tampered manifest), which callers treat as "no update".
     */
    fun <T> fetchSignedJson(
        uri: URI,
        serializer: KSerializer<T>,
        key: PublicKey?,
    ): T {
        key ?: throw BridgeException(409, "Updates are off: this build has no release signing key")
        val bytes = fetchBytes(uri)
        val signature = (fetch(URI("$uri.sig")) as? Fetched.Body)?.bytes ?: throw BridgeException(409, "$uri is not signed")
        if (!verifySignature(key, bytes, signature)) throw BridgeException(409, "Bad signature on $uri")
        return settingsJson.decodeFromString(serializer, String(bytes, Charsets.UTF_8))
    }

    /** Streams a large file (installers) to [target]. */
    fun download(
        uri: URI,
        target: Path,
    ) {
        Files.createDirectories(target.parent)
        if (uri.scheme == "file") {
            Files.copy(Path.of(uri), target, StandardCopyOption.REPLACE_EXISTING)
            return
        }
        val response = client.send(request(uri).build(), HttpResponse.BodyHandlers.ofFile(target))
        if (response.statusCode() != 200) throw IOException("GET $uri: ${response.statusCode()}")
    }

    private fun fetchHttp(
        uri: URI,
        etag: String?,
    ): Fetched {
        val builder = request(uri)
        etag?.let { builder.header("If-None-Match", it) }
        val response = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray())
        return when (response.statusCode()) {
            200 -> Fetched.Body(response.body(), response.headers().firstValue("ETag").orElse(null))
            304 -> Fetched.NotModified
            // S3 answers 403 for missing keys when listing is not public.
            403, 404 -> Fetched.NotFound
            else -> throw IOException("GET $uri: ${response.statusCode()}")
        }
    }

    private fun fetchFile(
        path: Path,
        etag: String?,
    ): Fetched {
        if (!Files.isRegularFile(path)) return Fetched.NotFound
        val stamp = "\"${Files.size(path)}-${Files.getLastModifiedTime(path).toMillis()}\""
        return if (stamp == etag) Fetched.NotModified else Fetched.Body(Files.readAllBytes(path), stamp)
    }

    private fun request(uri: URI) =
        HttpRequest
            .newBuilder(uri)
            .timeout(Duration.ofMinutes(5))
            .header("User-Agent", "Tradewright-Desktop")
}

fun sha256Hex(path: Path): String {
    val digest = MessageDigest.getInstance("SHA-256")
    DigestInputStream(Files.newInputStream(path), digest).use { it.transferTo(OutputStream.nullOutputStream()) }
    return HexFormat.of().formatHex(digest.digest())
}

fun verifySha256(
    path: Path,
    expected: String,
) {
    val actual = sha256Hex(path)
    if (!actual.equals(expected.trim(), ignoreCase = true)) throw IOException("Checksum mismatch for ${path.fileName}")
}

/** Gunzips when the bytes are gzip (the stored `.lua.gz`); a proxy that already decoded them is fine too. */
fun gunzipIfNeeded(bytes: ByteArray): ByteArray =
    if (bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
        GZIPInputStream(bytes.inputStream()).use { it.readBytes() }
    } else {
        bytes
    }
