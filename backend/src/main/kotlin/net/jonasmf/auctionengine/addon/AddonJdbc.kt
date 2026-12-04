package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.config.JsonMappers
import net.jonasmf.auctionengine.repository.JdbcBatchSupport
import org.springframework.jdbc.core.JdbcTemplate

/** Import statuses whose private data is shown: the newest upload and the ones it replaced. */
internal const val READABLE_IMPORT = "status IN ('complete', 'replaced')"

/** Ids of the owner's imports whose private data is shown: bind the owner subject. */
internal const val OWN_READABLE_IMPORT_IDS = "SELECT id FROM addon_import WHERE owner_subject = ? AND $READABLE_IMPORT"

/**
 * Chunked multi-row INSERT into `table (columns)`. Conflicting rows are ignored, or updated with the
 * [onDuplicate] assignments. Returns the affected row count.
 */
internal fun JdbcTemplate.insertRows(
    table: String,
    rows: List<List<Any?>>,
    onDuplicate: String? = null,
): Int {
    val columns = rows.firstOrNull()?.size ?: return 0
    val insert = if (onDuplicate == null) "INSERT IGNORE" else "INSERT"
    val suffix = onDuplicate?.let { " ON DUPLICATE KEY UPDATE $it" }.orEmpty()
    return rows.chunked(JdbcBatchSupport.maxRowsPerStatement(columns)).sumOf { chunk ->
        val values = JdbcBatchSupport.rowPlaceholders(chunk.size, columns)
        update("$insert INTO $table VALUES $values$suffix", *chunk.flatten().toTypedArray())
    }
}

/** Numbers identical entries (same [key]) 0, 1, 2…, so real repeats are kept and a re-upload matches the same rows. */
internal fun <T> List<T>.withSeq(key: (T) -> Any?): List<Pair<T, Int>> =
    groupBy(key).values.flatMap { identical -> identical.mapIndexed { seq, it -> it to seq } }

internal fun JdbcTemplate.mergeImportCounts(
    importId: Long,
    counts: Map<String, Int>,
) {
    update(
        "UPDATE addon_import SET counts = JSON_MERGE_PATCH(counts, ?) WHERE id = ?",
        JsonMappers.storage.writeValueAsString(counts),
        importId,
    )
}
