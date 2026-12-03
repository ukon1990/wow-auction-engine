package net.jonasmf.auctionengine.gamedata.map

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val BLP_HEADER_BYTES = 148 + 1024

/** A [size] × [size] DXT1 BLP2 texture of one repeated block: colours [c0] and [c1] (RGB565), 2-bit [indices] per pixel. */
internal fun dxt1Blp(
    c0: Int,
    c1: Int,
    indices: Int = 0,
    size: Int = 4,
): ByteArray {
    val blocks = (size / 4) * (size / 4)
    val buffer =
        ByteBuffer
            .allocate(BLP_HEADER_BYTES + 8 * blocks)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put("BLP2".toByteArray())
            .putInt(1)
            .put(byteArrayOf(2, 0, 0, 0))
            .putInt(size)
            .putInt(size)
            .putInt(BLP_HEADER_BYTES)
            .position(BLP_HEADER_BYTES)
    repeat(blocks) { buffer.putShort(c0.toShort()).putShort(c1.toShort()).putInt(indices) }
    return buffer.array()
}

/** A WDT whose MAID chunk lists [minimap] (`y * 64 + x` → file id). */
internal fun wdt(minimap: Map<Int, Int>): ByteArray {
    val buffer = ByteBuffer.allocate(12 + 8 + 64 * 64 * 32).order(ByteOrder.LITTLE_ENDIAN)
    buffer.put("REVM".toByteArray()).putInt(4).putInt(18)
    buffer.put("DIAM".toByteArray()).putInt(64 * 64 * 32)
    minimap.forEach { (index, fileId) -> buffer.putInt(20 + index * 32 + 28, fileId) }
    return buffer.array()
}

internal const val RED = 0xF800
internal const val BLUE = 0x001F

internal const val WDT = 100
internal const val MINIMAP_TILE = 200
internal const val ART_TILE = 201

/**
 * The cosmic map (946) with a continent (1) on its right half (a map link), a zone (10) on one minimap tile, a cave
 * (11) with map art and a two-floor dungeon (12, 13) of instance map 33 with neither, entered at the zone's (0.25, 0.5).
 * The zone covers world x 0..533⅓ and y 0..533⅓: tile (31, 31), the continent's middle quarter.
 */
private val TABLES =
    mapOf(
        "UiMap" to "Name_lang,ID,ParentUiMapID,Type\nCosmic,946,0,0\nContinent,1,946,2\nZone,10,1,3\nCave,11,10,5\nDungeon,12,10,4\nDungeon,13,10,4\n",
        "UiMapAssignment" to
            """
            UiMin_0,UiMin_1,UiMax_0,UiMax_1,Region_0,Region_1,Region_2,Region_3,Region_4,Region_5,UiMapID,OrderIndex,MapID,WMOGroupID
            0,0,1,1,-1066.6667,-1066.6667,-1,1066.6667,1066.6667,1,1,0,0,0
            0,0,1,1,0,0,-1,533.3333,533.3333,1,10,0,0,0
            0,0,1,1,100,100,-1,200,200,1,11,0,0,5
            0,0,1,1,100,100,-1,200,200,1,12,0,33,6
            0,0,1,1,100,100,-1,200,200,1,13,0,33,7
            """.trimIndent(),
        "Map" to "ID,WdtFileDataID\n0,$WDT\n",
        "UiMapXMapArt" to "UiMapID,UiMapArtID,PhaseID\n11,5,0\n",
        "UiMapArt" to "ID,UiMapArtStyleID\n5,1\n",
        "UiMapArtStyleLayer" to "UiMapArtStyleID,LayerIndex,LayerWidth,LayerHeight,TileWidth,TileHeight\n1,0,6,4,4,4\n",
        "UiMapGroupMember" to "ID,Name_lang,UiMapGroupID,UiMapID,FloorIndex,RelativeHeightIndex\n1,Upper,7,12,1,0\n2,Lower,7,13,2,0\n",
        "UiMapLink" to "UiMin_0,UiMin_1,UiMax_0,UiMax_1,ID,ParentUiMapID,OrderIndex,ChildUiMapID\n0,0,0.1,0.1,2,946,1,1\n0.5,0.25,1,0.75,1,946,0,1\n",
        "JournalInstance" to "ID,Name_lang,Description_lang,MapID\n63,Dungeon,\"Long,\nquoted\",33\n",
        "JournalInstanceEntrance" to "ID,Position_0,Position_1,Position_2,MapID,AreaTableID,Faction,JournalInstanceID\n3,266.6667,400,0,0,0,-1,63\n",
        "UiMapArtTile" to "UiMapArtID,LayerIndex,RowIndex,ColIndex,FileDataID\n5,0,0,0,$ART_TILE\n5,0,0,1,$ART_TILE\n",
    )

/**
 * [GameFiles] for tests: the tables above, with German zone names, for a new build per instance (so pictures other
 * tests stored are not found). [gate], when set, holds file downloads until it opens. Tables in [missing] do not exist,
 * those in [replaced] have other contents.
 */
class FakeGameFiles(
    private val missing: Set<String> = emptySet(),
    private val replaced: Map<String, String> = emptyMap(),
) : GameFiles {
    private val build = UUID.randomUUID().toString()
    val fetched: MutableList<Int> = CopyOnWriteArrayList()

    @Volatile
    var gate: CountDownLatch? = null

    override fun latestBuild(product: String) = build

    override fun table(
        name: String,
        build: String,
        locale: String,
    ) = (TABLES + replaced).filterKeys { it !in missing }.getValue(name).let { if (locale == "deDE") it.replace("Zone,10", "Zone DE,10") else it }

    override fun files(
        build: String,
        fileIds: Collection<Int>,
    ): Map<Int, ByteArray> {
        gate?.await(1, TimeUnit.MINUTES)
        fetched += fileIds
        val files = mapOf(WDT to wdt(mapOf(31 * 64 + 31 to MINIMAP_TILE)), MINIMAP_TILE to dxt1Blp(RED, RED), ART_TILE to dxt1Blp(BLUE, BLUE))
        return fileIds.mapNotNull { id -> files[id]?.let { id to it } }.toMap()
    }
}
