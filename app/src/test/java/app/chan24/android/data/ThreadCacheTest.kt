package app.chan24.android.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadCacheTest {
    @Test
    fun acceptsNonEmptyPayloadAtCacheLimit() {
        assertTrue(isValidThreadCacheLength(1L))
        assertTrue(isValidThreadCacheLength(16L * 1024L * 1024L))
    }

    @Test
    fun rejectsEmptyAndOversizedPayloads() {
        assertFalse(isValidThreadCacheLength(0L))
        assertFalse(isValidThreadCacheLength(-1L))
        assertFalse(isValidThreadCacheLength(16L * 1024L * 1024L + 1L))
    }
}
