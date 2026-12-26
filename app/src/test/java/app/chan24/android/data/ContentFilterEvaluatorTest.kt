package app.chan24.android.data

import app.chan24.android.domain.CatalogThread
import app.chan24.android.domain.MediaAttachment
import app.chan24.android.domain.ThreadPost
import org.junit.Assert.*
import org.junit.Test

class ContentFilterEvaluatorTest {
    @Test
    fun hiddenWordMatchesThreadSubjectAndCommentCaseInsensitively() {
        val evaluator = ContentFilterEvaluator("b", ContentFilterState(hiddenWords = listOf("spoiler")))
        assertTrue(evaluator.isHidden(thread(subject = "A SPOILER title")))
        assertTrue(evaluator.isHidden(thread(comment = "contains a Spoiler inside")))
        assertFalse(evaluator.isHidden(thread(subject = "ordinary", comment = "safe text")))
    }

    @Test
    fun hiddenThreadIsBoardScoped() {
        val evaluator = ContentFilterEvaluator("b", ContentFilterState(hiddenThreads = setOf("b/123", "4:g/123")))
        assertTrue(evaluator.isHidden(thread(id = 123)))
        assertFalse(ContentFilterEvaluator("g", ContentFilterState(hiddenThreads = setOf("4:g/123"))).isHidden(thread(id = 123)))
    }

    @Test
    fun threadRuleCanBeBoardSpecificAndDisabled() {
        val rules = listOf(
            ContentFilterRule(pattern = "sale", field = ContentFilterField.THREAD_TEXT, board = "b"),
            ContentFilterRule(pattern = "other", field = ContentFilterField.THREAD_TEXT, board = "g", isEnabled = false)
        )
        assertTrue(ContentFilterEvaluator("b", ContentFilterState(rules = rules)).isHidden(thread(subject = "For SALE")))
        assertFalse(ContentFilterEvaluator("g", ContentFilterState(rules = rules)).isHidden(thread(subject = "other")))
    }

    @Test
    fun postRulesMatchAuthorTextAndMediaMetadata() {
        val rules = listOf(
            ContentFilterRule(pattern = "tripcode", field = ContentFilterField.AUTHOR),
            ContentFilterRule(pattern = "forbidden", field = ContentFilterField.MEDIA_NAME),
            ContentFilterRule(pattern = "видео", field = ContentFilterField.MEDIA_TYPE)
        )
        val evaluator = ContentFilterEvaluator("b", ContentFilterState(rules = rules))
        assertTrue(evaluator.isHidden(ThreadPost(number = 1, trip = "tripcode")))
        assertTrue(evaluator.isHidden(ThreadPost(number = 2, files = listOf(MediaAttachment(path = "/forbidden.jpg", name = "forbidden.jpg")))))
        assertTrue(evaluator.isHidden(ThreadPost(number = 3, files = listOf(MediaAttachment(path = "/clip.mp4", name = "clip.mp4")))))
        assertFalse(evaluator.isHidden(ThreadPost(number = 4, name = "Anonymous")))
    }

    @Test
    fun exceptionOverridesEveryPostRule() {
        val state = ContentFilterState(
            exceptions = setOf("b/42"),
            rules = listOf(ContentFilterRule(pattern = "bad", field = ContentFilterField.POST_TEXT))
        )
        assertFalse(ContentFilterEvaluator("b", state).isHidden(ThreadPost(number = 42, plainText = "bad text")))
        assertTrue(ContentFilterEvaluator("b", state).isHidden(ThreadPost(number = 43, plainText = "bad text")))
    }

    @Test
    fun regexValidationRejectsInvalidAndCommonCatastrophicForms() {
        assertTrue(ContentFilterEvaluator.isValidRegex("spam|scam"))
        assertFalse(ContentFilterEvaluator.isValidRegex("("))
        assertFalse(ContentFilterEvaluator.isValidRegex("(a+)+"))
        assertFalse(ContentFilterEvaluator.isValidRegex("x".repeat(129)))
    }

    private fun thread(id: Int = 1, subject: String = "", comment: String = "") = CatalogThread(
        id = id, subject = subject, comment = comment, attachments = emptyList(),
        postsCount = 1, filesCount = 0, views = 0, timestamp = 0
    )
}
