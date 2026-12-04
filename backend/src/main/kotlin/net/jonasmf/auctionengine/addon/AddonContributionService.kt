package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.auction.snapshot.CommodityRealms
import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.generated.model.AddonContributionSection
import net.jonasmf.auctionengine.generated.model.AddonContributionSectionScans
import net.jonasmf.auctionengine.generated.model.AddonContributionSectionScansRowsInner
import net.jonasmf.auctionengine.generated.model.AddonContributor
import net.jonasmf.auctionengine.generated.model.AddonImport
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import java.time.Duration
import java.time.Instant

/** Scans older than this are not stored; crafting costs read only the last 3 days. */
private val SCAN_KEPT = Duration.ofDays(14)

/** Mob rows over all dungeon runs of one upload, as many as loot sources. */
private const val MAX_DUNGEON_NPCS = 200_000

/** Mobs of one NPC met or looted per dungeon run at most; a row without runs has none. */
private const val MAX_MOBS_PER_RUN = 500L

/** The shared part of an upload: storing it, withdrawing it and the admin's contributor list and block. */
@Service
class AddonContributionService(
    private val importRepository: AddonImportRepository,
    private val repository: AddonContributionRepository,
    private val saleStats: SaleStatsService,
) {
    private val log = LoggerFactory.getLogger(AddonContributionService::class.java)

    @Transactional
    fun store(
        subject: String,
        importId: Long,
        section: AddonContributionSection,
    ) {
        val import = importRepository.find(subject, importId) ?: notFound()
        if (importRepository.hasBlockedCollector(subject)) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "This account is blocked from contributing")
        }
        if (import.status != AddonImport.Status.UPLOADING) {
            throw ResponseStatusException(HttpStatus.CONFLICT, "Import is not uploading")
        }
        if (!import.contribute) badRequest("The import does not contribute")
        if (section.dungeons.orEmpty().sumOf { it.npcs.size } > MAX_DUNGEON_NPCS) badRequest("Too many dungeon mobs")
        if (section.dungeons.orEmpty().any { run -> run.npcs.any { maxOf(it.seen, it.looted) > run.runs * MAX_MOBS_PER_RUN } }) {
            badRequest("More dungeon mobs than runs allow")
        }
        val collectorId = repository.collectorId(importId) ?: badRequest("The import does not contribute")
        val gameVersion = requireNotNull(GameVersion.fromCode(import.gameVersion.value))
        val scanRows = scanRows(Region.fromString(import.region), gameVersion, section.scans)
        val counts = repository.store(importId, collectorId, gameVersion.id, section, scanRows)
        log.info("Stored contribution of addon import {} {}", importId, counts)
    }

    /**
     * Recent scans as `house_id, item_id, price, quantity, seen_at`: a realm row goes to the connected realm of the
     * Blizzard realm (unknown realms are skipped), a commodity row to the region's commodity house. Forever rows go to
     * the house of their foreverAuctionHouseId (unknown ids are skipped), else to the house named by foreverHouse, and
     * are skipped without either.
     */
    private fun scanRows(
        region: Region,
        gameVersion: GameVersion,
        scans: AddonContributionSectionScans?,
    ): List<List<Any?>> {
        val since = Instant.now().minus(SCAN_KEPT).epochSecond
        val rows = scans?.rows.orEmpty().filter { it.seenAt >= since && notInFuture(it.seenAt) }
        if (rows.isEmpty()) return emptyList()
        val houseIdOf: (AddonContributionSectionScansRowsInner) -> Int?
        if (gameVersion == GameVersion.FOREVER) {
            val regionDbId = -CommodityRealms.idFor(region)
            val chosen = scans?.foreverHouse?.let { ForeverHouses.bySlugs(it.substringBeforeLast('-'), it.substringAfterLast('-')) }
            houseIdOf = { row ->
                val house = row.foreverAuctionHouseId?.let(ForeverHouses::byAhId) ?: chosen.takeIf { row.foreverAuctionHouseId == null }
                house?.let {
                    if (row.realmId == null) ForeverHouses.commodityId(regionDbId, it.ahId) else ForeverHouses.connectedId(regionDbId, it.ahId)
                }
            }
        } else {
            val commodityId = CommodityRealms.idFor(region, gameVersion)
            val realms = repository.connectedRealms(rows.mapNotNullTo(HashSet()) { it.realmId }, gameVersion.id)
            houseIdOf = { row -> if (row.realmId == null) commodityId else realms[row.realmId] }
        }
        return rows.mapNotNull { row ->
            houseIdOf(row)?.let { listOf(it, row.itemId, row.price, row.quantity, row.seenAt) }
        }
    }

    @Transactional
    fun withdraw(subject: String) {
        saleStats.refreshingOwner(subject) { repository.deleteRows(subject) }
        log.info("Withdrew addon contributions")
    }

    fun contributors(): List<AddonContributor> = repository.contributors()

    /** Blocks the contributor's account: all its collectors, and removes all their rows. */
    @Transactional
    fun block(collectorId: Long) {
        val owner =
            repository.collectorOwner(collectorId)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Contributor not found")
        repository.blockOwner(owner)
        saleStats.refreshingOwner(owner) { repository.deleteRows(owner) }
        log.info("Blocked addon contributor {}", collectorId)
    }
}
