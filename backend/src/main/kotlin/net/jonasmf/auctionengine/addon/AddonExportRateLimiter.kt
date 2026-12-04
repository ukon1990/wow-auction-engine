package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.config.PerMinuteRateLimiter
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component

/** Personal data exports per account and minute (see [PerMinuteRateLimiter]). */
@Component
class AddonExportRateLimiter(
    @Value("\${wae.addon.exports-per-minute}") private val limit: Int,
) : PerMinuteRateLimiter() {
    fun acquireExport(subject: String) = acquire("export", limit, subject)
}
