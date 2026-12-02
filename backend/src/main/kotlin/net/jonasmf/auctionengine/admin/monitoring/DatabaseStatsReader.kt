package net.jonasmf.auctionengine.admin.monitoring

import net.jonasmf.auctionengine.generated.model.AdminDatabaseIndex
import net.jonasmf.auctionengine.generated.model.AdminDatabaseStats
import net.jonasmf.auctionengine.generated.model.AdminDatabaseTable
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component

private const val PERCENT = 100.0
private const val PICOS_PER_MILLI = 1_000_000_000.0
private const val LARGEST_INDEXES = 30

private val STATUS_NAMES =
    listOf(
        "Uptime", "Threads_connected", "Threads_running", "Max_used_connections", "Aborted_connects",
        "Innodb_buffer_pool_bytes_data", "Innodb_buffer_pool_bytes_dirty", "Innodb_buffer_pool_read_requests",
        "Innodb_buffer_pool_reads", "Slow_queries", "Questions", "Created_tmp_tables", "Created_tmp_disk_tables",
        "Innodb_row_lock_waits", "Innodb_row_lock_time", "Innodb_deadlocks", "Bytes_received", "Bytes_sent",
    )

/** Share of buffer pool page reads served from memory; null when nothing was read. */
fun bufferPoolHitPercent(
    readRequests: Long,
    diskReads: Long,
): Double? = if (readRequests <= 0) null else PERCENT * (1 - diskReads.toDouble() / readRequests)

/**
 * MariaDB storage, buffer pool and server counters for the admin status page. Read only on request. Per-table I/O
 * needs `performance_schema` and index sizes need read access to `mysql.innodb_index_stats`; both are left empty
 * when unavailable.
 */
@Component
class DatabaseStatsReader(
    private val jdbc: JdbcTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** `SHOW GLOBAL STATUS` values as numbers; non-numeric values are left out. */
    fun globalStatus(names: Collection<String>): Map<String, Long> =
        pairs("SHOW GLOBAL STATUS WHERE Variable_name IN (${names.joinToString { "'$it'" }})")

    fun read(): AdminDatabaseStats {
        val status = globalStatus(STATUS_NAMES)
        val variables = pairs("SHOW GLOBAL VARIABLES WHERE Variable_name IN ('max_connections', 'innodb_buffer_pool_size')")
        val (version, schema) =
            jdbc.queryForObject("SELECT VERSION(), DATABASE()") { rs, _ -> rs.getString(1) to rs.getString(2) }!!
        val tables = tables()
        fun s(name: String) = status[name] ?: 0
        return AdminDatabaseStats(
            version = version,
            schema = schema,
            uptimeSeconds = s("Uptime"),
            tableCount = tables.size.toLong(),
            totalRows = tables.sumOf { it.rows },
            dataBytes = tables.sumOf { it.dataBytes },
            indexBytes = tables.sumOf { it.indexBytes },
            freeBytes = tables.sumOf { it.freeBytes },
            threadsConnected = s("Threads_connected"),
            threadsRunning = s("Threads_running"),
            maxUsedConnections = s("Max_used_connections"),
            maxConnections = variables["max_connections"] ?: 0,
            abortedConnects = s("Aborted_connects"),
            bufferPoolSizeBytes = variables["innodb_buffer_pool_size"] ?: 0,
            bufferPoolDataBytes = s("Innodb_buffer_pool_bytes_data"),
            bufferPoolDirtyBytes = s("Innodb_buffer_pool_bytes_dirty"),
            bufferPoolHitPercent =
                bufferPoolHitPercent(s("Innodb_buffer_pool_read_requests"), s("Innodb_buffer_pool_reads")),
            slowQueries = s("Slow_queries"),
            questions = s("Questions"),
            tmpTables = s("Created_tmp_tables"),
            tmpDiskTables = s("Created_tmp_disk_tables"),
            rowLockWaits = s("Innodb_row_lock_waits"),
            rowLockTimeMs = s("Innodb_row_lock_time"),
            deadlocks = s("Innodb_deadlocks"),
            bytesReceived = s("Bytes_received"),
            bytesSent = s("Bytes_sent"),
            tables = tables,
            indexes = indexes(),
        )
    }

    private fun tables(): List<AdminDatabaseTable> {
        val io = optional("table I/O") { tableIo() }.orEmpty()
        return jdbc.query(
            """
            SELECT t.TABLE_NAME, COALESCE(t.ENGINE, '') AS engine, COALESCE(t.TABLE_ROWS, 0) AS table_rows,
                   COALESCE(t.DATA_LENGTH, 0) AS data_bytes, COALESCE(t.INDEX_LENGTH, 0) AS index_bytes,
                   COALESCE(t.DATA_FREE, 0) AS free_bytes, COALESCE(t.AVG_ROW_LENGTH, 0) AS avg_row, t.AUTO_INCREMENT,
                   (SELECT COUNT(*) FROM information_schema.PARTITIONS p
                     WHERE p.TABLE_SCHEMA = t.TABLE_SCHEMA AND p.TABLE_NAME = t.TABLE_NAME
                       AND p.PARTITION_NAME IS NOT NULL) AS partitions
            FROM information_schema.TABLES t
            WHERE t.TABLE_SCHEMA = DATABASE() AND t.TABLE_TYPE = 'BASE TABLE'
            ORDER BY t.DATA_LENGTH + t.INDEX_LENGTH DESC
            """.trimIndent(),
        ) { rs, _ ->
            val name = rs.getString("TABLE_NAME")
            val data = rs.getLong("data_bytes")
            val index = rs.getLong("index_bytes")
            val free = rs.getLong("free_bytes")
            val allocated = data + index + free
            AdminDatabaseTable(
                name = name,
                engine = rs.getString("engine"),
                rows = rs.getLong("table_rows"),
                dataBytes = data,
                indexBytes = index,
                freeBytes = free,
                averageRowBytes = rs.getLong("avg_row"),
                partitions = rs.getLong("partitions"),
                fragmentationPercent = if (allocated == 0L) 0.0 else PERCENT * free / allocated,
                autoIncrement = rs.getLong("AUTO_INCREMENT").takeUnless { rs.wasNull() },
                rowsRead = io[name]?.reads,
                rowsWritten = io[name]?.writes,
                ioWaitMs = io[name]?.waitMs,
            )
        }
    }

    private data class TableIo(
        val reads: Long,
        val writes: Long,
        val waitMs: Double,
    )

    private fun tableIo(): Map<String, TableIo> =
        jdbc
            .query(
                """
                SELECT OBJECT_NAME, COUNT_READ, COUNT_WRITE, SUM_TIMER_WAIT
                FROM performance_schema.table_io_waits_summary_by_table
                WHERE OBJECT_SCHEMA = DATABASE()
                """.trimIndent(),
            ) { rs, _ ->
                rs.getString(1) to TableIo(rs.getLong(2), rs.getLong(3), rs.getDouble(4) / PICOS_PER_MILLI)
            }.toMap()

    /** Partitions are stored as `table#P#partition`, so sizes are summed per table and index. */
    private fun indexes(): List<AdminDatabaseIndex> =
        optional("index sizes") {
            jdbc.query(
                """
                SELECT SUBSTRING_INDEX(s.table_name, '#', 1) AS table_name, s.index_name,
                       SUM(s.stat_value) * @@innodb_page_size AS size_bytes
                FROM mysql.innodb_index_stats s
                WHERE s.database_name = DATABASE() AND s.stat_name = 'size'
                GROUP BY 1, 2
                ORDER BY size_bytes DESC
                LIMIT $LARGEST_INDEXES
                """.trimIndent(),
            ) { rs, _ -> AdminDatabaseIndex(rs.getString(1), rs.getString(2), rs.getLong(3)) }
        }.orEmpty()

    private fun pairs(sql: String): Map<String, Long> =
        jdbc
            .query(sql) { rs, _ -> rs.getString(1) to rs.getString(2).toLongOrNull() }
            .mapNotNull { (name, value) -> value?.let { name to it } }
            .toMap()

    private fun <T> optional(
        what: String,
        read: () -> T,
    ): T? =
        runCatching(read)
            .onFailure { log.debug("Database {} unavailable: {}", what, it.message) }
            .getOrNull()
}
