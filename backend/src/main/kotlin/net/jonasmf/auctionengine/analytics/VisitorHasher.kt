package net.jonasmf.auctionengine.analytics

import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import java.time.LocalDate

private const val SALT_BYTES = 32
private const val HASH_BYTES = 8

/**
 * Counts visitors without cookies: `sha256(salt, ip, user agent)` cut to 8 bytes. The salt is random, lives only in
 * memory and is replaced every UTC day, so a stored hash cannot be linked to a person or to another day.
 */
@Component
class VisitorHasher(
    private val clock: Clock,
) {
    private val random = SecureRandom()
    private var saltDay: LocalDate? = null
    private var salt = ByteArray(SALT_BYTES)

    fun hash(
        ip: String,
        userAgent: String,
    ): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(currentSalt())
        digest.update("$ip\n$userAgent".toByteArray())
        return digest.digest().copyOf(HASH_BYTES)
    }

    @Synchronized
    private fun currentSalt(): ByteArray {
        val today = LocalDate.now(clock)
        if (today != saltDay) {
            salt = ByteArray(SALT_BYTES).also(random::nextBytes)
            saltDay = today
        }
        return salt
    }
}
