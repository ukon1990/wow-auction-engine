package net.jonasmf.auctionengine.dashboard

import jakarta.validation.Validation
import net.jonasmf.auctionengine.config.JsonMappers
import net.jonasmf.auctionengine.generated.model.DashboardDefinition
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import tools.jackson.databind.DatabindException

class DashboardDefinitionValidationTest {
    private val validator = Validation.buildDefaultValidatorFactory().validator

    private fun violations(definition: DashboardDefinition) = validator.validate(definition).map { it.propertyPath.toString() }

    @Test
    fun `definition within the limits is valid`() {
        assertThat(violations(dashboardDefinition(groups = 5, rulesPerGroup = 10, columns = 12))).isEmpty()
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
}
