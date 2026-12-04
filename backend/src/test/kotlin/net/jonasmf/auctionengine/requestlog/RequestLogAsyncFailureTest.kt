package net.jonasmf.auctionengine.requestlog

import net.jonasmf.auctionengine.auction.AuctionItemDetailService
import net.jonasmf.auctionengine.config.MVCIntegrationTest
import net.jonasmf.auctionengine.interceptor.CORRELATION_ID_HEADER
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.BDDMockito.given
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import java.util.UUID

class RequestLogAsyncFailureTest : MVCIntegrationTest() {
    @MockitoBean private lateinit var detail: AuctionItemDetailService

    @Autowired private lateinit var capture: RequestLogCapture

    @Autowired private lateinit var repository: RequestLogRepository

    @Test
    fun `a suspend endpoint that throws keeps its lines with the stack trace`() {
        given(
            detail.itemDetail(anyString(), anyString(), anyInt(), anyString(), anyString(), anyInt(), anyString(), any(), any(), anyInt()),
        ).willThrow(IllegalStateException("boom"))
        val id = UUID.randomUUID().toString()

        val started =
            mockMvc
                .perform(
                    get("/api/auctions/items/detail?region=eu&realmSlug=aegwynn&itemId=1")
                        .contextPath("/api")
                        .header(CORRELATION_ID_HEADER, id),
                ).andReturn()
        assertThatThrownBy { mockMvc.perform(asyncDispatch(started)) }.hasRootCauseMessage("boom")
        capture.flush()

        assertThat(repository.find(id).map { it.message })
            .anySatisfy { assertThat(it).contains("Request failed").contains("IllegalStateException: boom") }
    }

    private fun <T> any(): T? = org.mockito.ArgumentMatchers.any()
}
