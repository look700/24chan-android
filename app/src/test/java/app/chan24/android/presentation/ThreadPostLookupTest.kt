package app.chan24.android.presentation

import app.chan24.android.domain.ThreadPost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadPostLookupTest {
    @Test
    fun reverseReferencesAreDeduplicatedSortedAndScopedToLoadedThread() {
        val lookup = ThreadPostLookupBuilder.build(listOf(
            ThreadPost(100, isOriginalPost = true),
            ThreadPost(120, references = listOf(100, 100, 999, 120)),
            ThreadPost(110, references = listOf(100, 120))
        ))
        assertEquals(listOf(110, 120), lookup.replies[100])
        assertEquals(listOf(110), lookup.replies[120])
        assertEquals(100, lookup.firstNumber)
    }

    @Test
    fun renderedReplyReferencesAreMatchedInOnePassAndDeduplicated() {
        assertEquals(
            listOf(102, 103),
            RenderedPostReferences.missing(listOf(101, 102, 101, 103), ">>101 and >> 1010")
        )
        assertTrue(RenderedPostReferences.missing(emptyList(), ">>101").isEmpty())
    }

    @Test
    fun branchNavigationDoesNotAccumulateCycles() {
        val initial = BranchNode(100, BranchMode.POST)
        val a = BranchNode(110, BranchMode.POST)
        val b = BranchNode(120, BranchMode.REPLIES)
        val path = BranchNavigationPath.updated(emptyList(), initial, a)
        val nested = BranchNavigationPath.updated(path, initial, b)
        assertEquals(listOf(a, b), nested)
        assertEquals(listOf(a), BranchNavigationPath.updated(nested, initial, a))
        assertTrue(BranchNavigationPath.updated(nested, initial, initial).isEmpty())
    }


    @Test
    fun postLinksUseTheCorrectBoardUrlAndRejectUnsafeIds() {
        assertEquals(
            "https://2ch.su/b/res/123.html#456",
            PostWebLinkBuilder.url("b", 123, 456)
        )
        assertEquals(
            "https://boards.4chan.org/g/thread/123#p456",
            PostWebLinkBuilder.url("4:g", 123, 456)
        )
        assertEquals(null, PostWebLinkBuilder.url("4:../g", 123, 456))
        assertEquals(null, PostWebLinkBuilder.url("b", 0, 456))
    }

    @Test
    fun replyCountUsesRussianPluralForms() {
        assertEquals("1 ответ", replyCountLabel(1))
        assertEquals("2 ответа", replyCountLabel(2))
        assertEquals("5 ответов", replyCountLabel(5))
        assertEquals("11 ответов", replyCountLabel(11))
        assertEquals("21 ответ", replyCountLabel(21))
        assertEquals("24 ответа", replyCountLabel(24))
    }

    @Test
    fun searchMatchesExactNumbersReferencesAndFileMetadata() {
        val post = ThreadPost(
            number = 120,
            subject = "Question",
            name = "Anon",
            plainText = "Hello world",
            references = listOf(100, 101),
            files = listOf(app.chan24.android.domain.MediaAttachment("src/a-picture.jpg", name = "picture.jpg"))
        )
        assertTrue(ThreadPostSearch.matches(post, "120"))
        assertFalse(ThreadPostSearch.matches(post, "12"))
        assertTrue(ThreadPostSearch.matches(post, ">>100"))
        assertTrue(ThreadPostSearch.matches(post, "#101"))
        assertFalse(ThreadPostSearch.matches(post, ">>999"))
        assertTrue(ThreadPostSearch.matches(post, "PICTURE.JPG"))
        assertTrue(ThreadPostSearch.matches(post, "hello"))
    }
}
