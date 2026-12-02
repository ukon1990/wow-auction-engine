package net.jonasmf.auctionengine.admin

import net.jonasmf.auctionengine.constant.GameVersion
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException

/**
 * The admin expansion screen covers the retail catalogue only (`GameVersion.RETAIL`, id 1). Use as
 * `alias.$RETAIL_ONLY`; `const` so it also works inside `@Query` annotations.
 */
const val RETAIL_ONLY = "game_version_id = 1"

/** Resolves the admin `gameVersion` query parameter (items, recipes, auction houses); an unknown code is a 400. */
fun adminGameVersion(code: String): GameVersion =
    GameVersion.fromCode(code) ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown gameVersion: $code")
