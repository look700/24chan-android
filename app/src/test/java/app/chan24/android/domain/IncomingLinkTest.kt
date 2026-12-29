package app.chan24.android.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IncomingLinkTest {
    @Test fun parsesTwoChanThread() {
        assertEquals(IncomingTarget.Thread("b", 123456, 0), IncomingLink.parse("https", "2ch.su", "/b/res/123456.html", null))
    }

    @Test fun parsesTwoChanPostFragment() {
        assertEquals(IncomingTarget.Thread("pr", 42, 99), IncomingLink.parse("https", "2ch.hk", "/pr/res/42.html", "99"))
    }

    @Test fun parsesFourChanThread() {
        assertEquals(IncomingTarget.Thread("4:g", 777, 888), IncomingLink.parse("https", "boards.4chan.org", "/g/thread/777/some-slug", "p888"))
    }

    @Test fun parsesTabShortcut() {
        assertEquals(IncomingTarget.Tab(AppTab.BOOKMARKS), IncomingLink.parse("chan24", "tab", "/bookmarks", null))
    }

    @Test fun rejectsForeignHostsAndPaths() {
        assertNull(IncomingLink.parse("https", "example.com", "/b/res/1.html", null))
        assertNull(IncomingLink.parse("https", "2ch.su", "/b/", null))
        assertNull(IncomingLink.parse("ftp", "2ch.su", "/b/res/1.html", null))
    }

    @Test fun findsLinkInsideSharedText() {
        val target = IncomingLink.parseSharedText("смотри тут: https://2ch.su/b/res/555.html#600, прикольно")
        assertEquals(IncomingTarget.Thread("b", 555, 600), target)
        assertNull(IncomingLink.parseSharedText("просто текст без ссылок"))
    }
}
