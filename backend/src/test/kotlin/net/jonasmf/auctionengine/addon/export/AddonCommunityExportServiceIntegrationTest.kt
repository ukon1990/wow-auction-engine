package net.jonasmf.auctionengine.addon.export

import aws.sdk.kotlin.services.s3.S3Client
import aws.sdk.kotlin.services.s3.model.DeleteObjectRequest
import kotlinx.coroutines.runBlocking
import net.jonasmf.auctionengine.config.S3IntegrationTestBase
import net.jonasmf.auctionengine.config.WaeS3Properties
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.integration.aws.AmazonS3Service
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.util.zip.GZIPInputStream

class AddonCommunityExportServiceIntegrationTest : S3IntegrationTestBase() {
    @Autowired
    lateinit var exportService: AddonCommunityExportService

    @Autowired
    lateinit var s3: AmazonS3Service

    @Autowired
    lateinit var s3Client: S3Client

    @Autowired
    lateinit var s3Properties: WaeS3Properties

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    private val communityKey = AddonCommunityExportService.objectKey(GameVersion.RETAIL)

    @BeforeEach
    fun seed() {
        val buckets = s3Properties.supportedBucketNames()
        runBlocking { buckets.forEach { s3Client.deleteObject(DeleteObjectRequest { bucket = it; this.key = communityKey }) } }
        jdbcTemplate.update("INSERT INTO addon_collector (id, owner_subject, hash) VALUES (1, 'user', REPEAT('a', 64)), (2, 'other', REPEAT('b', 64))")
        jdbcTemplate.update(
            """
            INSERT INTO addon_import (id, owner_subject, game_version_id, region, addon_version, format_versions, personal,
                contribute, collector_id, status)
            VALUES (9, 'user', 1, 'eu', '1', '{}', FALSE, TRUE, 1, 'complete')
            """.trimIndent(),
        )
        jdbcTemplate.update(
            "INSERT INTO contrib_npc (collector_id, game_version_id, npc_id, name, faction, import_id) " +
                "VALUES (1, 1, 100, 'Kobold \"Digger\"', 'Alliance', 9), (2, 1, 100, 'Kobold \"Digger\"', 'Horde', 9)",
        )
        jdbcTemplate.update("INSERT INTO contrib_object (collector_id, game_version_id, object_id, name, import_id) VALUES (1, 1, 200, 'Copper Vein', 9)")
        jdbcTemplate.update(
            "INSERT INTO contrib_place (collector_id, game_version_id, kind, ref_id, map_id, x, y, import_id) VALUES " +
                "(1, 1, 'npc', 100, 1429, 0.401, 0.502, 9), (2, 1, 'npc', 100, 1429, 0.405, 0.507, 9), " +
                "(1, 1, 'npc', 100, 1429, 0.9, 0.9, 9), (1, 1, 'object', 200, 1429, 0.1, 0.2, 9)",
        )
        jdbcTemplate.update(
            "INSERT INTO contrib_vendor_item (collector_id, game_version_id, npc_id, item_id, price, limited, seen_at, import_id) " +
                "VALUES (1, 1, 100, 2589, 12.5, NULL, 1000, 9), (2, 1, 100, 2589, 15, 3, 2000, 9)",
        )
        jdbcTemplate.update(
            "INSERT INTO contrib_trainer (collector_id, game_version_id, npc_id, skill_line_id, service, kind, skill_required, cost, seen_at, import_id) " +
                "VALUES (1, 1, 100, 171, 'Healing Potion', 'taught', 50, 100, 1000, 9), (2, 1, 101, 171, 'Healing Potion', 'taught', 50, 120, 2000, 9)",
        )
        jdbcTemplate.update("INSERT INTO contrib_recipe_item (collector_id, game_version_id, recipe_name, item_id, import_id) VALUES (1, 1, 'Healing Potion', 2600, 9)")
        jdbcTemplate.update(
            "INSERT INTO contrib_loot_source (collector_id, game_version_id, epoch, source_kind, source_id, opened, coin, import_id) " +
                "VALUES (1, 1, 1, 'kill', 100, 3, 50, 9), (2, 1, 2, 'kill', 100, 2, NULL, 9)",
        )
        jdbcTemplate.update(
            "INSERT INTO contrib_loot_item (collector_id, game_version_id, epoch, source_kind, source_id, item_id, held, amount, import_id) " +
                "VALUES (1, 1, 1, 'kill', 100, 2589, 2, 2, 9), (2, 1, 2, 'kill', 100, 2589, 1, 3, 9), (1, 1, 1, 'kill', 100, 2590, 1, 1, 9)",
        )
        jdbcTemplate.update(
            "INSERT INTO contrib_salvage (collector_id, game_version_id, epoch, yield_key, casts, inputs, single, import_id) VALUES (1, 1, 1, 'p:2770', 4, 20, 4, 9)",
        )
        jdbcTemplate.update(
            "INSERT INTO contrib_salvage_item (collector_id, game_version_id, epoch, yield_key, item_id, amount, hits, import_id) VALUES (1, 1, 1, 'p:2770', 774, 3, 2, 9)",
        )
    }

    @Test
    fun `writes the community store to every bucket and skips an unchanged one`() {
        val buckets = s3Properties.supportedBucketNames().size

        assertThat(exportService.export(GameVersion.RETAIL)).hasSize(buckets)

        val lua = GZIPInputStream(s3.getBytes(Region.Europe, communityKey)!!.inputStream()).bufferedReader().use { it.readText() }
        assertThat(lua)
            .startsWith("do\nlocal d = { npcs = {}, objects = {}, sold = {}, taught = {}, ranks = {}, recipeItems = {}, ")
            .contains(
                "tallies = { [0] = {} }, yields = { [0] = {} }, collected = {} }\n",
                "t[100] = { name = \"Kobold \\\"Digger\\\"\", faction = \"both\", places = { { 1429, 0.403, 0.505 }, { 1429, 0.9, 0.9 } } }\nend)(d.npcs)",
                "t[200] = { name = \"Copper Vein\", places = { { 1429, 0.1, 0.2 } } }\nend)(d.objects)",
                "t[2589] = { [100] = { price = 15, limited = 3, seenAt = 2000 } }\nend)(d.sold)",
                "t[171] = { [\"Healing Potion\"] = { skillRequired = 50, cost = 120, seenAt = 2000, npcs = { [100] = true, [101] = true } } }\nend)(d.taught)",
                "t[\"Healing Potion\"] = 2600\nend)(d.recipeItems)",
                "t[\"n100\"] = { opened = 5, coin = 50, items = { [2589] = { held = 3, amount = 5 }, [2590] = 1 } }\nend)(d.tallies[0])",
                "t[\"p:2770\"] = { casts = 4, inputs = 20, single = 4, items = { [774] = 3 }, hits = { [774] = 2 } }\nend)(d.yields[0])",
            ).matches("(?s).*\nTradewrightData\\.Load\\(\"community\", \"retail\", \\d+, d\\)\nend\n")

        assertThat(exportService.export(GameVersion.RETAIL)).isEmpty()
    }

    @Test
    fun `entries are split over functions so no function reaches Lua's constant limit`() {
        val npcs = (1L..1_001L).associateWith { mapOf("name" to "N$it") }

        val body = AddonCommunityExportService.body(mapOf("npcs" to npcs))

        assertThat(body.split(";(function(t)")).hasSize(4)
    }
}
