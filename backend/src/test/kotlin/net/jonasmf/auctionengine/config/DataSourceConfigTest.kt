package net.jonasmf.auctionengine.config

import com.zaxxer.hikari.HikariDataSource
import io.mockk.mockk
import org.springframework.mock.env.MockEnvironment
import net.jonasmf.auctionengine.admin.monitoring.MonitoringProperties
import net.jonasmf.auctionengine.admin.monitoring.QueryMetrics
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties

class DataSourceConfigTest {
    @Test
    fun `data source URL is not rewritten when branch database mode is disabled`() {
        val dataSourceProperties =
            DataSourceProperties().apply {
                url = "jdbc:mariadb://localhost:12345/test"
                username = "root"
                password = "root"
                driverClassName = "org.mariadb.jdbc.Driver"
            }
        val branchDatabaseCloner = mockk<BranchDatabaseCloner>(relaxed = true)
        val selectedDatabase =
            SelectedDatabase(
                name = "dbo",
                defaultDatabase = "dbo",
                cloneSourceDatabase = "dbo",
                branchDatabaseEnabled = false,
            )

        val dataSource =
            DataSourceConfig().dataSource(
                dataSourceProperties = dataSourceProperties,
                selectedDatabase = selectedDatabase,
                branchDatabaseCloner = branchDatabaseCloner,
                monitoring = MonitoringProperties(),
                queryMetrics = QueryMetrics(MonitoringProperties()),
                observations = org.springframework.beans.factory.support.StaticListableBeanFactory().getBeanProvider(io.micrometer.observation.ObservationRegistry::class.java),
                environment =
                    MockEnvironment()
                        .withProperty("spring.datasource.hikari.maximum-pool-size", "30")
                        .withProperty("spring.datasource.hikari.leak-detection-threshold", "30000"),
            )

        assertEquals("jdbc:mariadb://localhost:12345/test", dataSourceProperties.url)
        val pool = dataSource.unwrap(HikariDataSource::class.java)
        assertEquals(30, pool.maximumPoolSize)
        assertEquals(30000, pool.leakDetectionThreshold)
        verify(exactly = 0) {
            branchDatabaseCloner.prepareBranchDatabase(any(), any(), any(), any())
        }
    }
}
