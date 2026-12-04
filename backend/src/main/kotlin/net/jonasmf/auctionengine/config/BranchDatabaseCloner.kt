package net.jonasmf.auctionengine.config

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.sql.Connection
import java.sql.DriverManager

@Component
class BranchDatabaseCloner {
    private val logger = LoggerFactory.getLogger(javaClass)

    fun prepareBranchDatabase(
        jdbcUrl: String,
        username: String?,
        password: String?,
        selectedDatabase: SelectedDatabase,
    ) {
        if (!selectedDatabase.shouldCloneFromTemplate) return

        val startedAt = System.nanoTime()
        DriverManager.getConnection(jdbcUrl.withoutDatabase(), username, password).use { connection ->
            connection.autoCommit = false
            try {
                connection.lockBranchDatabase(selectedDatabase.name)
                require(connection.databaseExists(selectedDatabase.cloneSourceDatabase)) {
                    "Template database '${selectedDatabase.cloneSourceDatabase}' does not exist"
                }
                if (connection.databaseExists(selectedDatabase.name)) {
                    connection.cloneViews(
                        sourceDatabase = selectedDatabase.cloneSourceDatabase,
                        targetDatabase = selectedDatabase.name,
                        replaceExisting = false,
                    )
                    connection.backfillAuctionSnapshotIfMissing(
                        sourceDatabase = selectedDatabase.cloneSourceDatabase,
                        targetDatabase = selectedDatabase.name,
                    )
                    connection.backfillMissingRecipeAuctionSnapshot(
                        sourceDatabase = selectedDatabase.cloneSourceDatabase,
                        targetDatabase = selectedDatabase.name,
                    )
                    connection.commit()
                    logger.info(
                        "Using existing local dev database {} after {} ms",
                        selectedDatabase.name,
                        elapsedMillis(startedAt),
                    )
                    return
                }

                logger.info(
                    "Creating local dev database {} from {}",
                    selectedDatabase.name,
                    selectedDatabase.cloneSourceDatabase,
                )
                connection.cloneDatabase(
                    sourceDatabase = selectedDatabase.cloneSourceDatabase,
                    targetDatabase = selectedDatabase.name,
                )
                connection.commit()
                logger.info(
                    "Created local dev database {} from {} in {} ms",
                    selectedDatabase.name,
                    selectedDatabase.cloneSourceDatabase,
                    elapsedMillis(startedAt),
                )
            } catch (ex: Exception) {
                connection.rollback()
                logger.warn(
                    "Failed preparing local dev database {} from {} after {} ms",
                    selectedDatabase.name,
                    selectedDatabase.cloneSourceDatabase,
                    elapsedMillis(startedAt),
                )
                throw ex
            }
        }
    }
}

private fun elapsedMillis(startedAt: Long): Long = (System.nanoTime() - startedAt) / 1_000_000

private val SKIP_DATA_TABLES =
    setOf(
        "admin_job",
        "auction_house_file_log",
        "auction_update_history",
        "auction_price",
        "blizzard_media_fetch_failure",
        "file_reference",
        "item_fetch_failure",
    )

private val BOUNDED_HISTORY_TABLES =
    setOf(
        "auction_stats_daily",
        "auction_stats_hourly",
    )

private val BOUNDED_SNAPSHOT_TABLES =
    setOf(
        "connected_realm_update_history",
        "auction",
    )

private val SEQUENCE_RESETS =
    mapOf(
        "auction_house_seq" to SequenceReset(tableName = "auction_house", columnName = "id"),
        "file_reference_seq" to SequenceReset(tableName = "file_reference", columnName = "id"),
    )

private data class DatabaseObject(
    val name: String,
    val type: DatabaseObjectType,
)

private data class DatabaseView(
    val name: String,
    val definition: String,
)

private enum class DatabaseObjectType {
    TABLE,
    SEQUENCE,
}

private data class SequenceReset(
    val tableName: String,
    val columnName: String,
)

internal fun String.withoutDatabase(): String {
    val prefix = "jdbc:mariadb://"
    if (!startsWith(prefix)) return this
    val queryIndex = indexOf('?')
    val query = if (queryIndex == -1) "" else substring(queryIndex)
    val withoutQuery = if (queryIndex == -1) this else substring(0, queryIndex)
    val pathIndex = withoutQuery.indexOf('/', prefix.length)
    return if (pathIndex == -1) {
        "$withoutQuery/$query"
    } else {
        withoutQuery.substring(0, pathIndex + 1) + query
    }
}

private fun Connection.lockBranchDatabase(databaseName: String) {
    prepareStatement("SELECT GET_LOCK(?, 60)").use { statement ->
        statement.setString(1, "wae.branch-database.$databaseName")
        statement.executeQuery().use { result ->
            require(result.next() && result.getInt(1) == 1) {
                "Timed out waiting for branch database clone lock for '$databaseName'"
            }
        }
    }
}

private fun Connection.databaseExists(database: String): Boolean =
    prepareStatement(
        "SELECT EXISTS(SELECT 1 FROM information_schema.schemata WHERE schema_name = ?)",
    ).use { statement ->
        statement.setString(1, database)
        statement.executeQuery().use { result ->
            result.next()
            result.getBoolean(1)
        }
    }

private fun Connection.cloneDatabase(
    sourceDatabase: String,
    targetDatabase: String,
) {
    executeSql(
        """
        CREATE DATABASE ${quoteIdentifier(targetDatabase)}
        CHARACTER SET utf8mb3
        COLLATE utf8mb3_general_ci
        """.trimIndent(),
    )
    executeSql("SET FOREIGN_KEY_CHECKS = 0")
    try {
        val objects = databaseObjects(sourceDatabase)
        cloneTablesAndSequences(sourceDatabase = sourceDatabase, targetDatabase = targetDatabase, objects = objects)
        resetCopiedSequences(targetDatabase = targetDatabase, sequences = objects.sequences())
        cloneViews(sourceDatabase = sourceDatabase, targetDatabase = targetDatabase)
    } finally {
        executeSql("SET FOREIGN_KEY_CHECKS = 1")
    }
}

private fun Connection.cloneTablesAndSequences(
    sourceDatabase: String,
    targetDatabase: String,
    objects: List<DatabaseObject>,
) {
    objects.forEach { databaseObject ->
        val objectName = databaseObject.name
        val createObjectSql =
            when (databaseObject.type) {
                DatabaseObjectType.SEQUENCE -> showCreateSequence(sourceDatabase, objectName)
                DatabaseObjectType.TABLE -> showCreateTable(sourceDatabase, objectName)
            }.qualifyCreateTableOrSequence(targetDatabase, objectName)
        executeSql(createObjectSql)
        if (databaseObject.type == DatabaseObjectType.TABLE) {
            cloneData(
                sourceDatabase = sourceDatabase,
                targetDatabase = targetDatabase,
                tableName = objectName,
            )
        }
    }
}

private fun Connection.cloneData(
    sourceDatabase: String,
    targetDatabase: String,
    tableName: String,
) {
    dataCopySql(
        sourceDatabase = sourceDatabase,
        targetDatabase = targetDatabase,
        tableName = tableName,
        columns = sharedColumns(sourceDatabase, targetDatabase, tableName),
    )?.let(::executeSql)
}

internal fun dataCopySql(
    sourceDatabase: String,
    targetDatabase: String,
    tableName: String,
    columns: List<String>? = null,
): String? {
    if (tableName in SKIP_DATA_TABLES) return null
    if (tableName in BOUNDED_SNAPSHOT_TABLES) {
        return boundedSnapshotCopySql(
            sourceDatabase = sourceDatabase,
            targetDatabase = targetDatabase,
            tableName = tableName,
            columns = columns,
        )
    }

    val sql =
        """
        INSERT INTO ${quoteIdentifier(targetDatabase)}.${quoteIdentifier(tableName)}${insertColumnList(columns)}
        SELECT ${selectColumnList("t", columns)}
        FROM ${quoteIdentifier(sourceDatabase)}.${quoteIdentifier(tableName)} t
        """.trimIndent()

    return if (tableName in BOUNDED_HISTORY_TABLES) {
        "$sql\nWHERE t.`date` >= DATE_SUB(CURDATE(), INTERVAL 6 DAY)"
    } else {
        sql
    }
}

internal fun boundedSnapshotCopySql(
    sourceDatabase: String,
    targetDatabase: String,
    tableName: String,
    columns: List<String>? = null,
): String? =
    when (tableName) {
        "connected_realm_update_history" ->
            """
            INSERT INTO ${quoteIdentifier(targetDatabase)}.${quoteIdentifier(tableName)}${insertColumnList(columns)}
            SELECT ${selectColumnList("cruh", columns)}
            FROM ${quoteIdentifier(sourceDatabase)}.${quoteIdentifier(tableName)} cruh
                INNER JOIN (
                    SELECT connected_realm_id, MAX(id) AS latest_id
                    FROM ${quoteIdentifier(sourceDatabase)}.${quoteIdentifier(tableName)}
                    GROUP BY connected_realm_id
                ) latest ON latest.latest_id = cruh.id
            """.trimIndent()
        "auction" ->
            """
            INSERT INTO ${quoteIdentifier(targetDatabase)}.${quoteIdentifier(tableName)}${insertColumnList(columns)}
            SELECT ${selectColumnList("a", columns)}
            FROM ${quoteIdentifier(sourceDatabase)}.${quoteIdentifier(tableName)} a
            WHERE a.update_history_id IN (
                SELECT MAX(id)
                FROM ${quoteIdentifier(sourceDatabase)}.connected_realm_update_history
                GROUP BY connected_realm_id
            )
              AND a.item_id IN (${recipePricingItemIdsSql(sourceDatabase)})
            """.trimIndent()
        else -> null
    }

private fun Connection.backfillAuctionSnapshotIfMissing(
    sourceDatabase: String,
    targetDatabase: String,
) {
    if (tableRowCount(targetDatabase, "auction") > 0) return

    val logger = LoggerFactory.getLogger(BranchDatabaseCloner::class.java)
    logger.info(
        "Backfilling latest auction snapshot into existing local dev database {} from {}",
        targetDatabase,
        sourceDatabase,
    )
    BOUNDED_SNAPSHOT_TABLES.forEach { tableName ->
        boundedSnapshotCopySql(
            sourceDatabase = sourceDatabase,
            targetDatabase = targetDatabase,
            tableName = tableName,
            columns = sharedColumns(sourceDatabase, targetDatabase, tableName),
        )?.let(::executeSql)
    }
}

private fun Connection.backfillMissingRecipeAuctionSnapshot(
    sourceDatabase: String,
    targetDatabase: String,
) {
    val logger = LoggerFactory.getLogger(BranchDatabaseCloner::class.java)
    val historyColumns = sharedColumns(sourceDatabase, targetDatabase, "connected_realm_update_history")
    val auctionColumns = sharedColumns(sourceDatabase, targetDatabase, "auction")
    val insertedHistory =
        createStatement().use { statement ->
            statement.executeUpdate(
                """
                INSERT IGNORE INTO ${qualifiedIdentifier(targetDatabase, "connected_realm_update_history")}${insertColumnList(historyColumns)}
                SELECT ${selectColumnList("source_history", historyColumns)}
                FROM ${qualifiedIdentifier(sourceDatabase, "connected_realm_update_history")} source_history
                    INNER JOIN (
                        SELECT connected_realm_id, MAX(id) AS latest_id
                        FROM ${qualifiedIdentifier(sourceDatabase, "connected_realm_update_history")}
                        GROUP BY connected_realm_id
                    ) latest ON latest.latest_id = source_history.id
                WHERE NOT EXISTS (
                    SELECT 1
                    FROM ${qualifiedIdentifier(targetDatabase, "connected_realm_update_history")} target_history
                    WHERE target_history.id = source_history.id
                )
                """.trimIndent(),
            )
        }
    val insertedAuctions =
        createStatement().use { statement ->
            statement.executeUpdate(
                """
                INSERT IGNORE INTO ${qualifiedIdentifier(targetDatabase, "auction")}${insertColumnList(auctionColumns)}
                SELECT ${selectColumnList("source_auction", auctionColumns)}
                FROM ${qualifiedIdentifier(sourceDatabase, "auction")} source_auction
                    INNER JOIN (
                        SELECT connected_realm_id, MAX(id) AS latest_id
                        FROM ${qualifiedIdentifier(sourceDatabase, "connected_realm_update_history")}
                        GROUP BY connected_realm_id
                    ) latest
                        ON latest.latest_id = source_auction.update_history_id
                        AND latest.connected_realm_id = source_auction.connected_realm_id
                WHERE source_auction.item_id IN (${recipePricingItemIdsSql(targetDatabase)})
                  AND NOT EXISTS (
                      SELECT 1
                      FROM ${qualifiedIdentifier(targetDatabase, "auction")} target_auction
                          INNER JOIN (
                              SELECT connected_realm_id, MAX(id) AS latest_id
                              FROM ${qualifiedIdentifier(targetDatabase, "connected_realm_update_history")}
                              GROUP BY connected_realm_id
                          ) target_latest
                              ON target_latest.latest_id = target_auction.update_history_id
                              AND target_latest.connected_realm_id = target_auction.connected_realm_id
                      WHERE target_auction.item_id = source_auction.item_id
                        AND target_auction.connected_realm_id = source_auction.connected_realm_id
                  )
                """.trimIndent(),
            )
        }
    if (insertedHistory > 0 || insertedAuctions > 0) {
        logger.info(
            "Backfilled {} connected realm snapshots and {} auction rows into {} from {}",
            insertedHistory,
            insertedAuctions,
            targetDatabase,
            sourceDatabase,
        )
    }
}

internal fun recipePricingItemIdsSql(database: String): String =
    """
    SELECT DISTINCT item_id
    FROM (
        SELECT item_id
        FROM ${quoteIdentifier(database)}.v_recipe_reagent
        UNION ALL
        SELECT crafted_item_id AS item_id
        FROM ${quoteIdentifier(database)}.v_recipe_crafted_output
        UNION ALL
        SELECT rrk.item_id
        FROM ${quoteIdentifier(database)}.recipe_reagent_rank rrk
            INNER JOIN ${quoteIdentifier(database)}.v_recipe_reagent rr
                ON rr.internal_id = rrk.recipe_reagent_id
    ) recipe_items
    WHERE item_id IS NOT NULL
    """.trimIndent()

private fun Connection.tableRowCount(
    database: String,
    tableName: String,
): Long =
    createStatement().use { statement ->
        statement
            .executeQuery("SELECT COUNT(*) FROM ${qualifiedIdentifier(database, tableName)}")
            .use { result ->
                result.next()
                result.getLong(1)
            }
    }

private fun Connection.resetCopiedSequences(
    targetDatabase: String,
    sequences: List<String>,
) {
    sequences
        .mapNotNull { sequenceName -> SEQUENCE_RESETS[sequenceName]?.let { sequenceName to it } }
        .forEach { (sequenceName, reset) ->
            val nextValue =
                maxValue(
                    database = targetDatabase,
                    tableName = reset.tableName,
                    columnName = reset.columnName,
                ) + 1
            executeSql("DO SETVAL(${qualifiedIdentifier(targetDatabase, sequenceName)}, $nextValue, 0)")
        }
}

private fun Connection.maxValue(
    database: String,
    tableName: String,
    columnName: String,
): Long =
    createStatement().use { statement ->
        statement
            .executeQuery(
                """
                SELECT COALESCE(MAX(${quoteIdentifier(columnName)}), 0)
                FROM ${qualifiedIdentifier(database, tableName)}
                """.trimIndent(),
            ).use { result ->
                result.next()
                result.getLong(1)
            }
    }

private fun Connection.cloneViews(
    sourceDatabase: String,
    targetDatabase: String,
    replaceExisting: Boolean = true,
) {
    val sourceViews = views(sourceDatabase)
    val viewNamesToClone =
        if (replaceExisting) {
            sourceViews.mapTo(mutableSetOf(), DatabaseView::name)
        } else {
            missingViewNames(
                sourceViewNames = sourceViews.mapTo(mutableSetOf(), DatabaseView::name),
                targetViewNames = views(targetDatabase).mapTo(mutableSetOf(), DatabaseView::name),
            )
        }
    sourceViews
        .filter { it.name in viewNamesToClone }
        .dependencyOrdered()
        .forEach { view ->
            val viewName = view.name
            val createViewSql =
                cloneViewSql(
                    createViewSql = showCreateView(sourceDatabase, viewName),
                    sourceDatabase = sourceDatabase,
                    targetDatabase = targetDatabase,
                    viewName = viewName,
                )
            executeSql(createViewSql)
        }
}

internal fun missingViewNames(
    sourceViewNames: Set<String>,
    targetViewNames: Set<String>,
): Set<String> = sourceViewNames - targetViewNames

internal fun cloneViewSql(
    createViewSql: String,
    sourceDatabase: String,
    targetDatabase: String,
    viewName: String,
): String {
    val createPrefix =
        Regex(
            """(?is)^CREATE\s+(?:OR\s+REPLACE\s+)?(?:ALGORITHM\s*=\s*\S+\s+)?(?:DEFINER\s*=\s*(?:`[^`]+`@`[^`]+`|\S+)\s+)?(?:SQL\s+SECURITY\s+\S+\s+)?VIEW\s+(?:`${Regex.escape(sourceDatabase)}`\.)?`${Regex.escape(viewName)}`""",
        )
    require(createPrefix.containsMatchIn(createViewSql)) {
        "Unsupported CREATE VIEW statement for '$viewName'"
    }
    return createViewSql
        .replaceFirst(
            createPrefix,
            "CREATE OR REPLACE VIEW ${quoteIdentifier(targetDatabase)}.${quoteIdentifier(viewName)}",
        ).replace(
            Regex("""`${Regex.escape(sourceDatabase)}`\."""),
            "${quoteIdentifier(targetDatabase)}.",
        )
}

private fun Connection.databaseObjects(database: String): List<DatabaseObject> =
    prepareStatement(
        """
        SELECT table_name, table_type
        FROM information_schema.tables
        WHERE table_schema = ?
          AND table_type IN ('BASE TABLE', 'SEQUENCE')
        ORDER BY table_name
        """.trimIndent(),
    ).use { statement ->
        statement.setString(1, database)
        statement.executeQuery().use { result ->
            buildList {
                while (result.next()) {
                    add(
                        DatabaseObject(
                            name = result.getString("table_name"),
                            type =
                                when (result.getString("table_type")) {
                                    "SEQUENCE" -> DatabaseObjectType.SEQUENCE
                                    else -> DatabaseObjectType.TABLE
                                },
                        ),
                    )
                }
            }
        }
    }

private fun List<DatabaseView>.dependencyOrdered(): List<DatabaseView> {
    val orderedNames = orderedViewNames(associate { it.name to it.definition })
    val viewsByName = associateBy { it.name }
    return orderedNames.map(viewsByName::getValue)
}

internal fun orderedViewNames(viewDefinitions: Map<String, String>): List<String> {
    val dependenciesByName =
        viewDefinitions.mapValues { (viewName, definition) ->
            viewDefinitions.keys
                .filter { dependency -> dependency != viewName && definition.containsViewReference(dependency) }
                .toSet()
        }
    val ordered = mutableListOf<String>()
    val remaining = viewDefinitions.keys.toMutableSet()

    while (remaining.isNotEmpty()) {
        val ready = remaining.filter { name -> dependenciesByName.getValue(name).none(remaining::contains) }
        if (ready.isEmpty()) {
            return viewDefinitions.keys.sorted()
        }
        ready.sorted().forEach { name ->
            ordered += name
            remaining -= name
        }
    }

    return ordered
}

private fun String.containsViewReference(viewName: String): Boolean =
    Regex("""(?i)(?:^|[^A-Za-z0-9_])`?${Regex.escape(viewName)}`?(?:$|[^A-Za-z0-9_])""").containsMatchIn(this)

private fun Connection.views(database: String): List<DatabaseView> =
    prepareStatement(
        """
        SELECT table_name, view_definition
        FROM information_schema.views
        WHERE table_schema = ?
        ORDER BY table_name
        """.trimIndent(),
    ).use { statement ->
        statement.setString(1, database)
        statement.executeQuery().use { result ->
            buildList {
                while (result.next()) {
                    add(
                        DatabaseView(
                            name = result.getString("table_name"),
                            definition = result.getString("view_definition"),
                        ),
                    )
                }
            }
        }
    }

private fun Connection.showCreateTable(
    database: String,
    tableName: String,
): String =
    createStatement().use { statement ->
        statement.executeQuery("SHOW CREATE TABLE ${quoteIdentifier(database)}.${quoteIdentifier(tableName)}").use { result ->
            result.next()
            result.getString(2)
        }
    }

private fun Connection.showCreateSequence(
    database: String,
    sequenceName: String,
): String =
    createStatement().use { statement ->
        statement.executeQuery("SHOW CREATE SEQUENCE ${quoteIdentifier(database)}.${quoteIdentifier(sequenceName)}").use { result ->
            result.next()
            result.getString(2)
        }
    }

private fun Connection.showCreateView(
    database: String,
    viewName: String,
): String =
    createStatement().use { statement ->
        statement.executeQuery("SHOW CREATE VIEW ${quoteIdentifier(database)}.${quoteIdentifier(viewName)}").use { result ->
            result.next()
            result.getString(2)
        }
    }

internal fun String.qualifyCreateTableOrSequence(
    database: String,
    objectName: String,
): String =
    replaceFirst(
        Regex("""(?i)^CREATE\s+((?:OR\s+REPLACE\s+)?(?:TABLE|SEQUENCE))\s+(?:`[^`]+`\.)?`${Regex.escape(objectName)}`"""),
        "CREATE $1 ${qualifiedIdentifier(database, objectName)}",
    )

private fun List<DatabaseObject>.sequences(): List<String> =
    filter { it.type == DatabaseObjectType.SEQUENCE }.map { it.name }

private fun Connection.executeSql(sql: String) {
    createStatement().use { statement -> statement.execute(sql) }
}

private fun qualifiedIdentifier(
    database: String,
    value: String,
): String = "${quoteIdentifier(database)}.${quoteIdentifier(value)}"

internal fun quoteIdentifier(value: String): String = "`${value.replace("`", "``")}`"
