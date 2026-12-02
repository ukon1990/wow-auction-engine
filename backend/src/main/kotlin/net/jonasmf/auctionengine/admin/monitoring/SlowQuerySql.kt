package net.jonasmf.auctionengine.admin.monitoring

import net.ttddyy.dsproxy.proxy.ParameterSetOperation

private const val MAX_FULL_SQL_LENGTH = 10_000
private const val MAX_VALUE_LENGTH = 200
private val readStatement = Regex("^\\s*(select|with)\\b", RegexOption.IGNORE_CASE)

/** Requests that act for a signed-in user; their values may identify that user, so they are never kept. */
private val USER_ROUTE_MARKERS = listOf("/profile", "/auth")

/**
 * Whether the real values of a slow statement may be kept so an admin can explain it: only reads (`SELECT`/`WITH`,
 * the statements that can be explained) and never for user-specific requests.
 */
fun keepsFullSql(
    sql: String,
    routePattern: String?,
): Boolean = readStatement.containsMatchIn(sql) && USER_ROUTE_MARKERS.none { routePattern?.contains(it) == true }

/**
 * Puts the bound values back in place of the `?` placeholders (outside string literals). Long values are cut to
 * 200 characters and the result to 10 000, which is enough to explain the plan.
 */
fun inlineParameters(
    sql: String,
    parameters: List<ParameterSetOperation>,
): String {
    val values =
        parameters
            .filterNot(ParameterSetOperation::isRegisterOutParameterOperation)
            .mapNotNull { operation ->
                val args = operation.args ?: return@mapNotNull null
                val index = args.getOrNull(0) as? Int ?: return@mapNotNull null
                val value = if (ParameterSetOperation.isSetNullParameterOperation(operation)) null else args.getOrNull(1)
                index to sqlLiteral(value)
            }.toMap()
    val result = StringBuilder(sql.length + values.size * 8)
    var inString = false
    var next = 1
    for (char in sql) {
        when {
            char == '\'' -> {
                inString = !inString
                result.append(char)
            }

            char == '?' && !inString -> result.append(values[next++] ?: "?")

            else -> result.append(char)
        }
    }
    return result.toString().take(MAX_FULL_SQL_LENGTH)
}

private fun sqlLiteral(value: Any?): String =
    when (value) {
        null -> "NULL"
        is Number -> value.toString()
        is Boolean -> if (value) "TRUE" else "FALSE"
        is ByteArray -> "NULL /* binary */"
        else -> "'" + value.toString().take(MAX_VALUE_LENGTH).replace("'", "''") + "'"
    }
