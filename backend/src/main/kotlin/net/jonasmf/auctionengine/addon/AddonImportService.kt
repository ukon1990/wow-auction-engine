package net.jonasmf.auctionengine.addon

import net.jonasmf.auctionengine.auction.snapshot.CommodityRealms
import net.jonasmf.auctionengine.auction.snapshot.ForeverHouses
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.gamedata.map.MapPictureService
import net.jonasmf.auctionengine.generated.model.AddonImport
import net.jonasmf.auctionengine.generated.model.AddonImportRequest
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.web.ErrorResponseException
import org.springframework.web.server.ResponseStatusException
import java.security.MessageDigest
import java.util.UUID

@Service
class AddonImportService(
    private val repository: AddonImportRepository,
    private val contributions: AddonContributionRepository,
    private val mapPictures: MapPictureService,
    private val saleStats: SaleStatsService,
) {
    private val log = LoggerFactory.getLogger(AddonImportService::class.java)

    fun list(subject: String): List<AddonImport> = repository.list(subject)

    /**
     * A collectorID already owned by another account is refused, so one account cannot borrow or block another's
     * collector. An account that owns a blocked collector cannot contribute at all, whatever collectorID it sends.
     */
    @Transactional
    fun create(
        subject: String,
        request: AddonImportRequest,
    ): AddonImport {
        val gameVersion = requireNotNull(GameVersion.fromCode(request.gameVersion.value))
        validate(request, gameVersion)
        if (request.contribute && repository.hasBlockedCollector(subject)) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "This account is blocked from contributing")
        }
        val collector =
            request.collectorId
                ?.takeIf { request.contribute }
                ?.let { repository.findOrCreateCollector(subject, sha256(it)) }
                ?.also { if (it.ownerSubject != subject) badRequest(FOREIGN_COLLECTOR) }
        val id = repository.create(subject, gameVersion.id, request, collector?.id)
        if (request.personal) {
            val regionDbId = -CommodityRealms.idFor(Region.fromString(request.region.value))
            val rows =
                request.characters.map {
                    val house = it.foreverRuleset?.let { ruleset -> ForeverHouses.bySlugs(ruleset.value, it.faction.value) }
                    val houseId = house?.let { found -> ForeverHouses.connectedId(regionDbId, found.ahId) }
                    AddonCharacterRow(it.name, it.realm, it.realm.replace(" ", "").replace("'", ""), it.faction.value, houseId, it.professions.orEmpty())
                }
            repository.insertCharacters(id, subject, gameVersion.id, request.region.value, regionDbId, rows)
        }
        log.info("Created addon import {} for {} (personal={}, contribute={})", id, gameVersion.code, request.personal, request.contribute)
        return requireNotNull(repository.find(subject, id))
    }

    @Transactional
    fun complete(
        subject: String,
        id: Long,
    ): AddonImport {
        val uploading = repository.find(subject, id) ?: notFound()
        val gameVersion = requireNotNull(GameVersion.fromCode(uploading.gameVersion.value))
        if (uploading.personal && uploading.status == AddonImport.Status.UPLOADING) checkSyncBaseline(subject, gameVersion.id, id)
        if (!repository.complete(subject, id)) throw ResponseStatusException(HttpStatus.CONFLICT, "Import is not uploading")
        val import = requireNotNull(repository.find(subject, id))
        repository.replaceOlderPersonalImports(subject, gameVersion.id)
        // Ledger and salvage history follow the newest complete import; an abandoned upload never touches it.
        if (import.personal) repository.newestReadablePersonalImport(subject, gameVersion.id)?.let { repository.moveEvents(subject, gameVersion.id, it) }
        // Shared rows belong to the newest complete contributing import, so a failed upload never removes them.
        if (import.contribute) {
            contributions.moveRows(subject, gameVersion.id, id)
            saleStats.refreshingOwner(subject) {} // community sale stats of the items it sold
            // Pictures of the maps it added places to, built in the background once its rows are visible.
            TransactionSynchronizationManager.registerSynchronization(
                object : TransactionSynchronization {
                    override fun afterCommit() = mapPictures.prewarm(gameVersion, id)
                },
            )
        }
        log.info("Completed addon import {} for {}", id, gameVersion.code)
        return requireNotNull(repository.find(subject, id))
    }

    /** A client that synced with another newest personal import than the current one would overwrite newer data. */
    private fun checkSyncBaseline(
        subject: String,
        gameVersionId: Int,
        id: Long,
    ) {
        val state = repository.lockForComplete(subject, gameVersionId, id)
        val expected = state.expectedImportId ?: return
        val current = state.newestCompletePersonalImportId
        if (current == expected.takeIf { it > 0 }) return
        log.info("Sync conflict completing addon import {}: expected {}, newest {}", id, expected, current)
        val problem =
            ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Another device synced newer data").apply {
                title = "Sync conflict"
                setProperty("code", "sync-conflict")
                setProperty("currentImportId", current)
            }
        throw ErrorResponseException(HttpStatus.CONFLICT, problem, null)
    }

    /**
     * Deletes the import's private data; a readable personal import first hands its ledger and salvage events to the
     * newest other one. A finished contributing import stays, unlinked, as the owner of what it contributed; an
     * unfinished upload goes with what it added (its sales never reached the community statistics).
     */
    @Transactional
    fun delete(
        subject: String,
        id: Long,
    ) {
        val import = repository.find(subject, id) ?: notFound()
        val gameVersionId = requireNotNull(GameVersion.fromCode(import.gameVersion.value)).id
        if (import.personal && import.status != AddonImport.Status.UPLOADING) {
            repository
                .newestReadablePersonalImport(subject, gameVersionId, excludedId = id)
                ?.let { repository.moveEvents(subject, gameVersionId, it) }
        }
        repository.deletePrivateRows(subject, id)
        if (repository.detach(subject, anonymousOwner(), id) == 0) repository.delete(subject, id)
        log.info("Deleted addon import {}", id)
    }

    /**
     * Deletes all of [subject]'s private addon data for every game version: the private rows of every import, the
     * import history and the addon data settings. Contributed rows stay; their imports and collectors are unlinked
     * from the account under one random owner.
     */
    @Transactional
    fun deleteAll(subject: String) {
        val owner = anonymousOwner()
        repository.deletePrivateRows(subject)
        repository.detach(subject, owner)
        repository.delete(subject)
        contributions.unlinkCollectors(subject, owner)
        repository.deleteSettings(subject)
        log.info("Deleted all addon personal data")
    }

    private fun validate(
        request: AddonImportRequest,
        gameVersion: GameVersion,
    ) {
        if (!request.personal && !request.contribute) badRequest("Choose personal, contribute or both")
        if (request.characters.any { (it.foreverRuleset != null) != (gameVersion == GameVersion.FOREVER) }) {
            badRequest("Forever characters need a ruleset; other characters must not have one")
        }
    }
}

private const val FOREIGN_COLLECTOR = "This addon data is already contributed from another account"

/** Stands in for the account on rows that stay after their owner deleted their personal data. */
private fun anonymousOwner() = "anonymous:${UUID.randomUUID()}"

private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

internal fun badRequest(detail: String): Nothing = throw ResponseStatusException(HttpStatus.BAD_REQUEST, detail)

internal fun notFound(): Nothing = throw ResponseStatusException(HttpStatus.NOT_FOUND, "Import not found")
