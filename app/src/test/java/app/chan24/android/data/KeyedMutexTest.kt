package app.chan24.android.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyedMutexTest {
    @Test
    fun releasesEntriesAfterLastUser() = runBlocking {
        val locks = KeyedMutex<String>()
        locks.withLock("b/1") { }
        assertEquals(0, locks.trackedKeyCount())
    }

    @Test
    fun serializesSameKeyButAllowsDifferentKeys() = runBlocking {
        val locks = KeyedMutex<String>()
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val secondEntered = CompletableDeferred<Unit>()

        val first = launch {
            locks.withLock("b/1") {
                firstEntered.complete(Unit)
                releaseFirst.await()
            }
        }
        firstEntered.await()
        val second = launch {
            locks.withLock("b/1") { secondEntered.complete(Unit) }
        }
        val otherKey = async {
            locks.withLock("b/2") { true }
        }

        assertTrue(otherKey.await())
        yield()
        assertFalse(secondEntered.isCompleted)
        releaseFirst.complete(Unit)
        first.join()
        second.join()
        assertTrue(secondEntered.isCompleted)
        assertEquals(0, locks.trackedKeyCount())
    }

    @Test
    fun removesEntryWhenWaitingCoroutineIsCancelled() = runBlocking {
        val locks = KeyedMutex<String>()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val first = launch {
            locks.withLock("b/1") {
                entered.complete(Unit)
                release.await()
            }
        }
        entered.await()
        val waiting = launch { locks.withLock("b/1") { } }
        yield()
        waiting.cancel()
        waiting.join()
        release.complete(Unit)
        first.join()
        assertEquals(0, locks.trackedKeyCount())
    }
}
