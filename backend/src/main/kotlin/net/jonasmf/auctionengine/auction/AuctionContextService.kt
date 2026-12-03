package net.jonasmf.auctionengine.auction

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Locale
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.generated.model.AuctionMarketFilter
import net.jonasmf.auctionengine.generated.model.AuctionMarketFilterOption
import net.jonasmf.auctionengine.realm.repository.RealmCatalogJdbcRepository
import net.jonasmf.auctionengine.auction.defaultAuctionHouseZone
import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

data class AuctionSnapshot(
    val connectedRealmId: Int,
    val date: LocalDate,
    val hour: Int,
    val timestamp: OffsetDateTime,
)

/** One house of a WoW Forever ruleset; its commodity side is `-connectedRealmId`. */
data class FactionHouse(
    val faction: ForeverHouses.Faction,
    val slug: String,
    val connectedRealmId: Int,
    val selected: Boolean,
)

data class AuctionContext(
    val region: Region,
    val gameVersion: GameVersion,
    val locale: Locale,
    val localeColumnSuffix: String,
    val selectedRealmTimezone: String,
    val selectedSnapshot: AuctionSnapshot,
    val commoditySnapshot: AuctionSnapshot,
    val selectedAuctionHouseLastModified: Instant,
    val commodityAuctionHouseLastModified: Instant,
    /** All houses of the selected WoW Forever ruleset, the selected one included; empty for other versions. */
    val factionHouses: List<FactionHouse> = emptyList(),
) {
    /** TSM metrics are retail-only; a null region matches no `tsm_region_metric` row, leaving our own estimate. */
    val tsmRegion: String? get() = region.name.takeIf { gameVersion == GameVersion.RETAIL }

    /** Contributed sales (own and community sale rates) exist for retail and Forever; MoP Classic has none. */
    val hasContributedSales: Boolean get() = gameVersion != GameVersion.CLASSIC

    /** Destroy values (salvage yields) exist for retail and Forever; MoP Classic has no salvage data. */
    val hasDestroyValues: Boolean get() = gameVersion != GameVersion.CLASSIC
}

/** Drops filters the realm's game version has no data for: option lists that came back empty. */
fun List<AuctionMarketFilter>.withOptions(): List<AuctionMarketFilter> =
    filter { it.type != AuctionMarketFilter.Type.MULTI_SELECT || !it.options.isNullOrEmpty() }

/** The `destroy` filter of the market and crafting searches; none for MoP Classic, which has no salvage data. */
fun AuctionContext.destroyFilters(): List<AuctionMarketFilter> =
    listOfNotNull(
        AuctionMarketFilter(
            id = "destroy",
            label = "Destroy",
            type = AuctionMarketFilter.Type.SELECT,
            options =
                listOf(
                    AuctionMarketFilterOption(id = "destroyable", label = "Can be destroyed"),
                    AuctionMarketFilterOption(id = "profitable", label = "Profitable to destroy"),
                ),
        ).takeIf { hasDestroyValues },
    )

@Service
class AuctionContextService(
    private val realmCatalogJdbcRepository: RealmCatalogJdbcRepository,
) {
    private val log = LoggerFactory.getLogger(AuctionContextService::class.java)

    fun resolve(
        regionCode: String,
        realmSlug: String,
        localeOverride: String?,
    ): AuctionContext {
        val region =
            runCatching { Region.fromString(regionCode) }
                // ProblemDetail sends the reason to the client: use a fixed text, not the exception message.
                .getOrElse { throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported region: $regionCode", it) }
        val detail =
            realmCatalogJdbcRepository.findRealmDetailRow(region, realmSlug)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Realm not found: $regionCode/$realmSlug")

        val realmLocale =
            Locale.getAllValues()[detail.locale]
                ?: run {
                    // ProblemDetail sends the reason to the client, so keep the stored value in the log only.
                    log.error("Unknown realm locale string {} for {}/{}", detail.locale, regionCode, realmSlug)
                    throw ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Realm configuration error")
                }
        val locale = localeOverride?.takeIf { it.isNotBlank() }?.let(::parseLocale) ?: realmLocale

        val selectedLastModified =
            detail.lastModified
                ?: throw ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Auction house for connected realm ${detail.connectedRealmId} has no last modified timestamp",
                )
        val commodityLastModified =
            detail.commodityLastModified
                ?: throw ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Commodity auction house for $regionCode has no last modified timestamp",
                )

        return AuctionContext(
            region = region,
            gameVersion = GameVersion.fromId(detail.gameVersionId),
            locale = locale,
            localeColumnSuffix = locale.columnSuffix,
            selectedRealmTimezone = detail.timezone,
            selectedSnapshot =
                snapshotFrom(
                    lastModified = selectedLastModified,
                    connectedRealmId = detail.connectedRealmId,
                    preferredTimezone = detail.timezone,
                ),
            commoditySnapshot =
                snapshotFrom(
                    lastModified = commodityLastModified,
                    connectedRealmId = detail.commodityConnectedRealmId,
                    preferredTimezone = null,
                ),
            selectedAuctionHouseLastModified = selectedLastModified,
            commodityAuctionHouseLastModified = commodityLastModified,
            factionHouses = factionHouses(detail.connectedRealmId),
        )
    }

    private fun factionHouses(selectedId: Int): List<FactionHouse> {
        val houses = ForeverHouses.rulesetHouses(selectedId)
        if (houses.isEmpty()) return emptyList()
        val slugsById = realmCatalogJdbcRepository.findRealmCatalogRows().associate { it.connectedRealmId to it.slug }
        return houses.mapNotNull { (house, id) ->
            val slug = slugsById[id] ?: return@mapNotNull null
            FactionHouse(house.faction, slug, id, id == selectedId)
        }
    }

    private fun snapshotFrom(
        lastModified: Instant,
        connectedRealmId: Int,
        preferredTimezone: String?,
    ): AuctionSnapshot {
        val zone = preferredTimezone?.toZoneIdOrNull() ?: defaultAuctionHouseZone
        val local = lastModified.atZone(zone)
        return AuctionSnapshot(
            connectedRealmId = connectedRealmId,
            date = local.toLocalDate(),
            hour = local.hour,
            timestamp = local.toOffsetDateTime(),
        )
    }

    private fun String.toZoneIdOrNull(): ZoneId? = runCatching { ZoneId.of(this) }.getOrNull()

    private val Locale.columnSuffix: String
        get() = value.lowercase()
}

/** A locale such as `de_DE` or `deDE`; anything else answers 400. */
fun parseLocale(value: String): Locale =
    runCatching { Locale.getAllValues().getValue(value) }
        .recoverCatching { Locale.fromCompactString(value) }
        .getOrElse { throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported locale", it) }
