package net.jonasmf.auctionengine.gamedata.wowhead

import net.jonasmf.auctionengine.constant.GameVersion
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientResponseException
import reactor.util.retry.Retry
import tools.jackson.core.json.JsonReadFeature
import tools.jackson.databind.json.JsonMapper
import java.time.Duration

private val TIMEOUT: Duration = Duration.ofSeconds(30)

/** What Wowhead's tooltip says about an NPC; all null when Wowhead does not know it. */
data class WowheadNpc(
    val name: String? = null,
    val levelMin: Int? = null,
    val levelMax: Int? = null,
    val classification: String? = null,
)

/** The tooltip HTML holds raw newlines inside JSON strings. */
private val LENIENT_JSON = JsonMapper.builder().enable(JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS).build()
private val LEVEL = Regex("""Level (\d+)(?: - (\d+))?""")

/** English "(Rare Elite)" and the like as `NpcFacts.classification` values; "(Normal)" has none. */
private val CLASSIFICATIONS =
    mapOf("Elite" to "elite", "Rare" to "rare", "Rare Elite" to "rareElite", "Boss" to "worldBoss")
private val CLASSIFICATION = Regex("""\((Elite|Rare|Rare Elite|Boss)\)<""")

/** Wowhead's tooltip JSON (`{"name", "tooltip"}`, or `{"error"}` for a miss). */
fun parseWowheadNpc(body: String): WowheadNpc {
    val json = LENIENT_JSON.readTree(body)
    val tooltip = json.path("tooltip").asString("")
    val level = LEVEL.find(tooltip)?.groupValues
    return WowheadNpc(
        name = json.path("name").stringValue(null)?.takeIf { it.isNotBlank() },
        levelMin = level?.get(1)?.toInt(),
        levelMax = (level?.get(2)?.ifEmpty { null } ?: level?.get(1))?.toInt(),
        classification = CLASSIFICATION.find(tooltip)?.let { CLASSIFICATIONS[it.groupValues[1]] },
    )
}

/** Wowhead's section per game version, as the frontend links it (`core/utils/wowhead-tooltip-url.ts`). */
private fun GameVersion.tooltipPath(npcId: Int) =
    when (this) {
        GameVersion.RETAIL -> "/tooltip/npc/$npcId?dataEnv=1&locale=en"
        GameVersion.FOREVER -> "/forever/tooltip/npc/$npcId?locale=en"
        GameVersion.CLASSIC -> "/mop-classic/tooltip/npc/$npcId?dataEnv=15&locale=en"
    }

private fun isRetryable(error: Throwable) = error is WebClientResponseException && error.statusCode.is5xxServerError

/** `Retry-After` in seconds (at most a minute), else 2 s. */
private fun retryAfter(error: WebClientResponseException) =
    Duration.ofSeconds(error.headers.getFirst(HttpHeaders.RETRY_AFTER)?.toLongOrNull()?.coerceIn(0, 60) ?: 2)

/**
 * Wowhead's public tooltip endpoint; only the NPC id and game version are sent. Retries 5xx with backoff and a 429
 * once after its `Retry-After`.
 */
@Component
class WowheadNpcClient(
    @param:Value("\${wae.world.npc-names.base-url:https://nether.wowhead.com}") baseUrl: String,
) {
    private val webClient =
        WebClient
            .builder()
            .baseUrl(baseUrl)
            .defaultHeader(HttpHeaders.USER_AGENT, "Mozilla/5.0 (compatible; tooltip-client)")
            .build()

    /** English facts of [npcId]; empty when Wowhead does not know it. Throws when Wowhead keeps failing. */
    fun npc(
        gameVersion: GameVersion,
        npcId: Int,
    ): WowheadNpc =
        try {
            fetch(gameVersion, npcId)
        } catch (error: WebClientResponseException.TooManyRequests) {
            Thread.sleep(retryAfter(error))
            fetch(gameVersion, npcId)
        }

    private fun fetch(
        gameVersion: GameVersion,
        npcId: Int,
    ): WowheadNpc =
        webClient
            .get()
            .uri(gameVersion.tooltipPath(npcId))
            .retrieve()
            .bodyToMono(String::class.java)
            .retryWhen(
                Retry
                    .backoff(3, Duration.ofSeconds(2))
                    .filter(::isRetryable),
            ).map(::parseWowheadNpc)
            .onErrorReturn(WebClientResponseException.NotFound::class.java, WowheadNpc())
            .block(TIMEOUT) ?: WowheadNpc()
}
