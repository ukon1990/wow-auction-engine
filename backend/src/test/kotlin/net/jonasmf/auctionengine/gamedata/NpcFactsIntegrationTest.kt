package net.jonasmf.auctionengine.gamedata

import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

private const val MAP = 10
private const val WOLF = 8
private const val VEIN = 9

class NpcFactsIntegrationTest : ContributionMvcTest() {
    private fun npcs(vararg facts: Pair<String, Any>) =
        contribution(
            "npcs" to listOf(mapOf("npcId" to WOLF, "name" to "Wolf", "facts" to facts.toMap(), "places" to place())),
            "objects" to listOf(mapOf("objectId" to VEIN, "name" to "Vein", "places" to place())),
        )

    private fun place() = listOf(mapOf("mapId" to MAP, "x" to 0.5, "y" to 0.5))

    @Test
    fun `npc facts widen levels and counts over uploads and collectors, and take the newest other facts`() {
        upload(npcs("levelMin" to 10, "levelMax" to 11, "seenAtOnce" to 4, "title" to "Old", "reactionHorde" to "neutral"))
        upload(npcs("levelMin" to 12, "levelMax" to 12, "title" to "Den Mother", "skin" to "leather"))
        upload(
            npcs("levelMin" to 9, "levelMax" to 10, "classification" to "rareElite", "creatureTypeId" to 1, "reactionAlliance" to "hostile"),
            otherUser,
            "other-collector",
        )

        mvcGet("/api/world/retail/zones/$MAP/places", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.places[?(@.refId == $WOLF)].facts.levelMin", contains(9)))
            .andExpect(jsonPath("$.places[?(@.refId == $WOLF)].facts.levelMax", contains(12)))
            .andExpect(jsonPath("$.places[?(@.refId == $WOLF)].facts.seenAtOnce", contains(4)))
            .andExpect(jsonPath("$.places[?(@.refId == $WOLF)].facts.title", contains("Den Mother")))
            .andExpect(jsonPath("$.places[?(@.refId == $WOLF)].facts.skin", contains("leather")))
            .andExpect(jsonPath("$.places[?(@.refId == $WOLF)].facts.reactionHorde", contains("neutral")))
            .andExpect(jsonPath("$.places[?(@.refId == $WOLF)].facts.reactionAlliance", contains("hostile")))
            .andExpect(jsonPath("$.places[?(@.refId == $WOLF)].facts.classification", contains("rareElite")))
            .andExpect(jsonPath("$.places[?(@.refId == $VEIN)].facts", contains(nullValue())))
            .andExpect(jsonPath("$.places[?(@.refId == $VEIN)].worth", contains(nullValue())))

        mvcGet("/api/world/retail/npc/$WOLF", actor = null)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.facts.levelMin").value(9))
            .andExpect(jsonPath("$.facts.creatureTypeId").value(1))
            .andExpect(jsonPath("$.facts.family").doesNotExist())
        mvcGet("/api/world/retail/object/$VEIN", actor = null).andExpect(jsonPath("$.facts").value(nullValue()))
    }

    @Test
    fun `an npc without facts has none`() {
        upload(npcs())

        mvcGet("/api/world/retail/npc/$WOLF", actor = null).andExpect(jsonPath("$.facts").value(nullValue()))
    }

    @Test
    fun `invalid facts are rejected`() {
        val request = mapOf("gameVersion" to "retail", "region" to "eu", "addonVersion" to "1", "formats" to mapOf("contribute" to 1))
        mvcPost("/api/profile/addon-imports", request + mapOf("contribute" to true, "personal" to false, "collectorId" to "c", "characters" to emptyList<Any>()), user)
            .andExpect(status().isCreated)
        val id = jdbcTemplate.queryForObject("SELECT MAX(id) FROM addon_import", Long::class.java)!!

        mvcPut("/api/profile/addon-imports/$id/contribution", npcs("levelMax" to 999), user).andExpect(status().isBadRequest)
        mvcPut("/api/profile/addon-imports/$id/contribution", npcs("skin" to "fur"), user).andExpect(status().isBadRequest)
    }
}
