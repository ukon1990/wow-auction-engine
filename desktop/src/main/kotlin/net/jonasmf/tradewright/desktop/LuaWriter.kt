package net.jonasmf.tradewright.desktop

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

private val luaKeywords =
    setOf(
        "and", "break", "do", "else", "elseif", "end", "false", "for", "function", "goto", "if", "in",
        "local", "nil", "not", "or", "repeat", "return", "then", "true", "until", "while",
    )
private val luaName = Regex("[A-Za-z_][A-Za-z0-9_]*")
private val integerKey = Regex("-?(0|[1-9][0-9]{0,14})")

/** Entries per filling function of a chunked table; keeps every function far below Lua 5.1's constant limit. */
const val LUA_CHUNK_SIZE = 500

/**
 * Writes JSON as a Lua value: objects become tables, arrays lists, null `nil` (object entries holding null are left
 * out). Keys that are Lua names stay bare, canonical integers become numeric keys (`[123]`, the addon's item and
 * character tables are keyed by numbers), everything else `["key"]`. Non-string primitives must be booleans or
 * finite numbers (re-rendered, never copied), anything else fails with 400.
 */
fun writeLua(
    value: JsonElement,
    out: Appendable,
) = LuaTableWriter(out, Int.MAX_VALUE).write(value, "")

fun toLua(value: JsonElement): String = buildString { writeLua(value, this) }

/**
 * Writes `do local d = {…}` then fills every container of more than [LUA_CHUNK_SIZE] entries in
 * `;(function(t) … end)(<path>)` pieces of at most that many entries, then runs [body] (which refers to `d`) and
 * `end`. One table expression of a big payload would exceed Lua 5.1's 262,143 constants per function.
 */
fun writeChunkedLua(
    value: JsonElement,
    out: Appendable,
    body: String,
) {
    val writer = LuaTableWriter(out, LUA_CHUNK_SIZE)
    out.append("do local d = ")
    writer.write(value, "d")
    out.append('\n')
    while (writer.deferred.isNotEmpty()) {
        val (path, container) = writer.deferred.removeFirst()
        val entries: List<Pair<String, JsonElement>> =
            when (container) {
                is JsonArray -> container.mapIndexed { index, item -> "[${index + 1}]" to item }
                is JsonObject -> container.filterValues { it !is JsonNull }.map { (key, item) -> luaIndex(key) to item }
                else -> emptyList()
            }
        entries.chunked(LUA_CHUNK_SIZE).forEach { chunk ->
            out.append(";(function(t)\n")
            chunk.forEach { (index, item) ->
                out.append("t").append(index).append('=')
                writer.write(item, path + index)
                out.append('\n')
            }
            out.append("end)(").append(path).append(")\n")
        }
    }
    out.append(body).append("\nend\n")
}

/** Writes values inline; containers above [limit] entries are written as `{}` and queued in [deferred]. */
private class LuaTableWriter(
    private val out: Appendable,
    private val limit: Int,
) {
    val deferred = ArrayDeque<Pair<String, JsonElement>>()

    fun write(
        value: JsonElement,
        path: String,
    ) {
        when (value) {
            is JsonNull -> out.append("nil")
            is JsonPrimitive -> writePrimitive(value)
            is JsonArray ->
                if (value.size > limit) {
                    defer(path, value)
                } else {
                    out.append('{')
                    value.forEachIndexed { index, item ->
                        if (index > 0) out.append(',')
                        write(item, "$path[${index + 1}]")
                    }
                    out.append('}')
                }
            is JsonObject -> if (value.size > limit) defer(path, value) else writeTable(value, path)
        }
    }

    private fun defer(
        path: String,
        value: JsonElement,
    ) {
        deferred += path to value
        out.append("{}")
    }

    private fun writeTable(
        value: JsonObject,
        path: String,
    ) {
        out.append('{')
        var first = true
        for ((key, item) in value) {
            if (item is JsonNull) continue
            if (!first) out.append(',')
            first = false
            writeLuaKey(key, out)
            out.append('=')
            write(item, path + luaIndex(key))
        }
        out.append('}')
    }

    private fun writePrimitive(value: JsonPrimitive) {
        if (value.isString) {
            writeLuaString(value.content, out)
            return
        }
        // kotlinx accepts unquoted tokens as literals, so the text is never copied, only re-rendered.
        val literal =
            value.booleanOrNull?.toString()
                ?: value.longOrNull?.toString()
                ?: value.doubleOrNull?.takeIf { it.isFinite() }?.toString()
                ?: throw BridgeException(400, "Unsupported value in payload")
        out.append(literal)
    }
}

private fun writeLuaKey(
    key: String,
    out: Appendable,
) {
    when {
        luaName.matches(key) && key !in luaKeywords -> out.append(key)
        integerKey.matches(key) -> out.append('[').append(key).append(']')
        else -> {
            out.append('[')
            writeLuaString(key, out)
            out.append(']')
        }
    }
}

/** The key as an index expression: `.name`, `[123]` or `["key"]`. */
private fun luaIndex(key: String): String =
    buildString {
        if (luaName.matches(key) && key !in luaKeywords) append('.').append(key) else writeLuaKey(key, this)
    }

fun writeLuaString(
    value: String,
    out: Appendable,
) {
    out.append('"')
    for (char in value) {
        when {
            char == '"' -> out.append("\\\"")
            char == '\\' -> out.append("\\\\")
            char == '\n' -> out.append("\\n")
            char == '\r' -> out.append("\\r")
            // Three digits so a following digit is not read as part of the escape.
            char < ' ' || char == '\u007F' -> out.append("\\").append(char.code.toString().padStart(3, '0'))
            else -> out.append(char)
        }
    }
    out.append('"')
}
