package net.jonasmf.tradewright.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import java.nio.file.ClosedWatchServiceException
import java.nio.file.FileSystems
import java.nio.file.Path
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import java.nio.file.WatchKey
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.isDirectory

data class AccountRef(
    val installId: String,
    val account: String,
)

/**
 * Watches each account's SavedVariables folder of the supported installs and reports a change of the Tradewright
 * files once they have been quiet for [debounceMillis] (the game writes them on logout and `/reload`).
 */
class SavedVariablesWatcher(
    private val scope: CoroutineScope,
    private val debounceMillis: Long = 5_000,
    private val onChanged: (AccountRef) -> Unit,
) {
    private val service = FileSystems.getDefault().newWatchService()
    private val keys = ConcurrentHashMap<WatchKey, AccountRef>()
    private val dirs = mutableMapOf<Path, WatchKey>()
    private val pending = ConcurrentHashMap<AccountRef, Job>()

    /** Registers folders of [installs] that are new and drops those that are gone; call when accounts may change. */
    @Synchronized
    fun watch(installs: List<WowInstall>) {
        val wanted =
            installs
                .filter { it.flavour.supported }
                .flatMap { install -> install.accounts().map { install.savedVariablesDir(it) to AccountRef(install.id, it) } }
                .filter { (dir, _) -> dir.isDirectory() }
                .toMap()
        dirs.entries.removeIf { (dir, key) ->
            val gone = dir !in wanted || !key.isValid
            if (gone) {
                key.cancel()
                keys.remove(key)
            }
            gone
        }
        wanted.filterKeys { it !in dirs }.forEach { (dir, ref) ->
            val key = dir.register(service, ENTRY_CREATE, ENTRY_MODIFY)
            dirs[dir] = key
            keys[key] = ref
        }
    }

    fun start(): Job =
        scope.launch(Dispatchers.IO) {
            try {
                while (isActive) {
                    val key = runInterruptible { service.take() }
                    val names = key.pollEvents().mapNotNull { (it.context() as? Path)?.fileName?.toString() }
                    key.reset()
                    val ref = keys[key]
                    if (ref != null && names.any { it in SAVED_VARIABLES_FILES }) debounce(ref)
                }
            } catch (_: ClosedWatchServiceException) {
                // Closed on quit.
            }
        }

    fun close() = service.close()

    private fun debounce(ref: AccountRef) {
        // Lazy, so the job is in the map before it can run; it reports only while it is still the latest one.
        val job =
            scope.launch(start = CoroutineStart.LAZY) {
                delay(debounceMillis)
                if (pending.remove(ref, coroutineContext.job)) onChanged(ref)
            }
        pending.put(ref, job)?.cancel()
        job.start()
    }
}
