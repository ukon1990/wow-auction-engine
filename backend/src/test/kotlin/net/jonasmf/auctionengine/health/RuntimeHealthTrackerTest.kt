package net.jonasmf.auctionengine.health

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class RuntimeHealthTrackerTest {
    @Test
    fun `snapshot stays healthy when no batch is running`() {
        val tracker = RuntimeHealthTracker(Duration.ofMinutes(20))

        assertTrue(tracker.snapshot().healthy)
    }

    @Test
    fun `snapshot becomes unhealthy when batch stalls beyond threshold`() {
        val tracker = RuntimeHealthTracker(Duration.ofMillis(1))

        tracker.markUpdateBatchStarted(emptyList())
        Thread.sleep(10)

        val snapshot = tracker.snapshot()

        assertFalse(snapshot.healthy)
    }

    @Test
    fun `forever house progress does not hide a stalled retail batch`() {
        val tracker = RuntimeHealthTracker(Duration.ofMillis(1))

        tracker.markUpdateBatchStarted(emptyList())
        Thread.sleep(10)
        tracker.markUpdateBatchProgress("download-auction-payload", connectedRealmId = 2_000_111)

        assertFalse(tracker.snapshot().healthy)
    }
}
