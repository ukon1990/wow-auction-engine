package net.jonasmf.auctionengine.dashboard

import jakarta.validation.Validation
import net.jonasmf.auctionengine.config.JsonMappers
import net.jonasmf.auctionengine.generated.model.DashboardDefinition
import net.jonasmf.auctionengine.generated.model.DashboardRequest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.DatabindException

class DashboardDefinitionValidationTest {
    private val validator = Validation.buildDefaultValidatorFactory().validator

    private fun violations(definition: DashboardDefinition) = validator.validate(definition).map { it.propertyPath.toString() }

    private fun assertRejected(request: DashboardRequest) =
        assertThatThrownBy { validateDashboardRequest(request) }
            .isInstanceOfSatisfying(ResponseStatusException::class.java) { assertThat(it.statusCode.value()).isEqualTo(400) }

    @Test
    fun `definition within the limits is valid`() {
        assertThat(violations(dashboardDefinition(groups = 5, rulesPerGroup = 10, columns = 12))).isEmpty()
        assertThatCode { validateDashboardRequest(dashboardRequest()) }.doesNotThrowAnyException()
    }

    @Test
    fun `oversized lists are rejected`() {
        assertThat(violations(dashboardDefinition(groups = 6))).containsExactly("ruleGroups")
        assertThat(violations(dashboardDefinition(rulesPerGroup = 11))).containsExactly("ruleGroups[0].rules")
        assertThat(violations(dashboardDefinition(columns = 13))).containsExactly("columns")
    }

    @Test
    fun `unknown condition is rejected`() {
        val body =
            """
            {"source":"market","columns":[],"ruleGroups":[{"rules":[
              {"field":"price","condition":"between","target":{"value":"5"}}]}]}
            """.trimIndent()

        assertThatThrownBy { JsonMappers.storage.readValue(body, DashboardDefinition::class.java) }
            .isInstanceOf(DatabindException::class.java)
    }

    @Test
    fun `invalid tags and field ids are rejected`() {
        assertRejected(dashboardRequest().copy(tags = listOf(" ")))
        assertRejected(dashboardRequest().copy(tags = listOf("x".repeat(33))))
        assertRejected(dashboardRequest().copy(tags = listOf("Gold", "gold")))
        assertRejected(dashboardRequest().copy(definition = dashboardDefinition().copy(columns = listOf("c".repeat(65)))))
    }
}
