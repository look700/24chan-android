package app.chan24.android.presentation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FourChanPostRequestPolicyTest {
    @Test fun detectsOfficialSysPostEndpoint() {
        assertTrue(FourChanPostRequestPolicy.isSubmissionRequest("https://sys.4chan.org/g/post", "POST", "g"))
        assertTrue(FourChanPostRequestPolicy.isSubmissionRequest("https://sys.4channel.org/g/post", "POST", "g"))
    }
    @Test fun rejectsBoardPageAndOtherHosts() {
        assertFalse(FourChanPostRequestPolicy.isSubmissionRequest("https://boards.4chan.org/g/post", "POST", "g"))
        assertFalse(FourChanPostRequestPolicy.isSubmissionRequest("https://evil.example/g/post", "POST", "g"))
    }
    @Test fun rejectsWrongBoardAndMethod() {
        assertFalse(FourChanPostRequestPolicy.isSubmissionRequest("https://sys.4chan.org/pol/post", "POST", "g"))
        assertFalse(FourChanPostRequestPolicy.isSubmissionRequest("https://sys.4chan.org/g/post", "GET", "g"))
    }
    @Test fun rejectsInsecureOrNonstandardUrls() {
        assertFalse(FourChanPostRequestPolicy.isSubmissionRequest("http://sys.4chan.org/g/post", "POST", "g"))
        assertFalse(FourChanPostRequestPolicy.isSubmissionRequest("https://sys.4chan.org:8443/g/post", "POST", "g"))
        assertFalse(FourChanPostRequestPolicy.isSubmissionRequest("https://user@sys.4chan.org/g/post", "POST", "g"))
    }
}
