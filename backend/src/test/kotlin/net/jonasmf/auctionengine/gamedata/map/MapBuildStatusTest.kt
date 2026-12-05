package net.jonasmf.auctionengine.gamedata.map

import io.mockk.every
import io.mockk.mockk
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.integration.aws.AmazonS3Service
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

class MapBuildStatusTest {
    private val files = FakeGameFiles()
    private val catalog = GameMapCatalog(files, Clock.systemUTC())
    private val tables = catalog.tables(GameVersion.RETAIL)!!
    private val seen = CopyOnWriteArrayList<Pair<Int, Int>>()
    private val s3 =
        mockk<AmazonS3Service> {
            every { getBytes(any(), any()) } returns null
            every { objectExists(any(), any()) } returns false
            every { listKeys(any(), any()) } returns emptyList()
            every { listFolders(any(), any()) } returns emptyList()
            every { uploadBytes(any(), any(), any(), any()) } answers {
                status(10)?.let { seen += it.done to it.total }
                "etag"
            }
        }
    private val places = mockk<MapPlaceRepository> { every { mapIds(any()) } returns setOf(10, 11) }
    private val service = MapPictureService(catalog, MapPictureBuilder(catalog, files), places, s3, Clock.systemUTC())

    private fun status(uiMapId: Int): MapBuild? = service.buildStatus(GameVersion.RETAIL, tables, uiMapId)

    private fun waitUntil(condition: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!condition()) {
            check(System.nanoTime() < end) { "Timed out" }
            Thread.sleep(10)
        }
    }

    @Test
    fun `a build is queued, then counts its tiles of the planned total, and is cleared once done`() {
        val gate = CountDownLatch(1).also { files.gate = it }
        service.tile("retail", 10, 0, 0, 0)
        service.tile("retail", 11, 0, 0, 0)

        waitUntil { status(10)?.startedAt != null }
        assertThat(status(11)?.startedAt).isNull()
        gate.countDown()

        waitUntil { status(10) == null && status(11) == null }
        assertThat(seen.last().first).isPositive().isEqualTo(seen.last().second)
        assertThat(seen).allSatisfy { (done, total) -> assertThat(done).isBetween(0, total) }
    }

    @Test
    fun `the time left follows the rate of tiles stored since the start, not those kept`() {
        val build =
            MapBuild().apply {
                startedAt = Instant.parse("2026-01-01T00:00:00Z")
                kept = 100
                done = 200
                total = 400
            }

        assertThat(build.etaSeconds(Instant.parse("2026-01-01T00:01:40Z"))).isEqualTo(200)
        assertThat(MapBuild().etaSeconds(Instant.now())).isNull()
    }
}
