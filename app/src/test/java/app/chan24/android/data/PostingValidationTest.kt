package app.chan24.android.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.MessageDigest

class PostingValidationTest {
    @Test fun acceptsTextOnlyDraft() {
        PostingValidation.validate("b", 123, "hello", emptyList())
    }

    @Test fun acceptsFileOnlyDraft() {
        PostingValidation.validate("b", 0, "", listOf(PostingAttachment("a.jpg", "image/jpeg", byteArrayOf(1))))
    }

    @Test fun rejectsInvalidBoardAndThread() {
        assertThrows(PostingRejected::class.java) { PostingValidation.validate("bad/board", 0, "x", emptyList()) }
        assertThrows(PostingRejected::class.java) { PostingValidation.validate("b", -1, "x", emptyList()) }
    }

    @Test fun rejectsEmptyTextAndFiles() {
        assertThrows(PostingRejected::class.java) { PostingValidation.validate("b", 0, "  ", emptyList()) }
    }

    @Test fun rejectsUnsafeFilenameAndMime() {
        assertThrows(PostingRejected::class.java) {
            PostingValidation.validate("b", 0, "", listOf(PostingAttachment("../x.jpg", "image/jpeg", byteArrayOf(1))))
        }
        assertThrows(PostingRejected::class.java) {
            PostingValidation.validate("b", 0, "", listOf(PostingAttachment("x.exe", "application/octet-stream", byteArrayOf(1))))
        }
    }

    @Test fun rejectsTooManyFiles() {
        val files = (1..5).map { PostingAttachment("f" + it + ".jpg", "image/jpeg", byteArrayOf(1)) }
        assertThrows(PostingRejected::class.java) { PostingValidation.validate("b", 0, "", files) }
    }

    @Test fun rejectsOversizedAttachments() {
        val file = PostingAttachment("large.jpg", "image/jpeg", ByteArray((PostingValidation.MAX_TOTAL_BYTES + 1).toInt()))
        assertThrows(PostingRejected::class.java) { PostingValidation.validate("b", 0, "", listOf(file)) }
    }

    @Test fun challengeSolverFindsCorrectProof() = runBlocking {
        val expected = 42
        val text = "prefix" + expected + "suffix"
        val hash = MessageDigest.getInstance("SHA-512").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, PostingChallengeSolver.solve(PostingChallenge(hash, "prefix%dsuffix", 100)))
    }
}
