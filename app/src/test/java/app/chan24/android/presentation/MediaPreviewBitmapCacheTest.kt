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
    @Test
    fun viewerImageSampleSizeBoundsDecodedDimensions() {
        assertTrue(viewerImageSampleSize(8192, 4096, 2048) == 4)
        assertTrue(viewerImageSampleSize(5000, 1000, 2048) == 4)
        assertTrue(viewerImageSampleSize(1200, 900, 2048) == 1)
    }

    @Test
    fun viewerImageSampleSizeHandlesInvalidDimensions() {
        assertTrue(viewerImageSampleSize(0, 1000, 2048) == 1)
        assertTrue(viewerImageSampleSize(1000, 1000, 0) == 1)
    }
}
