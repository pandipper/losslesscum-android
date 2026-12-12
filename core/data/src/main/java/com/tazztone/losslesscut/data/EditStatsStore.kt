package com.tazztone.losslesscut.data

import android.content.Context
import com.tazztone.losslesscut.domain.model.EditStatRecord
import com.tazztone.losslesscut.domain.model.EditStats
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Durable log of completed edits, feeding the dashboard statistics.
 *
 * Stored in app-private storage as JSON. It deliberately outlives the editing sessions it
 * summarizes: those are deleted on a successful export, which would erase the very data the stats
 * are computed from.
 *
 * The log is capped so it cannot grow without bound; oldest entries drop first.
 */
@Singleton
class EditStatsStore @Inject constructor(
    @param:ApplicationContext private val context: Context
) {

    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val file: File get() = File(context.noBackupFilesDir, "edit_stats.json")

    suspend fun record(record: EditStatRecord) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val existing = readAll()
            val updated = (existing + record).takeLast(MAX_RECORDS)
            writeAll(updated)
        }
    }

    suspend fun loadStats(): EditStats = withContext(Dispatchers.IO) {
        mutex.withLock { EditStats.from(readAll()) }
    }

    /**
     * Deletes the whole history.
     *
     * Writes an empty list instead of deleting the file: the dashboard reads the same path, and an
     * absent file and an empty one already mean the same thing to [loadStats], so writing keeps the
     * recovery path (the temp-file rename in [writeAll]) in use rather than leaving a torn file
     * behind if the process dies mid-clear.
     */
    suspend fun clear() = withContext(Dispatchers.IO) {
        mutex.withLock { writeAll(emptyList()) }
    }

    private fun readAll(): List<EditStatRecord> {
        val target = file
        if (!target.exists()) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(EditStatRecord.serializer()), target.readText())
        }.getOrDefault(emptyList())
    }

    private fun writeAll(records: List<EditStatRecord>) {
        runCatching {
            val payload = json.encodeToString(ListSerializer(EditStatRecord.serializer()), records)
            // Write beside the target and rename, so a crash mid-write cannot leave a truncated log
            // that would fail to parse and silently reset every statistic.
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(payload)
            if (!temp.renameTo(file)) {
                file.writeText(payload)
                temp.delete()
            }
        }
    }

    companion object {
        /** Enough history to be meaningful without unbounded growth. */
        private const val MAX_RECORDS = 200
    }
}
