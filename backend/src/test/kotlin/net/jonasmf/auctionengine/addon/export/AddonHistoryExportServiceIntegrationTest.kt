package net.jonasmf.auctionengine.addon.export

import aws.sdk.kotlin.services.s3.S3Client
import aws.sdk.kotlin.services.s3.model.DeleteObjectRequest
import aws.sdk.kotlin.services.s3.model.HeadObjectRequest
import kotlinx.coroutines.runBlocking
import net.jonasmf.auctionengine.auction.snapshot.CommodityRealms
import net.jonasmf.auctionengine.config.JsonMappers
import net.jonasmf.auctionengine.config.S3IntegrationTestBase
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.integration.aws.AmazonS3Service
import net.jonasmf.auctionengine.testsupport.AuctionSearchTestFixtures
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.sql.Date
import java.time.LocalDate
import java.util.zip.GZIPInputStream

class AddonHistoryExportServiceIntegrationTest : S3IntegrationTestBase() {
    @Autowired
    lateinit var exportService: AddonHistoryExportService

    @Autowired
    lateinit var s3: AmazonS3Service

    @Autowired
    lateinit var s3Client: S3Client

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    private val today = LocalDate.of(2026, 4, 20)
    private val target = AddonMarketExportService.targetFor(1084, Region.Europe, GameVersion.RETAIL)!!

    @BeforeEach
    fun seed() {
        AuctionSearchTestFixtures.seedAuctionData(jdbcTemplate)
        runBlocking { s3Client.deleteObject(DeleteObjectRequest { bucket = BUCKET; key = target.historyObjectKey }) }
        daily(19019, today.minusDays(2), 1_000)
        daily(19019, today.minusDays(2), 1_100, bonusKey = "1:2")
        daily(19019, today.minusDays(1), 1_200)
        daily(19019, today.minusDays(31), 9_999)
        hourly(19019, today.minusDays(1), 9_999) // the nightly rollup has this day
        hourly(19019, today, 1_300, 1_500)
        hourly(19019, today.plusDays(1), 2_000) // a realm east of UTC is a day ahead
        daily(82800, today.minusDays(1), 5_000, petSpeciesId = 1234)
        val day = today.minusDays(1)
        jdbcTemplate.update(
            "INSERT INTO auction_stats_daily (connected_realm_id, date, item_id, pet_species_id, modifier_key, bonus_key, " +
                "min${"%02d".format(day.dayOfMonth)}) VALUES (1084, ?, 2000, -1, '', '', 10)",
            Date.valueOf(day),
        )
    }

    @Test
    fun `the file holds each item's daily averages of the last 30 days and today so far (realm-local), and the realms' aliases`() {
        assertThat(exportService.export(target, today)).isTrue()

        val day18 = today.minusDays(2).toEpochDay()
        val day19 = today.minusDays(1).toEpochDay()
        val day20 = today.toEpochDay()
        val day21 = today.plusDays(1).toEpochDay()
        assertThat(target.historyObjectKey).isEqualTo("addon-data/v1/retail/eu/1084.history.lua.gz")
        assertThat(lua()).matches(
            """TradewrightData\.Load\("history", "3:1084", \d+, "19019,$day18:1050\|$day19:1200\|$day20:1400\|$day21:2000;82800:0:0:1234,$day19:5000"\)\n""" +
                """TradewrightData\.Alias\("3:200", "3:1084"\)\nTradewrightData\.Alias\("3:1084", "3:1084"\)\n""",
        )
    }

    @Test
    fun `the region's index gets the file's updatedAt`() {
        assertThat(exportService.export(target, today)).isTrue()

        val updatedAt = Regex("""Load\("history", "3:1084", (\d+)""").find(lua())!!.groupValues[1].toLong()
        val index = JsonMappers.storage.readValue(s3.getBytes(Region.Europe, target.indexObjectKey), AddonDataIndex::class.java)
        assertThat(target.indexObjectKey).isEqualTo("addon-data/v1/retail/eu/index.json")
        assertThat(index.houses["1084"]?.history).isEqualTo(updatedAt)
    }

    @Test
    fun `unchanged rows are not written again`() {
        assertThat(exportService.export(target, today)).isTrue()
        val first = eTag()
        assertThat(exportService.export(target, today)).isFalse()
        assertThat(eTag()).isEqualTo(first)

        daily(19020, today.minusDays(3), 77)
        assertThat(exportService.export(target, today)).isTrue()
        assertThat(lua()).contains(";19020,${today.minusDays(3).toEpochDay()}:77;")
    }

    @Test
    fun `MoP Classic houses are skipped`() {
        exportService.requestExport(CommodityRealms.idFor(Region.Europe, GameVersion.CLASSIC), Region.Europe, GameVersion.CLASSIC)

        assertThat(s3.listKeys(Region.Europe, "addon-data/v1/classic/")).isEmpty()
    }

    private fun daily(
        itemId: Int,
        date: LocalDate,
        average: Long,
        bonusKey: String = "",
        petSpeciesId: Int = -1,
    ) = jdbcTemplate.update(
        "INSERT INTO auction_stats_daily (connected_realm_id, date, item_id, pet_species_id, modifier_key, bonus_key, " +
            "avg${"%02d".format(date.dayOfMonth)}) VALUES (1084, ?, ?, ?, '', ?, ?)",
        Date.valueOf(date),
        itemId,
        petSpeciesId,
        bonusKey,
        average,
    )

    private fun hourly(
        itemId: Int,
        date: LocalDate,
        vararg prices: Long,
    ) = jdbcTemplate.update(
        "INSERT INTO auction_stats_hourly (connected_realm_id, date, item_id, pet_species_id, modifier_key, bonus_key, " +
            prices.indices.joinToString { "price%02d".format(it) } + ") VALUES (1084, ?, ?, -1, '', ''" + ", ?".repeat(prices.size) + ")",
        Date.valueOf(date),
        itemId,
        *prices.toTypedArray(),
    )

    private fun lua(): String =
        GZIPInputStream(s3.getBytes(Region.Europe, target.historyObjectKey)!!.inputStream()).bufferedReader().use { it.readText() }

    private fun eTag(): String? =
        runBlocking { s3Client.headObject(HeadObjectRequest { bucket = BUCKET; key = target.historyObjectKey }).eTag }

    private companion object {
        const val BUCKET = "wah-data-eu"
    }
}
