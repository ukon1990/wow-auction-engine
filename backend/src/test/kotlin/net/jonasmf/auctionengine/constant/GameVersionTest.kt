package net.jonasmf.auctionengine.constant

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class GameVersionTest {
    @Test
    fun `locale keys stay unchanged for retail and are prefixed for forever`() {
        assertEquals("2589", GameVersion.RETAIL.localeKey(2589))
        assertEquals("forever:197:0", GameVersion.FOREVER.localeKey(197, 0))
    }

    @Test
    fun `fromId resolves the game_version table ids`() {
        assertEquals(listOf(GameVersion.RETAIL, GameVersion.FOREVER), listOf(1, 2).map(GameVersion::fromId))
    }
}
