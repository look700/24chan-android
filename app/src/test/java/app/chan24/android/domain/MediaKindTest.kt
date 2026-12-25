package app.chan24.android.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaKindTest {
    @Test fun recognizesAnimatedAndVideoFormats() {
        assertEquals(MediaKind.GIF, MediaAttachment("x.gif", name = "x.gif").kind)
        assertEquals(MediaKind.VIDEO, MediaAttachment("x.mp4", name = "x.mp4").kind)
        assertEquals(MediaKind.VLC, MediaAttachment("x.mkv", name = "x.mkv").kind)
    }

    @Test fun recognizesAudioFormats() {
        assertEquals(MediaKind.AUDIO, MediaAttachment("x.opus", name = "x.opus").kind)
        assertEquals(MediaKind.AUDIO, MediaAttachment("x.flac", name = "x.flac").kind)
    }
}
