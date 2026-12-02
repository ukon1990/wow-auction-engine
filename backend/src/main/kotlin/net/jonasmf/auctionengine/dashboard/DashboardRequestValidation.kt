package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.generated.model.DashboardRequest
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException

private const val MAX_TAG_LENGTH = 32
private const val MAX_FIELD_ID_LENGTH = 64

/**
 * Per-item limits the generated bean validation does not cover. Throws 400 with the first problems found.
 */
fun validateDashboardRequest(request: DashboardRequest) {
    val definition = request.definition
    val fieldIds =
        definition.columns + listOfNotNull(definition.sort?.field) +
            definition.ruleGroups.flatMap { group -> group.rules.flatMap { listOfNotNull(it.field, it.target.field) } }
    val problems =
        request.tags.filter { it.isBlank() || it.length > MAX_TAG_LENGTH }.map { "tags: invalid tag '${it.take(MAX_TAG_LENGTH)}'" } +
            request.tags.groupBy { it.trim().lowercase() }.filterValues { it.size > 1 }.keys.map { "tags: duplicate tag '$it'" } +
            fieldIds.filter { it.isBlank() || it.length > MAX_FIELD_ID_LENGTH }.map { "definition: invalid field id '${it.take(MAX_FIELD_ID_LENGTH)}'" }
    if (problems.isNotEmpty()) throw ResponseStatusException(HttpStatus.BAD_REQUEST, problems.take(3).joinToString("; "))
}
