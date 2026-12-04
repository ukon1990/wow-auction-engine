package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.config.PerMinuteRateLimiter
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component

/** Separate per-minute budgets for previews, saved dashboard rows and public searches (see [PerMinuteRateLimiter]). */
@Component
class DashboardRateLimiter(
    @Value("\${wae.dashboards.previews-per-minute}") private val previewLimit: Int,
    @Value("\${wae.dashboards.rows-per-minute}") private val rowsLimit: Int,
    @Value("\${wae.dashboards.searches-per-minute}") private val searchLimit: Int,
) : PerMinuteRateLimiter() {
    fun acquirePreview(viewerSubject: String?) = acquire("preview", previewLimit, viewerSubject)

    fun acquireRows(viewerSubject: String?) = acquire("rows", rowsLimit, viewerSubject)

    fun acquireSearch(viewerSubject: String?) = acquire("search", searchLimit, viewerSubject)
}
