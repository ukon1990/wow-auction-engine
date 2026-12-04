package net.jonasmf.auctionengine.schedules

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class BackgroundWorkLauncherTest {
    private val auctionLane = Executors.newSingleThreadExecutor()
    private val workLane = PriorityWorkExecutor(1, "test-work-", 5)
    private val launcher = BackgroundWorkLauncher(auctionLane, workLane)

    @AfterEach
    fun tearDown() {
        auctionLane.shutdownNow()
        workLane.close()
    }

    @Test
    fun `auction work runs while the work lane is busy`() {
        val release = CountDownLatch(1)
        val auctionRan = CountDownLatch(1)

        launcher.launchSingleFlight(AtomicBoolean(), "blocker", WorkPriority.MAINTENANCE) { release.await(5, TimeUnit.SECONDS) }
        launcher.launchSingleFlight(AtomicBoolean(), "auction", WorkPriority.AUCTION) { auctionRan.countDown() }

        assertTrue(auctionRan.await(5, TimeUnit.SECONDS))
        release.countDown()
    }

    @Test
    fun `queued stats run before earlier queued maintenance`() {
        val release = CountDownLatch(1)
        val order = Collections.synchronizedList(mutableListOf<String>())
        val done = CountDownLatch(2)

        launcher.launchSingleFlight(AtomicBoolean(), "blocker", WorkPriority.MAINTENANCE) { release.await(5, TimeUnit.SECONDS) }
        launcher.launchSingleFlight(AtomicBoolean(), "cleanup", WorkPriority.MAINTENANCE) {
            order += "cleanup"
            done.countDown()
        }
        launcher.launchSingleFlight(AtomicBoolean(), "stats", WorkPriority.STATS) {
            order += "stats"
            done.countDown()
        }
        release.countDown()

        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("stats", "cleanup"), order)
    }

    @Test
    fun `a task asked for while it runs runs exactly once more`() {
        val running = AtomicBoolean()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val runs = AtomicInteger()
        val task = {
            if (runs.incrementAndGet() == 1) {
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
        }

        assertTrue(launcher.launchSingleFlight(running, "task", WorkPriority.STATS, task))
        assertTrue(started.await(5, TimeUnit.SECONDS))
        repeat(3) { assertFalse(launcher.launchSingleFlight(running, "task", WorkPriority.STATS, task)) }
        release.countDown()

        awaitIdle(running)
        assertEquals(2, runs.get())
    }

    @Test
    fun `a failing task clears its guard`() {
        val running = AtomicBoolean()

        assertTrue(launcher.launchSingleFlight(running, "failing", WorkPriority.MAINTENANCE) { error("boom") })
        awaitIdle(running)

        assertTrue(launcher.launchSingleFlight(running, "failing", WorkPriority.MAINTENANCE) {})
    }

    private fun awaitIdle(running: AtomicBoolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (running.get() && System.nanoTime() < deadline) Thread.sleep(10)
        assertFalse(running.get())
    }
}
