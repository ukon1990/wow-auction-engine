package net.jonasmf.auctionengine.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties(prefix = "app.scheduling.deleted-auction-cleanup")
data class DeletedAuctionCleanupProperties(
    val enabled: Boolean = true,
    val hourlyRetention: Duration = Duration.ofDays(14),
    val dailyRetention: Duration = Duration.ofDays(90),
    val priceRetention: Duration = Duration.ofHours(48),
    /** `auction_sale_daily`; the sale figures read the last 14 days. */
    val saleRetention: Duration = Duration.ofDays(30),
) {
    init {
        require(!hourlyRetention.isNegative && !hourlyRetention.isZero) {
            "Hourly cleanup retention must be positive"
        }
        require(!dailyRetention.isNegative && !dailyRetention.isZero) {
            "Daily cleanup retention must be positive"
        }
        require(!priceRetention.isNegative && !priceRetention.isZero) {
            "Price cleanup retention must be positive"
        }
        require(!saleRetention.isNegative && !saleRetention.isZero) {
            "Sale cleanup retention must be positive"
        }
    }
}
