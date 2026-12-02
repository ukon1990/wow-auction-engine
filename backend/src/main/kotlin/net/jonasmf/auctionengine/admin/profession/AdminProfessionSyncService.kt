package net.jonasmf.auctionengine.admin.profession

import net.jonasmf.auctionengine.admin.AdminJobOperations
import net.jonasmf.auctionengine.admin.AdminJobDomain
import net.jonasmf.auctionengine.generated.model.AdminJob
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.admin.AdminJobRepository
import net.jonasmf.auctionengine.profession.ProfessionRecipeSyncGuard
import net.jonasmf.auctionengine.profession.ProfessionRecipeSyncLock
import net.jonasmf.auctionengine.profession.ProfessionRecipeSyncResult
import net.jonasmf.auctionengine.profession.ProfessionRecipeSyncService
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor

@Service
class AdminProfessionSyncService(
    private val adminJobRepository: AdminJobRepository,
    private val professionRecipeSyncService: ProfessionRecipeSyncService,
    private val professionRecipeSyncGuard: ProfessionRecipeSyncGuard,
    @Qualifier("backgroundWorkExecutor")
    private val backgroundWorkExecutor: Executor,
) {
    private val log = LoggerFactory.getLogger(AdminProfessionSyncService::class.java)

    fun syncProfessionRecipes(requestedBy: String?): AdminJob {
        if (!professionRecipeSyncGuard.isLockHeld()) {
            adminJobRepository
                .findRunningJob(AdminJobDomain.PROFESSION, AdminJobOperations.SYNC_PROFESSIONS)
                ?.let { staleJob ->
                    adminJobRepository.failJob(staleJob.id, AdminJobOperations.STALE_PROFESSION_SYNC_MESSAGE)
                    log.warn(
                        "Marked stale profession/recipe sync job id={} as failed before starting a new sync",
                        staleJob.id,
                    )
                }
        }

        val syncLock = professionRecipeSyncGuard.tryAcquire()
        if (syncLock == null) {
            throw ResponseStatusException(HttpStatus.CONFLICT, "Profession/recipe sync is already running")
        }

        var job: AdminJob? = null
        try {
            job =
                adminJobRepository.createJob(
                    domain = AdminJobDomain.PROFESSION,
                    operation = AdminJobOperations.SYNC_PROFESSIONS,
                    requestedBy = requestedBy,
                )
            log.info("Accepted profession/recipe sync job id={} requestedBy={}", job.id, requestedBy)
            val mdcSnapshot = MDC.getCopyOfContextMap()
            CompletableFuture.runAsync({
                withJobMdc(mdcSnapshot, job.id) {
                    runSyncJob(job.id, syncLock)
                }
            }, backgroundWorkExecutor)
            return job
        } catch (error: Throwable) {
            job?.let { adminJobRepository.failJob(it.id, "Profession/recipe sync could not be started") }
            professionRecipeSyncGuard.release(syncLock)
            throw error
        }
    }

    fun runSyncJob(
        jobId: Long,
        syncLock: ProfessionRecipeSyncLock,
    ) {
        val startTime = System.currentTimeMillis()
        log.info("Starting profession/recipe sync job id={}", jobId)
        try {
            val result =
                professionRecipeSyncService.syncConfiguredStaticDataRegion(
                    gameVersion = GameVersion.RETAIL,
                    lockCheck = syncLock::ensureActive,
                    onProgress = { progress ->
                        adminJobRepository.updateJobProgress(jobId, progress.toSummaryMap())
                    },
                )
            syncLock.ensureActive()
            adminJobRepository.completeJob(jobId, result.toSummaryMap())
            log.info(
                "Completed profession/recipe sync job id={} in {}ms region={} professions={} tiers={} recipes={} failures={}",
                jobId,
                System.currentTimeMillis() - startTime,
                result.region,
                result.professionsFetched,
                result.skillTiersFetched,
                result.recipesFetched,
                result.recipeFailures,
            )
        } catch (error: Throwable) {
            log.error(
                "Failed profession/recipe sync job id={} in {}ms",
                jobId,
                System.currentTimeMillis() - startTime,
                error,
            )
            adminJobRepository.failJob(jobId, "Profession/recipe sync failed")
        } finally {
            professionRecipeSyncGuard.release(syncLock)
        }
    }
}

private fun <T> withJobMdc(
    mdc: Map<String, String>?,
    jobId: Long,
    block: () -> T,
): T {
    val previous = MDC.getCopyOfContextMap()
    try {
        if (mdc != null) {
            MDC.setContextMap(mdc)
        } else {
            MDC.clear()
        }
        MDC.put("adminJobId", jobId.toString())
        return block()
    } finally {
        if (previous != null) {
            MDC.setContextMap(previous)
        } else {
            MDC.clear()
        }
    }
}

private fun ProfessionRecipeSyncResult.toSummaryMap(): Map<String, Any> =
    mapOf(
        "region" to region.name,
        "durationMs" to durationMs,
        "professionsFetched" to professionsFetched,
        "professionsProcessed" to professionsFetched,
        "skillTiersFetched" to skillTiersFetched,
        "recipeReferencesDiscovered" to recipeReferencesDiscovered,
        "recipesFetched" to recipesFetched,
        "recipeFailures" to recipeFailures,
        "modifiedCraftingCategoriesFetched" to modifiedCraftingCategoriesFetched,
        "modifiedCraftingSlotsFetched" to modifiedCraftingSlotsFetched,
        "professionsUpserted" to persistenceSummary.professionsUpserted,
        "skillTiersUpserted" to persistenceSummary.skillTiersUpserted,
        "categoriesReplaced" to persistenceSummary.categoriesReplaced,
        "recipesUpserted" to persistenceSummary.recipesUpserted,
        "reagentsReplaced" to persistenceSummary.reagentsReplaced,
        "recipeSlotsReplaced" to persistenceSummary.recipeSlotsReplaced,
        "modifiedCraftingCategoriesUpserted" to persistenceSummary.modifiedCraftingCategoriesUpserted,
        "modifiedCraftingSlotsUpserted" to persistenceSummary.modifiedCraftingSlotsUpserted,
        "slotCategoryLinksReplaced" to persistenceSummary.slotCategoryLinksReplaced,
    )
