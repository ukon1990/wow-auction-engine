package net.jonasmf.auctionengine.gamedata.wowhead

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** Wowhead's tooltip JSON with the raw newlines it really sends. */
internal fun wowheadTooltip(
    name: String,
    line: String,
) = "{\"name\":\"$name\",\"tooltip\":\"<table>\n    <tr><td><b class=\\\"q\\\">$name</b></td></tr>\n<tr><td>$line</td></tr></table>\n\"," +
    "\"map\":{\"zone\":722,\"coords\":{}},\"completion_category\":6}"

class WowheadNpcParseTest {
    @Test
    fun `a hit gives the name, level range and classification`() {
        assertThat(parseWowheadNpc(wowheadTooltip("Frozen Soul", "Level 37 - 38 Undead (Elite)")))
            .isEqualTo(WowheadNpc("Frozen Soul", 37, 38, "elite"))
        assertThat(parseWowheadNpc(wowheadTooltip("General Colbatann", "Level 56 - 57 Dragonkin (Rare Elite)")).classification)
            .isEqualTo("rareElite")
    }

    @Test
    fun `one level, no level and normal mobs`() {
        assertThat(parseWowheadNpc(wowheadTooltip("Glutton", "Level 40 Undead (Normal)")))
            .isEqualTo(WowheadNpc("Glutton", 40, 40, null))
        assertThat(parseWowheadNpc(wowheadTooltip("Risen Sentry", "Undead (Elite)")))
            .isEqualTo(WowheadNpc("Risen Sentry", null, null, "elite"))
    }

    @Test
    fun `a miss is empty`() {
        assertThat(parseWowheadNpc("""{"error":"ID is out of range"}""")).isEqualTo(WowheadNpc())
    }
}
