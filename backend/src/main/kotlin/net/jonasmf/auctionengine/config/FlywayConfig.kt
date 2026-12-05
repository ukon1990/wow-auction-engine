package net.jonasmf.auctionengine.config

import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class FlywayConfig {
    /** Migrates, then reopens the pooled connections so none keeps the long lock wait of `spring.flyway.init-sqls`. */
    @Bean
    fun flywayMigrationStrategy(): FlywayMigrationStrategy =
        FlywayMigrationStrategy { flyway: Flyway ->
            flyway.migrate()
            val dataSource = flyway.configuration.dataSource
            if (dataSource.isWrapperFor(HikariDataSource::class.java)) {
                dataSource.unwrap(HikariDataSource::class.java).hikariPoolMXBean?.softEvictConnections()
            }
        }
}
