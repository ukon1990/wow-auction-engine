package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.generated.model.Dashboard
import net.jonasmf.auctionengine.generated.model.DashboardDefinition
import net.jonasmf.auctionengine.generated.model.DashboardPage
import net.jonasmf.auctionengine.generated.model.DashboardRequest
import net.jonasmf.auctionengine.generated.model.PageMetadata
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

    fun publishedDefaults(): List<Dashboard> = repository.list(DashboardScope.Defaults).filter { it.isPublic }

    fun visible(
        id: Long,
        viewerSubject: String?,
    ): Dashboard = repository.findVisible(id, viewerSubject) ?: throw dashboardNotFound()

    fun searchPublic(
        query: String?,
        tag: String?,
        source: String?,
        page: Int,
    ): DashboardPage {
        val sourceFilter =
            source?.let { value ->
                DashboardDefinition.Source.entries.firstOrNull { it.value == value } ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported source")
            }
        val filter = PublicDashboardQuery(query?.trim()?.ifEmpty { null }, tag?.trim()?.ifEmpty { null }, sourceFilter)
        val (items, total) = repository.searchPublic(filter, page, PUBLIC_PAGE_SIZE)
        val totalPages = ((total + PUBLIC_PAGE_SIZE - 1) / PUBLIC_PAGE_SIZE).toInt()
        return DashboardPage(items, PageMetadata(page, PUBLIC_PAGE_SIZE, total, totalPages))
    }

    fun create(
        scope: DashboardScope,
        request: DashboardRequest,
    ): Dashboard {
        validateDashboardRequest(request)
        requireRoom(scope)
        return reload(scope, repository.insert(scope, request.normalized(scope)))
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
    ): Dashboard {
        val source = visible(id, owner.subject)
        requireRoom(owner)
        val request = DashboardRequest(title = source.title, tags = source.tags, isPublic = false, isHidden = false, definition = source.definition, description = source.description)
        return reload(owner, repository.insert(owner, request, parentId = id))
    }

    /** Replaces the copy's definition with its parent's current one, if [owner] can still see the parent. */
    fun pullParent(
        owner: DashboardScope.Owner,
        id: Long,
    ): Dashboard {
        val copy = repository.find(owner, id) ?: throw dashboardNotFound()
        val parentId = copy.parentId ?: throw ResponseStatusException(HttpStatus.CONFLICT, "Dashboard has no parent")
        repository.findVisible(parentId, owner.subject) ?: throw ResponseStatusException(HttpStatus.CONFLICT, "The original is no longer available")
        repository.pullParent(owner, id)
        return reload(owner, id)
    }

    private fun requireRoom(scope: DashboardScope) {
        if (repository.count(scope) >= MAX_DASHBOARDS) throw ResponseStatusException(HttpStatus.CONFLICT, "At most $MAX_DASHBOARDS dashboards are allowed")
    }

    private fun reload(
        scope: DashboardScope,
        id: Long,
    ): Dashboard = repository.find(scope, id) ?: throw dashboardNotFound()
}

/** Trimmed tags; defaults are never hidden. */
private fun DashboardRequest.normalized(scope: DashboardScope) =
    copy(tags = tags.map(String::trim), isHidden = isHidden && scope is DashboardScope.Owner)
