package net.jonasmf.auctionengine.gamedata.map

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class BlpDecoderTest {
    @Test
    fun `a DXT1 block decodes its two colours and the blend between them`() {
        // Pixel 0 uses colour 0, pixel 1 colour 1, pixel 2 the 2:1 blend; the rest colour 0.
        val image = decodeBlp(dxt1Blp(RED, BLUE, indices = 0b10_01_00))

        assertThat(image.width to image.height).isEqualTo(4 to 4)
        assertThat(image.getRGB(0, 0) and 0xFFFFFF).isEqualTo(0xFF0000)
        assertThat(image.getRGB(1, 0) and 0xFFFFFF).isEqualTo(0x0000FF)
        assertThat(image.getRGB(2, 0) and 0xFFFFFF).isEqualTo(0xAA0055)
        assertThat(image.getRGB(3, 3) and 0xFFFFFF).isEqualTo(0xFF0000)
    }

    @Test
    fun `other files are refused`() {
        assertThatThrownBy { decodeBlp(ByteArray(200)) }.isInstanceOf(IllegalArgumentException::class.java)
    }
}
