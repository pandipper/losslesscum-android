package com.tazztone.losslesscut.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex

/**
 * Serializes SAF mutations that must not interleave, such as writing a subtitle and renaming a
 * video in the same folder. Reads that only feed a preview can share the same lock so they never
 * observe a half-finished write.
 */
@Singleton
class SafLock @Inject constructor() {
    private val mutex = Mutex()

    suspend fun <T> withLock(block: suspend () -> T): T {
        mutex.lock()
        return try {
            block()
        } finally {
            mutex.unlock()
        }
    }
}
