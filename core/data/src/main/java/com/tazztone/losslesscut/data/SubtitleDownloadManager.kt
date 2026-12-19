package com.tazztone.losslesscut.data

import android.net.Uri
import com.tazztone.losslesscut.domain.di.IoDispatcher
import com.tazztone.losslesscut.domain.model.SubtitleNameParser
import com.tazztone.losslesscut.domain.model.WorkingDirectoryEntry
import com.tazztone.losslesscut.utils.StorageUtils
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class SubtitleDownloadState(
    val running: Boolean = false,
    val completed: Int = 0,
    val total: Int = 0,
    val added: Int = 0,
    val finished: Boolean = false
)

/**
 * Runs the SubtitleCat batch download in an application-scoped coroutine so leaving the home
 * screen does not cancel it. Network lookups are deduplicated by normalized key and limited to
 * three at a time; SAF writes go through [SafLock] and land under a temporary name before the
 * final `{normalizedKey}.srt` rename.
 */
@Singleton
class SubtitleDownloadManager @Inject constructor(
    private val workingDirectoryStore: WorkingDirectoryStore,
    private val preferences: AppPreferences,
    private val storageUtils: StorageUtils,
    private val subtitleCatClient: SubtitleCatClient,
    private val safLock: SafLock,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val running = AtomicBoolean(false)
    private val _state = MutableStateFlow(SubtitleDownloadState())
    val state: StateFlow<SubtitleDownloadState> = _state.asStateFlow()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        scope.launch { execute() }
    }

    /** Runs one batch in the caller's scope; kept for unit tests. */
    internal suspend fun run() {
        if (!running.compareAndSet(false, true)) return
        execute()
    }

    fun acknowledgeCompletion() {
        _state.update { it.copy(finished = false) }
    }

    private suspend fun execute() {
        _state.value = SubtitleDownloadState(running = true)
        try {
            val rules = preferences.subtitleRulesFlow.first()
            val entries = workingDirectoryStore.scanEntriesRecursive()
            val parsed = entries.map { it to SubtitleNameParser.parse(it.displayName, rules) }
            val existingSubtitleKeys = mutableMapOf<String, MutableSet<String>>()
            for ((entry, info) in parsed) {
                if (entry.kind != WorkingDirectoryEntry.Kind.SUBTITLE) continue
                if (info.timecodeRange != null) continue
                val key = info.normalizedKey ?: continue
                val parent = entry.parentUri ?: continue
                existingSubtitleKeys.getOrPut(parent) { mutableSetOf() }.add(key)
            }

            val videosByKey = parsed.mapNotNull { (entry, info) ->
                if (entry.kind != WorkingDirectoryEntry.Kind.VIDEO) return@mapNotNull null
                if (entry.insideOutput) return@mapNotNull null
                if (info.timecodeRange != null) return@mapNotNull null
                val key = info.normalizedKey ?: return@mapNotNull null
                val parent = entry.parentUri ?: return@mapNotNull null
                if (existingSubtitleKeys[parent]?.contains(key) == true) return@mapNotNull null
                entry to key
            }.groupBy({ it.second }, { it.first })

            _state.update { it.copy(total = videosByKey.size) }

            coroutineScope {
                val semaphore = Semaphore(3)
                for ((key, videos) in videosByKey) {
                    launch {
                        val content = semaphore.withPermit {
                            subtitleCatClient.downloadSimplifiedChinese(key, rules)
                        }
                        if (content != null) {
                            for ((folderUri, _) in videos.groupBy { it.parentUri.orEmpty() }) {
                                if (folderUri.isEmpty()) continue
                                safLock.withLock {
                                    val folder = Uri.parse(folderUri)
                                    val names = workingDirectoryStore.listChildNames(folder)
                                    if (hasSubtitleKey(names, key, rules)) return@withLock
                                    val written = storageUtils.writeSubtitleSidecarAtomically(
                                        fileName = "$key.srt",
                                        content = content,
                                        targetFolderUri = folder
                                    )
                                    if (written != null) {
                                        _state.update { it.copy(added = it.added + 1) }
                                    }
                                }
                            }
                        }
                        _state.update { it.copy(completed = it.completed + 1) }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A failed batch is silent by requirement; the caller still gets the final state.
        } finally {
            _state.update { it.copy(running = false, finished = true) }
            running.set(false)
        }
    }

    private fun hasSubtitleKey(
        names: Collection<String>,
        key: String,
        rules: List<String>
    ): Boolean = names.any { name ->
        if (!name.endsWith(".srt", ignoreCase = true)) return@any false
        val info = SubtitleNameParser.parse(name, rules)
        info.timecodeRange == null && info.normalizedKey == key
    }
}
