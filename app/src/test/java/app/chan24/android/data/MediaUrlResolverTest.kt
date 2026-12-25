package app.chan24.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaUrlResolverTest {
    @Test fun resolvesRelativeDvachPathsOnCanonicalHost() {
        assertEquals("https://2ch.su/src/123.jpg", MediaUrlResolver.resolve("b", "/src/123.jpg").toString())
        assertEquals("https://2ch.su/src/123.jpg", MediaUrlResolver.resolve("b", "src/123.jpg").toString())
        assertEquals("https://2ch.su/thumb/123.jpg", MediaUrlResolver.resolve("b", "//2ch.su/thumb/123.jpg").toString())
    }

    @Test fun resolvesFourChanMediaOnlyForSelectedBoard() {
        assertEquals("https://i.4cdn.org/g/123.jpg", MediaUrlResolver.resolve("4:g", "https://i.4cdn.org/g/123.jpg").toString())
        assertEquals("https://is.4chan.org/g/123s.jpg", MediaUrlResolver.resolve("4:g", "//is.4chan.org/g/123s.jpg").toString())
        assertNull(MediaUrlResolver.resolve("4:g", "https://i.4cdn.org/b/123.jpg"))
    }

    @Test fun rejectsUntrustedHostsAndSchemes() {
        assertNull(MediaUrlResolver.resolve("b", "https://evil.example/src/a.jpg"))
        assertNull(MediaUrlResolver.resolve("b", "http://2ch.su/src/a.jpg"))
        assertNull(MediaUrlResolver.resolve("b", "file:///etc/passwd"))
        assertNull(MediaUrlResolver.resolve("b", "javascript:alert(1)"))
        assertNull(MediaUrlResolver.resolve("b", "https://user@2ch.su/src/a.jpg"))
        assertNull(MediaUrlResolver.resolve("b", "https://2ch.su:8443/src/a.jpg"))
    }

    @Test fun rejectsTraversalAndMalformedBoardIds() {
        assertNull(MediaUrlResolver.resolve("b", "/src/../secret.jpg"))
        assertNull(MediaUrlResolver.resolve("b", "/src/%2e%2e/secret.jpg"))
        assertNull(MediaUrlResolver.resolve("4:bad/board", "https://i.4cdn.org/bad/1.jpg"))
        assertNull(MediaUrlResolver.resolve("4:g", "https://i.4cdn.org/g/../../secret.jpg"))
    }
}
