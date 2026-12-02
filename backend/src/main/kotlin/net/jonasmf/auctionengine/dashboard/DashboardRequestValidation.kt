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
    val problems =
        listOfNotNull("title: must not be blank".takeIf { request.title.isBlank() }) +
            request.tags.filter { it.isBlank() || it.trim().length > MAX_TAG_LENGTH }.map { "tags: invalid tag '${it.trim().take(MAX_TAG_LENGTH)}'" } +
            request.tags.groupBy { it.trim().lowercase() }.filterValues { it.size > 1 }.keys.map { "tags: duplicate tag '$it'" } +
            request.definition.fieldIds().filter { it.isBlank() || it.length > MAX_FIELD_ID_LENGTH }.map { "definition: invalid field id '${it.take(MAX_FIELD_ID_LENGTH)}'" } +
            request.definition.ruleGroups.flatMapIndexed { groupIndex, group ->
                group.rules.withIndex().filter { (_, rule) -> (rule.target.value == null) == (rule.target.field == null) || (rule.target.value != null && rule.target.percent != null) }.map { (ruleIndex) ->
                    "definition.ruleGroups[$groupIndex].rules[$ruleIndex].target: needs exactly one of value or field, and percent only with field"
                }
            }
    if (problems.isNotEmpty()) throw ResponseStatusException(HttpStatus.BAD_REQUEST, problems.take(3).joinToString("; "))
}
