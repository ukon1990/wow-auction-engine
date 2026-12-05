package net.jonasmf.auctionengine.item

import net.jonasmf.auctionengine.constant.GameVersion
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.OffsetDateTime

enum class ItemDiscoveryPhase { CHECKING, DOWNLOADING, DONE, FAILED }

data class ItemDiscoveryVersionProgress(
    val gameVersion: GameVersion,
    val phase: ItemDiscoveryPhase,
    val total: Int = 0,
    val fetched: Int = 0,
    val failed: Int = 0,
)

data class ItemDiscoveryRun(
    val trigger: String,
    val queuedAt: OffsetDateTime,
    val startedAt: OffsetDateTime? = null,
    val finishedAt: OffsetDateTime? = null,
    val versions: List<ItemDiscoveryVersionProgress> = emptyList(),
)

/** Live state of the item discovery run in this instance, whoever started it, plus the last finished run. */
@Component
class ItemDiscoveryProgress(
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    @Volatile private var currentRun: ItemDiscoveryRun? = null

    @Volatile private var lastRun: ItemDiscoveryRun? = null

    val current: ItemDiscoveryRun? get() = currentRun
    val last: ItemDiscoveryRun? get() = lastRun

    @Synchronized
    fun queued(trigger: String) {
        if (currentRun == null) currentRun = ItemDiscoveryRun(trigger, now())
    }

    @Synchronized
    fun started(trigger: String) {
        currentRun = (currentRun?.takeIf { it.startedAt == null } ?: ItemDiscoveryRun(trigger, now())).copy(startedAt = now())
    }

    @Synchronized
    fun finished() {
        lastRun = currentRun?.copy(finishedAt = now()) ?: lastRun
        currentRun = null
    }

    fun checking(gameVersion: GameVersion) = put(ItemDiscoveryVersionProgress(gameVersion, ItemDiscoveryPhase.CHECKING))

    fun downloading(
        gameVersion: GameVersion,
        total: Int,
    ) = put(ItemDiscoveryVersionProgress(gameVersion, ItemDiscoveryPhase.DOWNLOADING, total))

    fun batchDone(
        gameVersion: GameVersion,
        fetched: Int,
        failed: Int,
    ) = update(gameVersion) { it.copy(fetched = it.fetched + fetched, failed = it.failed + failed) }

    fun done(
        gameVersion: GameVersion,
        succeeded: Boolean,
    ) = update(gameVersion) { it.copy(phase = if (succeeded) ItemDiscoveryPhase.DONE else ItemDiscoveryPhase.FAILED) }

    @Synchronized
    private fun put(version: ItemDiscoveryVersionProgress) {
        val run = currentRun ?: return
        currentRun = run.copy(versions = run.versions.filterNot { it.gameVersion == version.gameVersion } + version)
    }

    @Synchronized
    private fun update(
        gameVersion: GameVersion,
        change: (ItemDiscoveryVersionProgress) -> ItemDiscoveryVersionProgress,
    ) {
        val run = currentRun ?: return
        currentRun = run.copy(versions = run.versions.map { if (it.gameVersion == gameVersion) change(it) else it })
    }

    private fun now() = OffsetDateTime.now(clock)
}
