package net.jonasmf.auctionengine.admin.item

import io.mockk.every
import io.mockk.mockk
import net.jonasmf.auctionengine.item.ItemDiscoveryProgress
import net.jonasmf.auctionengine.item.ItemSchedule
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AdminItemDiscoveryServiceTest {
    private val schedule = mockk<ItemSchedule>()
    private val service = AdminItemDiscoveryService(mockk(), schedule, ItemDiscoveryProgress())

    @Test
    fun `run answers conflict while a discovery run is queued or running`() {
        every { schedule.syncItems() } returns false

        val error = assertFailsWith<ResponseStatusException> { service.run() }

        assertEquals(HttpStatus.CONFLICT, error.statusCode)
    }
}
