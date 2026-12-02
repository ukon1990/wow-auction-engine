package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.generated.model.Dashboard
import net.jonasmf.auctionengine.generated.model.DashboardPage
import net.jonasmf.auctionengine.generated.model.DashboardRequest
import net.jonasmf.auctionengine.generated.model.PageMetadata
import org.springframework.dao.PessimisticLockingFailureException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException

/** Limit of dashboards per user and of defaults. */
const val MAX_DASHBOARDS = 50
private const val PUBLIC_PAGE_SIZE = 25

fun dashboardNotFound() = ResponseStatusException(HttpStatus.NOT_FOUND, "Dashboard not found")

/** Saving, sharing and ordering dashboards. Every write is confined to one [DashboardScope]. */
@Service
class SavedDashboardService(
    private val repository: DashboardRepository,
) {
    fun list(scope: DashboardScope): List<Dashboard> = repository.list(scope)

    fun publishedDefaults(viewerSubject: String?): List<Dashboard> = repository.publishedDefaults(viewerSubject)

    /** Hides a published default from [owner]'s dashboards page, or shows it again. */
    fun setDefaultHidden(
        owner: DashboardScope.Owner,
        id: Long,
        hidden: Boolean,
    ) {
        if (repository.findVisible(id, null)?.kind != Dashboard.Kind.DEFAULT) throw dashboardNotFound()
        repository.setDefaultHidden(owner, id, hidden)
    }

    fun visible(
        id: Long,
        viewerSubject: String?,
    ): Dashboard = repository.findVisible(id, viewerSubject) ?: throw dashboardNotFound()

    fun searchPublic(
        query: String?,
        tag: String?,
        source: String?,
        page: Int,
        viewerSubject: String?,
    ): DashboardPage {
        val filter = PublicDashboardQuery(query?.trim()?.ifEmpty { null }, tag?.trim()?.ifEmpty { null }, source?.let(::parseDashboardSource))
        val (items, total) = repository.searchPublic(filter, viewerSubject, page, PUBLIC_PAGE_SIZE)
        val totalPages = ((total + PUBLIC_PAGE_SIZE - 1) / PUBLIC_PAGE_SIZE).toInt()
        return DashboardPage(items, PageMetadata(page, PUBLIC_PAGE_SIZE, total, totalPages))
    }

    /** [retryLockConflicts] false lets a lock conflict fail a surrounding transaction instead of retrying inside it. */
    fun create(
        scope: DashboardScope,
        request: DashboardRequest,
        retryLockConflicts: Boolean = true,
    ): Dashboard {
        validateDashboardRequest(request)
        val insert = { repository.insert(scope, request.normalized(scope)) }
        return reload(scope, inserted(scope, if (retryLockConflicts) retryOnLock(insert) else insert()))
    }

    fun update(
        scope: DashboardScope,
        id: Long,
        request: DashboardRequest,
    ): Dashboard {
        validateDashboardRequest(request)
        if (!repository.update(scope, id, request.normalized(scope))) throw dashboardNotFound()
        return reload(scope, id)
    }

    fun delete(
        scope: DashboardScope,
        id: Long,
    ) {
        if (!repository.delete(scope, id)) throw dashboardNotFound()
    }

    /** [ids] must be every dashboard of [scope] exactly once. */
    fun reorder(
        scope: DashboardScope,
        ids: List<Long>,
    ) {
        val current = repository.list(scope).map { it.id }
        if (ids.size != current.size || ids.toSet() != current.toSet()) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "The order must list every dashboard exactly once")
        }
        repository.reorder(scope, ids)
    }

    /** Copies a dashboard [owner] can see to the end of their list: private, not hidden, with the source as parent. */
    fun copy(
        owner: DashboardScope.Owner,
        id: Long,
    ): Dashboard = reload(owner, inserted(owner, retryOnLock { repository.copy(owner, id) }))

    /** Replaces the copy's definition with its parent's current one, if [owner] can still see the parent. */
    fun pullParent(
        owner: DashboardScope.Owner,
        id: Long,
    ): Dashboard {
        if (!repository.pullParent(owner, id)) {
            repository.find(owner, id) ?: throw dashboardNotFound()
            throw ResponseStatusException(HttpStatus.CONFLICT, "The dashboard has no original, or it is no longer available")
        }
        return reload(owner, id)
    }

    /** The limit check locks the scope's rows, so concurrent inserts may deadlock: retry once, then answer 409. */
    private fun retryOnLock(insert: () -> Long?): Long? =
        try {
            insert()
        } catch (_: PessimisticLockingFailureException) {
            try {
                insert()
            } catch (_: PessimisticLockingFailureException) {
                throw ResponseStatusException(HttpStatus.CONFLICT, "Dashboards are being changed concurrently; try again")
            }
        }

    /** A null id means the insert found [scope] full (409) or, for a copy, no visible source (404). */
    private fun inserted(
        scope: DashboardScope,
        id: Long?,
    ): Long {
        if (id != null) return id
        if (repository.count(scope) >= MAX_DASHBOARDS) throw ResponseStatusException(HttpStatus.CONFLICT, "At most $MAX_DASHBOARDS dashboards are allowed")
        throw dashboardNotFound()
    }

    private fun reload(
        scope: DashboardScope,
        id: Long,
    ): Dashboard = repository.find(scope, id) ?: throw dashboardNotFound()
}

/** Trimmed tags; defaults are never hidden. */
private fun DashboardRequest.normalized(scope: DashboardScope) =
    copy(tags = tags.map(String::trim), isHidden = isHidden && scope is DashboardScope.Owner)
