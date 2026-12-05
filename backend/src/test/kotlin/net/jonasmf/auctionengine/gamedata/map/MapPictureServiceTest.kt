package net.jonasmf.auctionengine.gamedata.map

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.jonasmf.auctionengine.config.JsonMappers
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.generated.model.GameMapPicture
import net.jonasmf.auctionengine.integration.aws.AmazonS3Service
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap

class MapPictureServiceTest {
    private val files = FakeGameFiles()
    private val catalog = GameMapCatalog(files, Clock.systemUTC())
    private val tables = catalog.tables(GameVersion.RETAIL)!!
    private val builder = MapPictureBuilder(catalog, files)
    private val fingerprint = builder.plan(GameVersion.RETAIL, tables, 10)!!.fingerprint(2)
    private val legacy = "maps/retail/${tables.pictureBuild}/10"
    private val pointer = "maps/retail/current/10.json"
    private val built = GameMapPicture(4, 4, 0, TILE_SIZE, tables.pictureBuild)
    private val objects = ConcurrentHashMap<String, ByteArray>()
    private val s3 =
        mockk<AmazonS3Service> {
            every { getBytes(any(), any()) } answers { objects[secondArg()] }
            every { objectExists(any(), any()) } answers { objects.containsKey(secondArg<String>()) }
            every { listKeys(any(), any()) } returns emptyList()
            every { listFolders(any(), any()) } answers {
                val prefix = secondArg<String>()
                objects.keys.filter { it.startsWith(prefix) }.map { prefix + it.removePrefix(prefix).substringBefore('/') + "/" }.distinct()
            }
            every { uploadBytes(any(), any(), any(), any()) } answers {
                objects[secondArg()] = thirdArg()
                ""
            }
        }
    private val service = MapPictureService(catalog, builder, mockk(), s3, Clock.systemUTC())

    private fun put(
        key: String,
        value: Any,
    ) {
        objects[key] = JsonMappers.storage.writeValueAsBytes(value)
    }

    private fun stored() = JsonMappers.storage.readValue(objects[pointer], StoredPicture::class.java)

    private fun tilesUploaded() = objects.keys.count { it.endsWith(".jpg") }

    @Test
    fun `sizes are read together, also from before fingerprints, and then kept for a while`() {
        put("$legacy/meta.json", built)
        val ids = listOf(1, 10, 11)

        assertThat(service.sizes(GameVersion.RETAIL, tables, ids)).isEqualTo(mapOf(1 to null, 10 to built, 11 to null))
        service.sizes(GameVersion.RETAIL, tables, ids)

        // The pointer, then the build's meta.json, once per map.
        verify(exactly = 6) { s3.getBytes(any(), any()) }
    }

    @Test
    fun `a picture from before fingerprints is adopted without drawing it again`() {
        put("$legacy/meta.json", built)

        service.requestBuilds(GameVersion.RETAIL, listOf(10), rebuild = false)
        awaitIdle()

        assertThat(stored()).isEqualTo(StoredPicture(legacy, fingerprint, tables.pictureBuild, built))
        assertThat(tilesUploaded()).isZero()
    }

    @Test
    fun `a picture of an older build from before fingerprints is adopted when its textures are the same`() {
        val older = "maps/retail/1.0.0.1-v2/10"
        put("$older/meta.json", built)

        service.requestBuilds(GameVersion.RETAIL, listOf(10), rebuild = false)
        awaitIdle()

        assertThat(stored()).isEqualTo(StoredPicture(older, fingerprint, tables.pictureBuild, built))
        assertThat(tilesUploaded()).isZero()
    }

    @Test
    fun `a tile asked for with its picture's version comes from that picture, also after a newer one`() {
        objects["maps/retail/pictures/$fingerprint/0/0/0.jpg"] = byteArrayOf(1)
        objects["maps/retail/1.0.0.1-v2/10/0/0/0.jpg"] = byteArrayOf(2)
        put(pointer, StoredPicture("maps/retail/pictures/$fingerprint", fingerprint, tables.pictureBuild, built))

        val old = service.tile("retail", 10, 0, 0, 0, "1.0.0.1-v2") as MapPicture.Ready
        val new = service.tile("retail", 10, 0, 0, 0, "$fingerprint-v2") as MapPicture.Ready
        val bogus = service.tile("retail", 10, 0, 0, 0, "../../addon-data-v2") as MapPicture.Ready

        assertThat(listOf(old.bytes[0], new.bytes[0], bogus.bytes[0])).containsExactly(2, 1, 1)
    }

    @Test
    fun `a new game build keeps a picture drawn from the same textures`() {
        put(pointer, StoredPicture("maps/retail/pictures/$fingerprint", fingerprint, "1.0.0.1-v2", built))

        service.requestBuilds(GameVersion.RETAIL, listOf(10), rebuild = false)
        awaitIdle()

        assertThat(stored().checkedBuild).isEqualTo(tables.pictureBuild)
        assertThat(stored().prefix).isEqualTo("maps/retail/pictures/$fingerprint")
        assertThat(tilesUploaded()).isZero()
    }

    @Test
    fun `changed textures are drawn again while the old picture is still served`() {
        put(pointer, StoredPicture("maps/retail/pictures/old", "old", "1.0.0.1-v2", built))
        assertThat(service.size(GameVersion.RETAIL, tables, 10)).isEqualTo(built)

        service.requestBuilds(GameVersion.RETAIL, listOf(10), rebuild = false)
        awaitIdle()

        assertThat(stored().prefix).isEqualTo("maps/retail/pictures/$fingerprint")
        assertThat(stored().picture.build).isEqualTo("$fingerprint-v2")
        assertThat(objects).containsKey("maps/retail/pictures/$fingerprint/meta.json")
        assertThat(tilesUploaded()).isPositive()
    }

    @Test
    fun `rebuild draws a checked picture again`() {
        put(pointer, StoredPicture("maps/retail/pictures/$fingerprint", fingerprint, tables.pictureBuild, built))

        service.requestBuilds(GameVersion.RETAIL, listOf(10), rebuild = false)
        awaitIdle()
        assertThat(tilesUploaded()).isZero()

        service.requestBuilds(GameVersion.RETAIL, listOf(10), rebuild = true)
        awaitIdle()
        assertThat(service.status().failures).isEmpty()
        assertThat(tilesUploaded()).isPositive()
        verify(exactly = 0) { s3.listKeys(any(), any()) }
    }

    private fun awaitIdle() {
        val deadline = System.currentTimeMillis() + 10_000
        while (service.status().builds.isNotEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(10)
    }
}
