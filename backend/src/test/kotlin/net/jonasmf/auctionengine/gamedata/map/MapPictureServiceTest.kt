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
        }
    private val service = MapPictureService(catalog, MapPictureBuilder(catalog, files), mockk(), s3, Clock.systemUTC())

    @Test
    fun `sizes are read together and then kept for a while`() {
        val ids = listOf(1, 10, 11)

        assertThat(service.sizes(GameVersion.RETAIL, tables, ids)).isEqualTo(mapOf(1 to null, 10 to built, 11 to null))
        service.sizes(GameVersion.RETAIL, tables, ids)

        verify(exactly = 3) { s3.getBytes(any(), any()) }
    }
}
