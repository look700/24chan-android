package app.chan24.android.presentation

import app.chan24.android.domain.MediaKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaPreviewBitmapCacheTest {
    @Test
    fun distinguishesVlcAudioFromVideoAttachments() {
        assertFalse(isVideoMedia(MediaKind.VLC, "mp3"))
        assertFalse(isVideoMedia(MediaKind.VLC, "opus"))
        assertTrue(isVideoMedia(MediaKind.VLC, "webm"))
        assertTrue(isVideoMedia(MediaKind.VIDEO, "mp3"))
        assertFalse(isVideoMedia(MediaKind.IMAGE, "jpg"))
    }
}
