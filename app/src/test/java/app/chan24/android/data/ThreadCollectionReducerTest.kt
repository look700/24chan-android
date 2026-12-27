package app.chan24.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadCollectionReducerTest {
    @Test fun createTrimsNamesAndRejectsEmptyOrDuplicateNamesIgnoringCase() {
        var state = ThreadCollectionReducer.create(emptyList(), "one", "  Reading  ", 10L)!!
        assertEquals("Reading", state.single().name)
        assertNull(ThreadCollectionReducer.create(state, "two", "reading", 20L))
        assertNull(ThreadCollectionReducer.create(state, "three", "   ", 20L))
        state = ThreadCollectionReducer.create(state, "four", "x".repeat(60), 30L)!!
        assertEquals(40, state.last().name.length)
    }

    @Test fun renamePreservesThreadsAndRejectsDuplicateNames() {
        var state = ThreadCollectionReducer.create(emptyList(), "one", "First", 1L)!!
        state = ThreadCollectionReducer.addThreads(state, "one", listOf(ThreadCollectionThread("b", 100, "Thread")))
        state = ThreadCollectionReducer.create(state, "two", "Second", 2L)!!
        assertNull(ThreadCollectionReducer.rename(state, "one", "second"))
        state = ThreadCollectionReducer.rename(state, "one", " Renamed ")!!
        assertEquals("Renamed", state.first().name)
        assertEquals("b/100", state.first().threads.single().id)
    }

    @Test fun collectionThreadsAreIndependentDeduplicatedAndRemovable() {
        var state = ThreadCollectionReducer.create(emptyList(), "one", "Reading", 1L)!!
        val thread = ThreadCollectionThread("b", 100, "Thread")
        state = ThreadCollectionReducer.addThreads(state, "one", listOf(thread, thread, ThreadCollectionThread("4:b", 200, "4chan")))
        assertEquals(listOf("b/100", "4:b/200"), state.single().threads.map { it.id })
        state = ThreadCollectionReducer.removeThreads(state, "one", setOf("b/100"))
        assertEquals(listOf("4:b/200"), state.single().threads.map { it.id })
        assertEquals(1, state.size)
    }

    @Test fun deletingCollectionDoesNotAffectOtherCollections() {
        var state = ThreadCollectionReducer.create(emptyList(), "one", "First", 1L)!!
        state = ThreadCollectionReducer.create(state, "two", "Second", 2L)!!
        state = ThreadCollectionReducer.delete(state, "one")
        assertEquals(listOf("two"), state.map { it.id })
    }

    @Test fun restoredDataDropsInvalidThreadsAndDuplicateNames() {
        val raw = listOf(
            ThreadCollection("one", " Reading ", listOf(ThreadCollectionThread("b", 1, "A"), ThreadCollectionThread("bad/id", 2, "B")), 1L),
            ThreadCollection("two", "reading", emptyList(), 2L)
        )
        val normalized = ThreadCollectionReducer.normalizeRestored(raw)
        assertEquals(1, normalized.size)
        assertEquals(listOf("b/1"), normalized.single().threads.map { it.id })
    }

    @Test fun addingToUnknownCollectionIsNoOp() {
        val state = ThreadCollectionReducer.create(emptyList(), "one", "Reading", 1L)!!
        val result = ThreadCollectionReducer.addThreads(state, "missing", listOf(ThreadCollectionThread("b", 1, "A")))
        assertTrue(result === state || result == state)
    }
}
