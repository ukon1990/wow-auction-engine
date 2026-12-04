package net.jonasmf.auctionengine.admin.background

import net.jonasmf.auctionengine.config.S3IntegrationTestBase
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.integration.aws.AmazonS3Service
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

class StorageScanServiceIntegrationTest : S3IntegrationTestBase() {
    @Autowired
    lateinit var s3: AmazonS3Service

    @Autowired
    lateinit var storage: StorageScanService

    @Test
    fun `sums objects and bytes per two-level prefix in every bucket`() {
        s3.uploadBytes(Region.Europe, "scan-test/a/1/2.jpg", ByteArray(10), "image/jpeg")
        s3.uploadBytes(Region.Europe, "scan-test/a/3.jpg", ByteArray(5), "image/jpeg")
        s3.uploadBytes(Region.Europe, "scan-test/b.json", ByteArray(1), "application/json")

        storage.scan()
        val deadline = System.currentTimeMillis() + 30_000
        while (storage.report().scanning && System.currentTimeMillis() < deadline) Thread.sleep(50)

        val report = storage.report()
        assertThat(report.error).isNull()
        assertThat(report.listRequests).isGreaterThanOrEqualTo(report.buckets.size)
        val prefixes = report.buckets.single { it.name == "wah-data-eu" }.prefixes.associateBy { it.prefix }
        assertThat(prefixes.getValue("scan-test/a/").let { it.objects to it.bytes }).isEqualTo(2L to 15L)
        assertThat(prefixes.getValue("scan-test/").let { it.objects to it.bytes }).isEqualTo(1L to 1L)
    }

    @Test
    fun `a key's prefix is its first two folders`() {
        assertThat(listOf("maps/retail/1/2/3.jpg", "media/x.png", "root.json").map(::prefixOf))
            .containsExactly("maps/retail/", "media/", "(root)")
    }
}
