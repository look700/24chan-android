package app.chan24.android.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Serializes operations for the same key without retaining one Mutex forever
 * for every thread the user has ever opened.
 */
internal class KeyedMutex<K> {
    private data class Entry(val mutex: Mutex = Mutex(), var users: Int = 0)

    private val entries = mutableMapOf<K, Entry>()

    suspend fun <T> withLock(key: K, block: suspend () -> T): T {
        val entry = synchronized(entries) {
            entries.getOrPut(key) { Entry() }.also { it.users++ }
        }
        try {
            return entry.mutex.withLock { block() }
        } finally {
            synchronized(entries) {
                entry.users--
                if (entry.users == 0 && !entry.mutex.isLocked) {
                    entries.remove(key, entry)
                }
            }
        }
    }

    internal fun trackedKeyCount(): Int = synchronized(entries) { entries.size }
}
