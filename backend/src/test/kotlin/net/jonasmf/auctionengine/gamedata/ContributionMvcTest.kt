package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.config.MVCIntegrationTest
import org.springframework.beans.factory.annotation.Autowired
import net.jonasmf.auctionengine.testsupport.container.SharedTestContainers
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

private const val IMPORTS = "/api/profile/addon-imports"

/** Controller tests reading contributed data, which they add through the real upload API. */
abstract class ContributionMvcTest : MVCIntegrationTest() {
    @Autowired
    protected lateinit var jdbcTemplate: JdbcTemplate

    /** Creates a contributing import, uploads [section] and completes it. */
    protected fun upload(
        section: Map<String, Any>,
        actor: Actor = user,
        collectorId: String = "collector",
        gameVersion: String = "retail",
    ) {
        val request =
            mapOf(
                "gameVersion" to gameVersion,
                "region" to "eu",
                "addonVersion" to "1.2.0",
                "formats" to mapOf("contribute" to 1),
                "personal" to false,
                "contribute" to true,
                "collectorId" to collectorId,
                "characters" to emptyList<Any>(),
            )
        mvcPost(IMPORTS, request, actor).andExpect(status().isCreated)
        val id = jdbcTemplate.queryForObject("SELECT MAX(id) FROM addon_import", Long::class.java)!!
        mvcPut("$IMPORTS/$id/contribution", section, actor).andExpect(status().isNoContent)
        mvcPost("$IMPORTS/$id/complete", actor = actor).andExpect(status().isOk)
    }
    companion object {
        /** Map listings read picture sizes from S3: Floci instead of AWS. */
        @JvmStatic
        @DynamicPropertySource
        fun registerS3Properties(registry: DynamicPropertyRegistry) {
            SharedTestContainers.registerFlociCredentials(registry)
            registry.add("spring.cloud.aws.s3.endpoint") {
                val floci = SharedTestContainers.flociContainer
                "http://${floci.host}:${floci.getMappedPort(4566)}"
            }
            registry.add("spring.cloud.aws.s3.bootstrap-enabled") { true }
        }
    }
}

/** An empty contribution section with [parts] set. */
internal fun contribution(vararg parts: Pair<String, Any>): Map<String, Any> =
    listOf("npcs", "objects", "vendorItems", "trainers", "recipeItems", "loot", "yields", "sales")
        .associateWith { emptyList<Any>() } + parts
