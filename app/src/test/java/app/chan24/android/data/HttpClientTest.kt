package app.chan24.android.data

import org.junit.Assert.assertEquals
import org.junit.Test

class HttpClientTest {
    @Test
    fun clearsOldValidatorWhenSuccessfulResponseOmitsLastModified() {
        assertEquals(null, resolveLastModified(200, null, "Wed, 21 Oct 2015 07:28:00 GMT"))
    }

    @Test
    fun keepsServerValidatorWhenSuccessfulResponseProvidesIt() {
        assertEquals(
            "Thu, 22 Oct 2015 07:28:00 GMT",
            resolveLastModified(200, "Thu, 22 Oct 2015 07:28:00 GMT", "Wed, 21 Oct 2015 07:28:00 GMT")
        )
    }

    @Test
    fun retainsRequestedValidatorForNotModifiedResponseWithoutHeader() {
        assertEquals(
            "Wed, 21 Oct 2015 07:28:00 GMT",
            resolveLastModified(304, null, "Wed, 21 Oct 2015 07:28:00 GMT")
        )
    }

    @Test
    fun prefersResponseValidatorForNotModifiedResponseWhenPresent() {
        assertEquals(
            "Thu, 22 Oct 2015 07:28:00 GMT",
            resolveLastModified(304, "Thu, 22 Oct 2015 07:28:00 GMT", "Wed, 21 Oct 2015 07:28:00 GMT")
        )
    }
}
