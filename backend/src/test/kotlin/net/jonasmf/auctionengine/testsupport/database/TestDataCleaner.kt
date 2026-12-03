package net.jonasmf.auctionengine.testsupport.database

import io.awspring.cloud.dynamodb.DynamoDbOperations
import org.springframework.jdbc.core.ConnectionCallback
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component

@Component
class TestDataCleaner(
    private val jdbcTemplate: JdbcTemplate,
    private val dynamoDbOperations: DynamoDbOperations,
) {
    fun resetRelationalDatabase() {
        val tableNames =
            jdbcTemplate.queryForList(
                """
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = DATABASE()
                  AND table_type = 'BASE TABLE'
                  AND table_name NOT IN ('flyway_schema_history', 'game_version', 'salvage_researched')
                """.trimIndent(),
                String::class.java,
            )

        if (tableNames.isEmpty()) {
            return
        }

        // FOREIGN_KEY_CHECKS is per session: the truncates must run on the connection that turned it off.
        jdbcTemplate.execute(
            ConnectionCallback { connection ->
                connection.createStatement().use { statement ->
                    statement.execute("SET FOREIGN_KEY_CHECKS = 0")
                    try {
                        tableNames.forEach { statement.execute("TRUNCATE TABLE `$it`") }
                    } finally {
                        statement.execute("SET FOREIGN_KEY_CHECKS = 1")
                    }
                }
            },
        )
    }

    fun <T : Any> clearDynamoTable(clazz: Class<T>) {
        val allEntities = dynamoDbOperations.scanAll(clazz)
        allEntities.items().forEach { entity ->
            dynamoDbOperations.delete<T>(entity)
        }
    }
}
