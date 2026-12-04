package net.jonasmf.auctionengine.config

import net.jonasmf.auctionengine.admin.monitoring.MonitoringProperties
import net.jonasmf.auctionengine.admin.monitoring.QueryMetrics
import io.micrometer.observation.ObservationRegistry
import net.jonasmf.auctionengine.tracing.SqlObservationListener
import org.springframework.beans.factory.ObjectProvider
import net.ttddyy.dsproxy.support.ProxyDataSourceBuilder
import com.zaxxer.hikari.HikariDataSource
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties
import org.springframework.core.env.Environment
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import javax.sql.DataSource

@Configuration(proxyBeanMethods = false)
class DataSourceConfig {
    @Bean
    fun dataSource(
        dataSourceProperties: DataSourceProperties,
        selectedDatabase: SelectedDatabase,
        branchDatabaseCloner: BranchDatabaseCloner,
        monitoring: MonitoringProperties,
        queryMetrics: QueryMetrics,
        observations: ObjectProvider<ObservationRegistry>,
        environment: Environment,
    ): DataSource {
        val pool = createPool(dataSourceProperties, selectedDatabase, branchDatabaseCloner)
        // Boot binds spring.datasource.hikari.* only to its own DataSource bean, so bind it to this one.
        Binder.get(environment).bind("spring.datasource.hikari", Bindable.ofInstance(pool))
        val builder = ProxyDataSourceBuilder.create(pool).name("auction-engine").listener(SqlObservationListener(observations))
        return (if (monitoring.enabled) builder.listener(queryMetrics) else builder).build()
    }

    private fun createPool(
        dataSourceProperties: DataSourceProperties,
        selectedDatabase: SelectedDatabase,
        branchDatabaseCloner: BranchDatabaseCloner,
    ): HikariDataSource {
        val jdbcUrl = dataSourceProperties.url.orEmpty()
        if (!selectedDatabase.branchDatabaseEnabled) {
            return dataSourceProperties.initializeDataSourceBuilder().type(HikariDataSource::class.java).build()
        }

        branchDatabaseCloner.prepareBranchDatabase(
            jdbcUrl = jdbcUrl,
            username = dataSourceProperties.username,
            password = dataSourceProperties.password,
            selectedDatabase = selectedDatabase,
        )

        dataSourceProperties.url = jdbcUrl.withDatabase(selectedDatabase.name)
        return dataSourceProperties.initializeDataSourceBuilder().type(HikariDataSource::class.java).build()
    }
}

internal fun String.withDatabase(database: String): String {
    val prefix = "jdbc:mariadb://"
    if (!startsWith(prefix)) return this
    val queryIndex = indexOf('?')
    val query = if (queryIndex == -1) "" else substring(queryIndex)
    val withoutQuery = if (queryIndex == -1) this else substring(0, queryIndex)
    val pathIndex = withoutQuery.indexOf('/', prefix.length)
    return if (pathIndex == -1) {
        "$withoutQuery/$database$query"
    } else {
        withoutQuery.substring(0, pathIndex + 1) + database + query
    }
}
