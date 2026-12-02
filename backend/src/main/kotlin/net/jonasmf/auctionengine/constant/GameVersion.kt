package net.jonasmf.auctionengine.constant

import net.jonasmf.auctionengine.dbo.rds.localeSourceKey

/** Game flavour a realm or catalogue row belongs to; [id] matches the `game_version` table. */
enum class GameVersion(
    val id: Int,
    val code: String,
) {
    RETAIL(1, "retail"),
    FOREVER(2, "forever"),
    ;

    /** Locale source key; retail keeps its historical keys, other versions are prefixed with [code]. */
    fun localeKey(vararg parts: Any): String =
        localeSourceKey(*parts).let { if (this == RETAIL) it else "$code:$it" }

    companion object {
        fun fromId(id: Int): GameVersion = entries.firstOrNull { it.id == id } ?: error("Unknown game version id: $id")

        fun fromCode(code: String): GameVersion? = entries.firstOrNull { it.code == code }
    }
}
