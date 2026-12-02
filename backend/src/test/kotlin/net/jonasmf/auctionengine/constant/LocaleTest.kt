package net.jonasmf.auctionengine.constant

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class LocaleTest {
    @Test
    fun `fromOrdinalInt reads the ordinal JPA stores for every locale`() {
        assertEquals(Locale.entries, Locale.entries.map { Locale.fromOrdinalInt(it.ordinal) })
        assertEquals(Locale.IT_IT, Locale.fromOrdinalInt(8))
        assertThrows<IllegalArgumentException> { Locale.fromOrdinalInt(Locale.entries.size) }
    }
}
