package app.chan24.android.presentation

import app.chan24.android.domain.ThreadPost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ThreadPostSnapshotMergerTest {
    @Test fun identicalSnapshotReturnsPreviousListAndPostInstances() {
        val originalPost = ThreadPost(number = 100, plainText = "OP")
        val reply = ThreadPost(number = 101, plainText = "reply")
        val previous = listOf(originalPost, reply)

        val result = ThreadPostSnapshotMerger.reuseUnchanged(
            previous,
            listOf(originalPost.copy(), reply.copy())
        )

        assertSame(previous, result)
        assertSame(originalPost, result[0])
        assertSame(reply, result[1])
    }

    @Test fun changedBoundaryPostIsReplacedWhileUnchangedPostsAreReused() {
        val unchanged = ThreadPost(number = 100, plainText = "OP")
        val edited = ThreadPost(number = 101, plainText = "old")
        val updated = edited.copy(plainText = "edited")

        val result = ThreadPostSnapshotMerger.reuseUnchanged(
            listOf(unchanged, edited),
            listOf(unchanged.copy(), updated, ThreadPost(number = 102, plainText = "new"))
        )

        assertEquals(listOf(100, 101, 102), result.map { it.number })
        assertSame(unchanged, result[0])
        assertSame(updated, result[1])
        assertEquals("edited", result[1].plainText)
    }

    @Test fun incomingSnapshotRemainsAuthoritativeForOrderAndRemovedPosts() {
        val retained = ThreadPost(number = 100, plainText = "keep")
        val removed = ThreadPost(number = 101, plainText = "remove")
        val added = ThreadPost(number = 102, plainText = "add")

        val result = ThreadPostSnapshotMerger.reuseUnchanged(
            listOf(retained, removed),
            listOf(added, retained.copy())
        )

        assertEquals(listOf(102, 100), result.map { it.number })
        assertSame(added, result[0])
        assertSame(retained, result[1])
    }

    @Test fun emptyIncomingSnapshotRemovesAllPosts() {
        assertEquals(
            emptyList<ThreadPost>(),
            ThreadPostSnapshotMerger.reuseUnchanged(listOf(ThreadPost(number = 100)), emptyList())
        )
    }
}
