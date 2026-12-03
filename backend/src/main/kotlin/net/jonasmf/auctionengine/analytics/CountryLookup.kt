package net.jonasmf.auctionengine.analytics

import com.maxmind.db.Reader
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.io.File
import java.net.InetAddress

/**
 * Country of an IP address from an optional local `.mmdb` file (DB-IP Lite or GeoLite2 country). The lookup happens in
 * memory; the address is never stored. Without the file every lookup returns null.
 */
@Component
class CountryLookup(
    properties: AnalyticsProperties,
) {
    private val log = LoggerFactory.getLogger(CountryLookup::class.java)
    private val reader: Reader? =
        properties.geoIpDatabase
            ?.takeIf { it.isNotBlank() }
            ?.let(::File)
            ?.let { file ->
                runCatching { Reader(file) }
                    .onFailure { log.warn("Analytics country database {} could not be opened: {}", file, it.message) }
                    .getOrNull()
            }

    fun country(ip: String?): String? {
        val db = reader ?: return null
        if (ip.isNullOrBlank()) return null
        return runCatching {
            val record = db.get(InetAddress.ofLiteral(ip), Map::class.java)
            (record?.get("country") as? Map<*, *>)?.get("iso_code") as? String
        }.getOrNull()
    }

    @PreDestroy
    fun close() {
        reader?.close()
    }
}
