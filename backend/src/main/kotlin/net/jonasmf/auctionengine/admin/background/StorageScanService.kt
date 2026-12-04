package net.jonasmf.auctionengine.admin.background

import net.jonasmf.auctionengine.config.WaeS3Properties
import net.jonasmf.auctionengine.generated.model.AdminStorageBucket
import net.jonasmf.auctionengine.generated.model.AdminStoragePrefix
import net.jonasmf.auctionengine.generated.model.AdminStorageReport
import net.jonasmf.auctionengine.integration.aws.AmazonS3Service
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

private const val PREFIX_DEPTH = 2

/** Lists every bucket on demand and sums objects and bytes per prefix; the result is kept in memory. */
@Service
class StorageScanService(
    private val s3: AmazonS3Service,
    private val properties: WaeS3Properties,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(StorageScanService::class.java)
    private val scanning = AtomicBoolean(false)

    @Volatile private var last = AdminStorageReport(scanning = false, listRequests = 0, buckets = emptyList())

    fun report(): AdminStorageReport = last.copy(scanning = scanning.get())

    /** Starts a scan unless one is running. */
    fun scan(): AdminStorageReport {
        if (scanning.compareAndSet(false, true)) {
            thread(name = "s3-storage-scan", isDaemon = true) {
                try {
                    last = scanAll()
                } catch (failure: Exception) {
                    log.warn("S3 storage scan failed: {}", failure.message)
                    last = last.copy(error = failure.message)
                } finally {
                    scanning.set(false)
                }
            }
        }
        return report()
    }

    private fun scanAll(): AdminStorageReport {
        var requests = 0
        val buckets =
            properties.buckets.values.distinctBy { it.name }.map { bucket ->
                val prefixes = HashMap<String, LongArray>()
                requests +=
                    s3.forEachObject(bucket, "") { key, size ->
                        val totals = prefixes.getOrPut(prefixOf(key)) { LongArray(2) }
                        totals[0]++
                        totals[1] += size
                    }
                AdminStorageBucket(
                    name = bucket.name,
                    region = bucket.bucketRegion,
                    objects = prefixes.values.sumOf { it[0] },
                    bytes = prefixes.values.sumOf { it[1] },
                    prefixes =
                        prefixes
                            .map { (prefix, totals) -> AdminStoragePrefix(prefix, totals[0], totals[1]) }
                            .sortedByDescending { it.bytes },
                )
            }
        log.info("S3 storage scan finished with {} LIST requests", requests)
        return AdminStorageReport(false, requests, buckets, clock.instant().atOffset(ZoneOffset.UTC))
    }
}

/** The first [PREFIX_DEPTH] folders of [key] (`maps/retail/`), or the folder it is in when shallower. */
internal fun prefixOf(key: String): String {
    val parts = key.split('/').dropLast(1).take(PREFIX_DEPTH)
    return if (parts.isEmpty()) "(root)" else parts.joinToString("/", postfix = "/")
}
