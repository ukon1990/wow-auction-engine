package net.jonasmf.tradewright.desktop

import java.nio.file.Path
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

private const val PEM_BEGIN = "-----BEGIN PUBLIC KEY-----"
private const val PEM_END = "-----END PUBLIC KEY-----"

/**
 * The Ed25519 key that signs one release feed's manifest (`app` or `addons`), from the
 * `release-public-key-<feed>.pem` resource; null while that holds the placeholder
 * (`desktop/scripts/release-key.sh <feed>` writes the real one), which turns that feed's updates off.
 */
fun readReleaseKey(feed: String): PublicKey? =
    AppConfig::class.java
        .getResource("/release-public-key-$feed.pem")
        ?.readText()
        ?.let(::parsePublicKeyPem)

fun parsePublicKeyPem(pem: String): PublicKey? {
    if (PEM_BEGIN !in pem) return null
    val base64 = pem.substringAfter(PEM_BEGIN).substringBefore(PEM_END).filterNot(Char::isWhitespace)
    return KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(base64)))
}

/** Checks a base64 Ed25519 signature (`openssl pkeyutl -sign -rawin`) over exactly [data]. */
fun verifySignature(
    key: PublicKey,
    data: ByteArray,
    signatureBase64: ByteArray,
): Boolean =
    runCatching {
        val signature = Base64.getDecoder().decode(String(signatureBase64, Charsets.US_ASCII).trim())
        Signature.getInstance("Ed25519").run {
            initVerify(key)
            update(data)
            verify(signature)
        }
    }.getOrDefault(false)

/** Status (`Valid`, `NotSigned`, …) and signer subject of a file's Authenticode signature (Windows only). */
fun authenticode(file: Path): Pair<String, String> {
    // The path goes in through the environment, so it is never parsed as PowerShell.
    val script =
        "\$s = Get-AuthenticodeSignature -LiteralPath \$env:TW_FILE; \"\$(\$s.Status)\"; \"\$(\$s.SignerCertificate.Subject)\""
    val process =
        ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", script)
            .apply { environment()["TW_FILE"] = file.toString() }
            .redirectErrorStream(true)
            .start()
    val lines = process.inputStream.bufferedReader().readLines()
    process.waitFor()
    return lines.getOrElse(0) { "" }.trim() to lines.getOrElse(1) { "" }.trim()
}

/**
 * When the running app is Authenticode-signed, the msi must be validly signed too, by the same subject when the
 * app's subject is known.
 */
fun verifyInstallerSigner(
    installer: Path,
    app: Path,
) {
    val (appStatus, appSubject) = authenticode(app)
    if (appStatus != "Valid") return
    val (status, subject) = authenticode(installer)
    if (status != "Valid" || (appSubject.isNotEmpty() && subject != appSubject)) {
        throw BridgeException(409, "The installer's signature is not valid ($status)")
    }
}
