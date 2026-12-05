package net.jonasmf.auctionengine.config

import com.zaxxer.hikari.HikariDataSource
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import javax.sql.DataSource

class DataSourceLockWaitIntegrationTest : IntegrationTestBase() {
    @Autowired
    private lateinit var dataSource: DataSource

    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Test
    fun `pooled connections give up on a locked table and a full pool within seconds`() {
        assertThat(jdbcTemplate.queryForObject("SELECT @@SESSION.lock_wait_timeout", Long::class.java)).isEqualTo(15)
        assertThat(dataSource.unwrap(HikariDataSource::class.java).connectionTimeout).isEqualTo(10_000)
    }
}
