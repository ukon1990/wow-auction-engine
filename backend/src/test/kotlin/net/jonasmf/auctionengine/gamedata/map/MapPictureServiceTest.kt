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

class MapPictureServiceTest {
    private val files = FakeGameFiles()
    private val catalog = GameMapCatalog(files, Clock.systemUTC())
    private val tables = catalog.tables(GameVersion.RETAIL)!!
    private val built = GameMapPicture(4, 4, 0, TILE_SIZE, tables.pictureBuild)
    private val s3 =
        mockk<AmazonS3Service> {
            every { getBytes(any(), any()) } returns null
            // Under the picture format too, so pictures drawn the old way are built again.
            every { getBytes(any(), "maps/retail/${tables.build}-v2/10/meta.json") } returns JsonMappers.storage.writeValueAsBytes(built)
            every { objectExists(any(), any()) } returns true
            every { listKeys(any(), any()) } returns emptyList()
            every { uploadBytes(any(), any(), any(), any()) } returns ""
        }
    private val service = MapPictureService(catalog, MapPictureBuilder(catalog, files), mockk(), s3, Clock.systemUTC())

    @Test
    fun `sizes are read together and then kept for a while`() {
        val ids = listOf(1, 10, 11)

        assertThat(service.sizes(GameVersion.RETAIL, tables, ids)).isEqualTo(mapOf(1 to null, 10 to built, 11 to null))
        service.sizes(GameVersion.RETAIL, tables, ids)

        verify(exactly = 3) { s3.getBytes(any(), any()) }
    }

    @Test
    fun `resume skips a built map and rebuild draws it again over the stored tiles`() {
        val meta = "maps/retail/${tables.pictureBuild}/10/meta.json"

        assertThat(service.requestBuilds(GameVersion.RETAIL, listOf(10), rebuild = false).queued).isEqualTo(1)
        awaitIdle()
        verify(exactly = 0) { s3.uploadBytes(any(), meta, any(), any()) }

        assertThat(service.requestBuilds(GameVersion.RETAIL, listOf(10), rebuild = true).queued).isEqualTo(1)
        awaitIdle()
        assertThat(service.status().failures).isEmpty()
        verify(exactly = 0) { s3.listKeys(any(), any()) }
        verify(exactly = 1) { s3.uploadBytes(any(), meta, any(), "application/json") }
    }

    private fun awaitIdle() {
        val deadline = System.currentTimeMillis() + 10_000
        while (service.status().builds.isNotEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(10)
    }
}
