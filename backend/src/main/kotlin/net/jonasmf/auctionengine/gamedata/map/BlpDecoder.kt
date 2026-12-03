package net.jonasmf.auctionengine.gamedata.map

import java.awt.image.BufferedImage
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val WIDTH_OFFSET = 12
private const val HEIGHT_OFFSET = 16
private const val MIP_OFFSETS = 20
private const val PALETTE_OFFSET = 148
private const val HEADER_BYTES = PALETTE_OFFSET + 256 * 4
private const val PALETTED = 1
private const val DXT = 2
private const val BGRA = 3
private const val DXT1_ALPHA_TYPE = 0
private const val RGB_MASK = 0xFFFFFF
private const val MAX_SIZE = 4096

/**
 * The first mip level of a BLP2 texture as an opaque RGB image (alpha is dropped: pictures are JPEG). Supports
 * palettized, DXT1, DXT3, DXT5 and uncompressed BGRA, the encodings of the game's minimap and map art tiles.
 */
fun decodeBlp(bytes: ByteArray): BufferedImage {
    val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    require(bytes.size >= HEADER_BYTES && String(bytes, 0, 4, Charsets.US_ASCII) == "BLP2" && buffer.getInt(4) == 1) { "Not a BLP2 texture" }
    val width = buffer.getInt(WIDTH_OFFSET)
    val height = buffer.getInt(HEIGHT_OFFSET)
    val offset = buffer.getInt(MIP_OFFSETS)
    require(width in 1..MAX_SIZE && height in 1..MAX_SIZE) { "BLP size out of range" }
    val compression = bytes[8].toInt()
    val dxt1 = bytes[10].toInt() == DXT1_ALPHA_TYPE
    val needed =
        when (compression) {
            PALETTED -> width * height
            BGRA -> width * height * 4
            else -> ((width + 3) / 4) * ((height + 3) / 4) * (if (dxt1) 8 else 16)
        }
    require(offset >= HEADER_BYTES && offset.toLong() + needed <= bytes.size) { "BLP data out of bounds" }
    val pixels =
        when (compression) {
            PALETTED -> IntArray(width * height) { buffer.getInt(PALETTE_OFFSET + 4 * (bytes[offset + it].toInt() and 0xFF)) }
            BGRA -> IntArray(width * height) { buffer.getInt(offset + 4 * it) }
            DXT -> decodeDxt(buffer, offset, width, height, dxt1)
            else -> error("Unsupported BLP compression $compression")
        }
    return BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).apply {
        setRGB(0, 0, width, height, IntArray(pixels.size) { pixels[it] and RGB_MASK }, 0, width)
    }
}

/** DXT1 blocks are 8 bytes of colour; DXT3 and DXT5 put 8 bytes of alpha first, which is skipped. */
private fun decodeDxt(
    buffer: ByteBuffer,
    offset: Int,
    width: Int,
    height: Int,
    dxt1: Boolean,
): IntArray {
    val pixels = IntArray(width * height)
    val blockSize = if (dxt1) 8 else 16
    val blocksWide = (width + 3) / 4
    for (block in 0 until blocksWide * ((height + 3) / 4)) {
        val colour = offset + block * blockSize + blockSize - 8
        val c0 = buffer.getShort(colour).toInt() and 0xFFFF
        val c1 = buffer.getShort(colour + 2).toInt() and 0xFFFF
        val palette = dxtPalette(c0, c1, fourColours = !dxt1 || c0 > c1)
        val indices = buffer.getInt(colour + 4)
        for (pixel in 0 until 16) {
            val column = block % blocksWide * 4 + pixel % 4
            val row = block / blocksWide * 4 + pixel / 4
            if (column < width && row < height) pixels[row * width + column] = palette[indices ushr (2 * pixel) and 3]
        }
    }
    return pixels
}

private fun dxtPalette(
    c0: Int,
    c1: Int,
    fourColours: Boolean,
): IntArray {
    val first = rgb565(c0)
    val second = rgb565(c1)
    val mix = { weightFirst: Int, weightSecond: Int ->
        IntArray(3) { (first[it] * weightFirst + second[it] * weightSecond) / (weightFirst + weightSecond) }
    }
    val third = if (fourColours) mix(2, 1) else mix(1, 1)
    val fourth = if (fourColours) mix(1, 2) else IntArray(3)
    return arrayOf(first, second, third, fourth).map { (red, green, blue) -> (red shl 16) or (green shl 8) or blue }.toIntArray()
}

private fun rgb565(colour: Int) =
    intArrayOf(
        (colour shr 11 and 0x1F) * 255 / 31,
        (colour shr 5 and 0x3F) * 255 / 63,
        (colour and 0x1F) * 255 / 31,
    )
