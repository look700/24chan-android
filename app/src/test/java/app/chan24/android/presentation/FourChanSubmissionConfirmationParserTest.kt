package app.chan24.android.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FourChanSubmissionConfirmationParserTest {
    @Test fun confirmsNewThreadFromThreadUrl() {
        val result = FourChanSubmissionConfirmationParser.parse(
            "https://boards.4chan.org/g/thread/123456",
            "g",
            0
        )
        assertEquals(123456, result?.threadNumber)
        assertEquals(123456, result?.postNumber)
    }

    @Test fun confirmsReplyOnlyWithNewPostAnchor() {
        val result = FourChanSubmissionConfirmationParser.parse(
            "https://boards.4chan.org/g/thread/123456#p123789",
            "g",
            123456
        )
        assertEquals(123456, result?.threadNumber)
        assertEquals(123789, result?.postNumber)
    }

    @Test fun acceptsQuoteStyleAnchor() {
        val result = FourChanSubmissionConfirmationParser.parse(
            "https://boards.4channel.org/g/thread/123456#q123789",
            "g",
            123456
        )
        assertEquals(123789, result?.postNumber)
    }

    @Test fun rejectsReplyWithoutAnchor() {
        assertNull(FourChanSubmissionConfirmationParser.parse(
            "https://boards.4chan.org/g/thread/123456", "g", 123456
        ))
    }

    @Test fun rejectsDifferentThreadForReply() {
        assertNull(FourChanSubmissionConfirmationParser.parse(
            "https://boards.4chan.org/g/thread/654321#p654322", "g", 123456
        ))
    }

    @Test fun rejectsWrongBoardAndUntrustedHost() {
        assertNull(FourChanSubmissionConfirmationParser.parse(
            "https://boards.4chan.org/pol/thread/123456", "g", 0
        ))
        assertNull(FourChanSubmissionConfirmationParser.parse(
            "https://evil.example/g/thread/123456", "g", 0
        ))
    }

    @Test fun rejectsInsecureOrMalformedUrls() {
        assertNull(FourChanSubmissionConfirmationParser.parse(
            "http://boards.4chan.org/g/thread/123456", "g", 0
        ))
        assertNull(FourChanSubmissionConfirmationParser.parse(
            "https://boards.4chan.org/g/thread/not-a-number", "g", 0
        ))
    }
}
