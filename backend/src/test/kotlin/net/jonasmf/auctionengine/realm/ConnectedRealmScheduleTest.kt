package net.jonasmf.auctionengine.realm

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.jonasmf.auctionengine.schedules.BackgroundWorkLauncher
import net.jonasmf.auctionengine.schedules.JobLastRuns
import net.jonasmf.auctionengine.schedules.SyncJobRunRepository
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class ConnectedRealmScheduleTest {
    private val service = mockk<ConnectedRealmService> { every { updateRealms() } returns 3 }
    private val runs = mockk<SyncJobRunRepository>(relaxed = true) { every { start(any()) } returns 7L }
    private val schedule = ConnectedRealmSchedule(service, BackgroundWorkLauncher({ it.run() }, { _, work -> work.run() }, runs = runs))

    @Test
    fun `startup update runs when realms never synced and records the realm count`() {
        every { runs.lastRuns("connected-realm-update") } returns JobLastRuns(null, null)

        schedule.updateRealmsAfterStartup()

        verify(exactly = 1) { service.updateRealms() }
        verify { runs.finish(7L, null, 3) }
    }

    @Test
    fun `startup update is skipped when realms synced within the hour`() {
        every { runs.lastRuns("connected-realm-update") } returns JobLastRuns(Instant.now().minus(Duration.ofMinutes(20)), null)

        schedule.updateRealmsAfterStartup()

        verify(exactly = 0) { service.updateRealms() }
    }

    @Test
    fun `hourly update always runs`() {
        every { runs.lastRuns(any()) } returns JobLastRuns(Instant.now(), Instant.now())

        schedule.updateRealms()

        verify(exactly = 1) { service.updateRealms() }
    }

    @Test
    fun `a failed or interrupted startup run backs off for 15 minutes, then runs again`() {
        every { runs.lastRuns("connected-realm-update") } returns JobLastRuns(null, Instant.now().minus(Duration.ofMinutes(5)))
        schedule.updateRealmsAfterStartup()
        verify(exactly = 0) { service.updateRealms() }

        every { runs.lastRuns("connected-realm-update") } returns JobLastRuns(null, Instant.now().minus(Duration.ofMinutes(20)))
        schedule.updateRealmsAfterStartup()
        verify(exactly = 1) { service.updateRealms() }
    }
}
