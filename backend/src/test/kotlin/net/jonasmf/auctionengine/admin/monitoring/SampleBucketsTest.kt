package net.jonasmf.auctionengine.admin.monitoring

import net.jonasmf.auctionengine.generated.model.AdminPerformanceSample
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class SampleBucketsTest {
    @Test
    fun `fits every range in 720 points`() {
        assertThat(bucketMs(Duration.ofHours(1), 5_000)).isEqualTo(5_000)
        assertThat(bucketMs(Duration.ofHours(6), 5_000)).isEqualTo(30_000)
        assertThat(bucketMs(Duration.ofHours(24), 5_000)).isEqualTo(120_000)
    }

    @Test
    fun `sums counts, keeps the worst latency and averages gauges per epoch-aligned bucket`() {
        val samples =
            listOf(
                sample(1_000, heapUsedMb = 100, requestCount = 10, requestP95Ms = 40, cpu = 10.0),
                sample(6_000, heapUsedMb = 200, requestCount = 30, requestP95Ms = 90, cpu = null),
                sample(31_000, heapUsedMb = 300, requestCount = 5, requestP95Ms = 10, cpu = 50.0),
            )

        val buckets = downsample(samples, 30_000)

        assertThat(buckets).hasSize(2)
        with(buckets[0]) {
            assertThat(at.toInstant()).isEqualTo(Instant.ofEpochMilli(0))
            assertThat(heapUsedMb).isEqualTo(150)
            assertThat(requestCount).isEqualTo(40)
            assertThat(requestP95Ms).isEqualTo(90)
            assertThat(intervalMs).isEqualTo(10_000)
            assertThat(processCpuPercent).isEqualTo(10.0)
        }
        assertThat(buckets[1]).isEqualTo(samples[2])
    }

    private fun sample(
        atMs: Long,
        heapUsedMb: Long,
        requestCount: Long,
        requestP95Ms: Long,
        cpu: Double?,
    ) = AdminPerformanceSample(
        at = Instant.ofEpochMilli(atMs).atOffset(ZoneOffset.UTC),
        intervalMs = 5_000,
        heapUsedMb = heapUsedMb,
        heapCommittedMb = 400,
        heapMaxMb = 500,
        nonHeapUsedMb = 50,
        threads = 40,
        gcCount = 1,
        gcTimeMs = 2,
        poolActive = 1,
        poolIdle = 9,
        poolTotal = 10,
        poolPending = 0,
        poolMax = 10,
        requestCount = requestCount,
        requestServerErrors = 0,
        requestP50Ms = 5,
        requestP95Ms = requestP95Ms,
        requestMaxMs = requestP95Ms,
        queryCount = 3,
        queryP95Ms = 1,
        queryMaxMs = 2,
        processCpuPercent = cpu,
    )
}
