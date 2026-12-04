package net.jonasmf.auctionengine.config

import java.sql.Connection

/**
 * Columns present in both schemas, in target order. An existing branch schema can be migrated ahead of its
 * template (a new column), so backfills into it must not rely on `SELECT *`. Generated columns are left out: MariaDB
 * rejects values for them.
 */
internal fun Connection.sharedColumns(
    sourceDatabase: String,
    targetDatabase: String,
    tableName: String,
): List<String> =
    prepareStatement(
        """
        SELECT target_column.COLUMN_NAME
        FROM information_schema.COLUMNS target_column
            INNER JOIN information_schema.COLUMNS source_column
                ON source_column.TABLE_SCHEMA = ?
                AND source_column.TABLE_NAME = target_column.TABLE_NAME
                AND source_column.COLUMN_NAME = target_column.COLUMN_NAME
        WHERE target_column.TABLE_SCHEMA = ? AND target_column.TABLE_NAME = ?
            AND target_column.EXTRA NOT LIKE '%GENERATED%'
        ORDER BY target_column.ORDINAL_POSITION
        """.trimIndent(),
    ).use { statement ->
        statement.setString(1, sourceDatabase)
        statement.setString(2, targetDatabase)
        statement.setString(3, tableName)
        statement.executeQuery().use { rows ->
            buildList { while (rows.next()) add(rows.getString(1)) }
        }
    }

internal fun insertColumnList(columns: List<String>?): String =
    columns?.joinToString(prefix = " (", postfix = ")") { quoteIdentifier(it) } ?: ""

internal fun selectColumnList(
    alias: String,
    columns: List<String>?,
): String = columns?.joinToString { "$alias.${quoteIdentifier(it)}" } ?: "$alias.*"
