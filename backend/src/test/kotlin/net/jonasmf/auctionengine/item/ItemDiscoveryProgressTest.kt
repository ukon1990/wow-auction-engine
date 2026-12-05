package net.jonasmf.auctionengine.item

import net.jonasmf.auctionengine.constant.GameVersion
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ItemDiscoveryProgressTest {
    private val progress = ItemDiscoveryProgress()

    @Test
    fun `a queued run starts, counts its batches per version and becomes the last run`() {
        progress.queued("admin")
        assertNull(progress.current!!.startedAt)

        progress.started("admin")
        progress.checking(GameVersion.FOREVER)
        progress.downloading(GameVersion.FOREVER, 200)
        progress.batchDone(GameVersion.FOREVER, fetched = 90, failed = 10)
        progress.batchDone(GameVersion.FOREVER, fetched = 100, failed = 0)
        progress.done(GameVersion.FOREVER, succeeded = true)
        progress.finished()

        assertNull(progress.current)
        val last = assertNotNull(progress.last)
        assertEquals("admin", last.trigger)
        assertNotNull(last.finishedAt)
        assertEquals(
            listOf(ItemDiscoveryVersionProgress(GameVersion.FOREVER, ItemDiscoveryPhase.DONE, 200, 190, 10)),
            last.versions,
        )
    }

    @Test
    fun `updates without a run are ignored and a second finish keeps the last run`() {
        progress.checking(GameVersion.RETAIL)
        assertNull(progress.current)

        progress.started("scheduled")
        progress.finished()
        progress.finished()

        assertEquals("scheduled", progress.last?.trigger)
    }
}
