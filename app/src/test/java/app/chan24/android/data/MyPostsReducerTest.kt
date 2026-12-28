package app.chan24.android.data

import app.chan24.android.domain.ThreadPost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MyPostsReducerTest {
    @Test fun addKeepsNewestFirstAndDeduplicates() {
        val state = MyPostsReducer.add(MyPostsState(), "b", 100, 90)
        val updated = MyPostsReducer.add(state, "b", 100, 90)
        assertEquals(1, updated.entries.size)
        assertEquals("b/100", updated.entries.first().id)
        assertEquals(90, updated.entries.first().threadNumber)
    }
    @Test fun recordsOnlyRepliesToOwnPostsInSameBoardAndThread() {
        val state = MyPostsReducer.add(MyPostsState(), "b", 10, 10)
        val posts = listOf(ThreadPost(number = 11, references = listOf(10, 10), timestamp = 100),
            ThreadPost(number = 12, references = listOf(99), timestamp = 101))
        val updated = MyPostsReducer.recordReplies(state, "b", 10, posts)
        assertEquals(1, updated.replies.size)
        assertEquals(10, updated.replies.single().targetPostNumber)
        assertEquals(11, updated.replies.single().replyNumber)
    }
    @Test fun updatesThreadNumberWhenOldOwnPostIsFoundInLoadedThread() {
        val state = MyPostsState(entries = listOf(MyPostEntry("b", 10, 10)))
        val updated = MyPostsReducer.recordReplies(state, "b", 20,
            listOf(ThreadPost(number = 10), ThreadPost(number = 21, references = listOf(10))))
        assertEquals(20, updated.entries.single().threadNumber)
        assertEquals(1, updated.replies.size)
    }
    @Test fun repeatedThreadLoadsDoNotDuplicateReplyRows() {
        val state = MyPostsReducer.add(MyPostsState(), "b", 10, 10)
        val posts = listOf(ThreadPost(number = 11, references = listOf(10, 10), timestamp = 100))
        val first = MyPostsReducer.recordReplies(state, "b", 10, posts)
        val second = MyPostsReducer.recordReplies(first, "b", 10, posts)
        assertEquals(first.replies, second.replies)
    }

    @Test fun removingOwnPostAlsoRemovesRepliesToIt() {
        val entry = MyPostEntry("b", 10, 10)
        val state = MyPostsState(listOf(entry), listOf(MyPostReplyEntry("b", 10, 11, 10, 100)))
        val updated = MyPostsReducer.remove(state, entry)
        assertTrue(updated.entries.isEmpty())
        assertTrue(updated.replies.isEmpty())
    }
    @Test fun removeReplyLeavesOwnPost() {
        val entry = MyPostEntry("b", 10, 10)
        val reply = MyPostReplyEntry("b", 10, 11, 10, 100)
        val updated = MyPostsReducer.removeReply(MyPostsState(listOf(entry), listOf(reply)), reply)
        assertEquals(listOf(entry), updated.entries)
        assertTrue(updated.replies.isEmpty())
    }
}
