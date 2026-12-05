package net.jonasmf.auctionengine.admin.item

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.generated.model.AdminItemDiscovery
import net.jonasmf.auctionengine.generated.model.AdminItemDiscoveryProgress
import net.jonasmf.auctionengine.generated.model.AdminItemDiscoveryRun
import net.jonasmf.auctionengine.generated.model.AdminItemDiscoveryRunVersionsInner
import net.jonasmf.auctionengine.generated.model.AdminItemDiscoverySourcesInner
import net.jonasmf.auctionengine.generated.model.AdminItemDiscoverySourcesInner.Source
import net.jonasmf.auctionengine.generated.model.AdminItemFetchFailure
import net.jonasmf.auctionengine.item.ItemDiscoveryProgress
import net.jonasmf.auctionengine.item.ItemDiscoveryRun
import net.jonasmf.auctionengine.item.ItemSchedule
import net.jonasmf.auctionengine.item.repository.ItemJdbcRepository
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.time.Clock
import java.time.LocalDate

// All of them in practice; the admin table filters, sorts and pages them in the browser.
private const val FAILURE_LIST_LIMIT = 10_000

@Service
class AdminItemDiscoveryService(
    private val itemJdbcRepository: ItemJdbcRepository,
    private val itemSchedule: ItemSchedule,
    private val progress: ItemDiscoveryProgress,
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    fun discovery(gameVersion: GameVersion): AdminItemDiscovery {
        val found = itemJdbcRepository.findMissingItemIds(LocalDate.now(clock).minusDays(1), gameVersion)
        val (pending, disabled) = itemJdbcRepository.countItemFetchFailures(gameVersion)
        return AdminItemDiscovery(
            gameVersion = gameVersion.code,
            candidates = found.candidateItemCount,
            existing = found.existingItemCount,
            missing = found.missingItemIds.size,
            sources =
                listOf(
                    Source.AUCTIONS to found.auctionSourceCount,
                    Source.CRAFTED to found.recipeCraftedSourceCount,
                    Source.REAGENTS to found.recipeReagentSourceCount,
                    Source.CONTRIBUTED to found.contributedSourceCount,
                ).map { (source, items) -> AdminItemDiscoverySourcesInner(source, items) },
            pendingFailures = pending,
            disabledFailures = disabled,
            failures =
                itemJdbcRepository.findRecentItemFetchFailures(gameVersion, FAILURE_LIST_LIMIT).map {
                    AdminItemFetchFailure(
                        itemId = it.itemId,
                        failureCount = it.failureCount,
                        lastFailedAt = it.lastFailedAt,
                        disabled = it.manualDisabled,
                        lastErrorStatus = it.lastErrorStatus,
                        lastErrorMessage = it.lastErrorMessage,
                        nextRetryAt = it.nextRetryAt,
                    )
                },
        )
    }

    fun progress(): AdminItemDiscoveryProgress = AdminItemDiscoveryProgress(progress.current?.toApi(), progress.last?.toApi())

    fun run(): AdminItemDiscoveryProgress {
        if (!itemSchedule.syncItems()) throw ResponseStatusException(HttpStatus.CONFLICT, "Item discovery is already queued or running")
        return progress()
    }

    fun retry(
        gameVersion: GameVersion,
        itemIds: List<Int>?,
    ) {
        if (itemIds == null) {
            itemJdbcRepository.clearDisabledItemFetchFailureStates(gameVersion)
        } else {
            itemJdbcRepository.clearItemFetchFailureStates(itemIds, gameVersion)
        }
    }
}

private fun ItemDiscoveryRun.toApi() =
    AdminItemDiscoveryRun(
        trigger = trigger,
        queuedAt = queuedAt,
        startedAt = startedAt,
        finishedAt = finishedAt,
        versions =
            versions.map {
                AdminItemDiscoveryRunVersionsInner(
                    gameVersion = it.gameVersion.code,
                    phase = AdminItemDiscoveryRunVersionsInner.Phase.forValue(it.phase.name.lowercase()),
                    total = it.total,
                    fetched = it.fetched,
                    failed = it.failed,
                )
            },
    )
