package net.jonasmf.auctionengine.addon.export

import aws.sdk.kotlin.services.s3.S3Client
import aws.sdk.kotlin.services.s3.model.DeleteObjectRequest
import aws.sdk.kotlin.services.s3.model.HeadObjectRequest
import aws.sdk.kotlin.services.s3.model.HeadObjectResponse
import kotlinx.coroutines.runBlocking
import net.jonasmf.auctionengine.auction.snapshot.CommodityRealms
import net.jonasmf.auctionengine.config.JsonMappers
import net.jonasmf.auctionengine.config.S3IntegrationTestBase
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.integration.aws.AmazonS3Service
import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures
import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures.FOREVER_HOUSE
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.util.zip.GZIPInputStream

class AddonMarketExportServiceIntegrationTest : S3IntegrationTestBase() {
    @Autowired
    lateinit var exportService: AddonMarketExportService

    @Autowired
    lateinit var s3: AmazonS3Service

    @Autowired
    lateinit var s3Client: S3Client

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    private val realmKey = "addon-data/v1/retail/eu/1084.lua.gz"

    @BeforeEach
    fun seed() {
        AuctionSearchTestFixtures.seedAuctionData(jdbcTemplate)
        AuctionSearchTestFixtures.seedTsmItemMetric(jdbcTemplate, marketValue = 1_100)
        listOf(realmKey, "addon-data/v1/retail/eu/-2.lua.gz", "addon-data/v1/forever/eu/$FOREVER_HOUSE.lua.gz", "addon-data/v1/forever/eu/-$FOREVER_HOUSE.lua.gz")
            .forEach(::delete)
    }

    @Test
    fun `a house update writes its gzip Lua file with the headers, its next update and its realms' aliases`() {
        exportService.requestExport(1084, Region.Europe, GameVersion.RETAIL)

        val head = awaitHead(realmKey)
        assertThat(head.contentType).isEqualTo("text/plain; charset=utf-8")
        assertThat(head.contentEncoding).isEqualTo("gzip")
        assertThat(head.cacheControl).isEqualTo("public, max-age=300")
        val nextUpdate = jdbcTemplate.queryForObject("SELECT UNIX_TIMESTAMP(next_update) FROM auction_house WHERE connected_id = 1084", Long::class.java)
        assertThat(lua(realmKey)).matches(
            """TradewrightData\.Load\("market", "3:1084", \d+, "19019,1000,4,1100,250,150", $nextUpdate\)\n""" +
                """TradewrightData\.Alias\("3:200", "3:1084"\)\nTradewrightData\.Alias\("3:1084", "3:1084"\)\n""",
        )
        val updatedAt = Regex("""Load\("market", "3:1084", (\d+)""").find(lua(realmKey))!!.groupValues[1].toLong()
        val index = JsonMappers.storage.readValue(s3.getBytes(Region.Europe, "addon-data/v1/retail/eu/index.json"), AddonDataIndex::class.java)
        assertThat(index.houses["1084"]?.market).isEqualTo(updatedAt)
        assertThat(index.houses["1084"]?.nextUpdate).isEqualTo(nextUpdate)
    }

    @Test
    fun `unchanged rows and next update are not written again`() {
        val target = AddonMarketExportService.targetFor(-2, Region.Europe, GameVersion.RETAIL)!!

        assertThat(exportService.export(target)).isTrue()
        val first = head(target.objectKey)!!.eTag
        assertThat(exportService.export(target)).isFalse()
        assertThat(head(target.objectKey)!!.eTag).isEqualTo(first)

        jdbcTemplate.update("UPDATE auction_house SET next_update = NULL WHERE connected_id = -2")
        assertThat(exportService.export(target)).isTrue()
        assertThat(lua(target.objectKey)).contains("\", nil)\n")
        AuctionSearchTestFixtures.seedCommodityOnlyItem(jdbcTemplate)
        assertThat(exportService.export(target)).isTrue()
        assertThat(lua(target.objectKey)).contains("\"3\",", "19019,900,8,1100,250,150;19020,555,99,,,").doesNotContain("Alias")
    }

    @Test
    fun `Forever houses and their commodity houses get the addon's auction house keys`() {
        AuctionSearchTestFixtures.addCraftingData(jdbcTemplate)
        AuctionSearchTestFixtures.seedForeverHouse(jdbcTemplate)
        val house = AddonMarketExportService.targetFor(FOREVER_HOUSE, Region.Europe, GameVersion.FOREVER)!!
        val commodities = AddonMarketExportService.targetFor(-FOREVER_HOUSE, Region.Europe, GameVersion.FOREVER)!!

        assertThat(exportService.export(house)).isTrue()
        assertThat(exportService.export(commodities)).isTrue()

        assertThat(house.objectKey).isEqualTo("addon-data/v1/forever/eu/$FOREVER_HOUSE.lua.gz")
        assertThat(lua(house.objectKey)).contains("\"3:ah111\",", "\"19019,3000,1,,,\"").doesNotContain("Alias")
        assertThat(lua(commodities.objectKey)).contains("\"3:ah111:c\",", "\"19050,100,50,,,\"")
    }

    @Test
    fun `MoP Classic houses are skipped`() {
        val classicCommodity = CommodityRealms.idFor(Region.Europe, GameVersion.CLASSIC)
        AuctionSearchTestFixtures.seedClassicRealm(jdbcTemplate)

        exportService.requestExport(classicCommodity, Region.Europe, GameVersion.CLASSIC)

        assertThat(AddonMarketExportService.targetFor(classicCommodity, Region.Europe, GameVersion.CLASSIC)).isNull()
        assertThat(s3.listKeys(Region.Europe, "addon-data/v1/classic/")).isEmpty()
    }

    private fun lua(key: String): String =
        GZIPInputStream(s3.getBytes(Region.Europe, key)!!.inputStream()).bufferedReader().use { it.readText() }

    private fun awaitHead(key: String): HeadObjectResponse {
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            head(key)?.let { return it }
            Thread.sleep(100)
        }
        error("$key was not written")
    }

    private fun head(key: String): HeadObjectResponse? =
        runBlocking {
            runCatching { s3Client.headObject(HeadObjectRequest { bucket = BUCKET; this.key = key }) }.getOrNull()
        }

    private fun delete(key: String) =
        runBlocking { s3Client.deleteObject(DeleteObjectRequest { bucket = BUCKET; this.key = key }) }

    private companion object {
        const val BUCKET = "wah-data-eu"
    }
}
