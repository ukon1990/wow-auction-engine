package net.jonasmf.auctionengine.addon.export

import net.jonasmf.auctionengine.config.WaeS3Properties
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.integration.aws.AmazonS3Service
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.time.Instant

/**
 * Writes the community file of each game version the addon supports (`addon-data/v1/<gameVersion>/community.lua.gz`,
 * every regional bucket) from the contributed sightings; run after the nightly contribution refresh
 * (`docs/addon-data-export.md`).
 */
@Service
class AddonCommunityExportService(
    private val repository: AddonCommunityExportRepository,
    private val s3: AmazonS3Service,
    private val s3Properties: WaeS3Properties,
) {
    private val log = LoggerFactory.getLogger(AddonCommunityExportService::class.java)

    fun exportAll() = GAME_VERSIONS.forEach(::export)

    /** Writes [gameVersion]'s file to every bucket whose copy differs; returns the buckets' regions written. */
    fun export(gameVersion: GameVersion): List<Region> {
        val store = repository.store(gameVersion)
        val body = body(store)
        val hash = AddonMarketExportService.sha256(body)
        val key = objectKey(gameVersion)
        val lua = "do\n$body\nTradewrightData.Load(\"community\", \"${gameVersion.code}\", ${Instant.now().epochSecond}, d)\nend\n"
        val written =
            Region.entries
                .distinctBy { s3Properties.bucketFor(it).name }
                .filter { region -> s3.objectMetadata(region, key)?.get(AddonMarketExportService.HASH_METADATA) != hash }
        if (written.isEmpty()) return written
        val gzip = AddonMarketExportService.gzip(lua.toByteArray())
        written.forEach { region ->
            s3.uploadBytes(
                region = region,
                key = key,
                bytes = gzip,
                contentType = "text/plain; charset=utf-8",
                contentEncoding = "gzip",
                cacheControl = "public, max-age=${AddonMarketExportService.MAX_AGE_SECONDS}",
                metadata = mapOf(AddonMarketExportService.HASH_METADATA to hash),
            )
        }
        log.info("Wrote addon community file {} ({} bytes gzip) to {} buckets", key, gzip.size, written.size)
        return written
    }

    companion object {
        val GAME_VERSIONS = listOf(GameVersion.RETAIL, GameVersion.FOREVER)

        /** Tables of counts per epoch; the file holds their sum under epoch 0, as shipped data does. */
        private val EPOCH_TABLES = setOf("tallies", "yields")

        /** Entries per Lua function: each function has its own constant table, so no limit is reached. */
        private const val ENTRIES_PER_FUNCTION = 500

        fun objectKey(gameVersion: GameVersion) = "${AddonMarketExportService.PREFIX}/${gameVersion.code}/community.lua.gz"

        /**
         * `local d = { <table> = {}, …, collected = {} }` and then the entries of each table, at most
         * [ENTRIES_PER_FUNCTION] per `;(function(t) t[k] = v … end)(d.<table>[…])` call.
         */
        fun body(store: Map<String, Map<*, *>>): String {
            val out = StringBuilder("local d = { ")
            store.keys.forEach { name -> out.append(name).append(if (name in EPOCH_TABLES) " = { [0] = {} }, " else " = {}, ") }
            out.append("collected = {} }\n")
            store.forEach { (name, table) ->
                val (target, entries) =
                    if (name in EPOCH_TABLES) "d.$name[0]" to (table[0L] as Map<*, *>) else "d.$name" to table
                entries.entries.chunked(ENTRIES_PER_FUNCTION).forEach { chunk ->
                    out.append(";(function(t)\n")
                    chunk.forEach { (key, value) -> out.append("t[").append(lua(key)).append("] = ").append(lua(value)).append('\n') }
                    out.append("end)(").append(target).append(")\n")
                }
            }
            return out.toString().trimEnd()
        }

        /** A Lua literal: maps as `{ [k] = v }`, lists as `{ a, b }`, strings quoted. */
        fun lua(value: Any?): String =
            when (value) {
                null -> "nil"
                is String -> quote(value)
                is Boolean, is Int, is Long -> value.toString()
                is BigDecimal -> value.stripTrailingZeros().toPlainString()
                is Number -> BigDecimal(value.toString()).stripTrailingZeros().toPlainString()
                is Map<*, *> -> if (value.isEmpty()) "{}" else value.entries.joinToString(", ", "{ ", " }") { (entryKey, entryValue) -> "${key(entryKey)} = ${lua(entryValue)}" }
                is List<*> -> if (value.isEmpty()) "{}" else value.joinToString(", ", "{ ", " }") { lua(it) }
                else -> error("No Lua literal for ${value::class.simpleName}")
            }

        private val IDENTIFIER = Regex("[A-Za-z_][A-Za-z0-9_]*")

        private val RESERVED =
            setOf(
                "and", "break", "do", "else", "elseif", "end", "false", "for", "function", "goto", "if", "in", "local",
                "nil", "not", "or", "repeat", "return", "then", "true", "until", "while",
            )

        private fun key(key: Any?) = if (key is String && IDENTIFIER.matches(key) && key !in RESERVED) key else "[${lua(key)}]"

        private fun quote(text: String): String =
            buildString {
                append('"')
                text.forEach { char ->
                    when {
                        char == '"' || char == '\\' -> append('\\').append(char)
                        char == '\n' -> append("\\n")
                        char < ' ' -> append("\\%03d".format(char.code))
                        else -> append(char)
                    }
                }
                append('"')
            }
    }
}
