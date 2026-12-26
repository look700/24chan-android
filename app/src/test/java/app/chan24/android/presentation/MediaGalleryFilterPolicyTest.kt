package app.chan24.android.presentation

import app.chan24.android.domain.MediaKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaGalleryFilterPolicyTest {
    @Test
    fun filtersSeparateImagesVideoAudioAndOther() {
        assertTrue(MediaGalleryFilterPolicy.includes(MediaKind.IMAGE, "jpg", MediaGalleryFilter.IMAGES))
        assertTrue(MediaGalleryFilterPolicy.includes(MediaKind.GIF, "gif", MediaGalleryFilter.IMAGES))
        assertFalse(MediaGalleryFilterPolicy.includes(MediaKind.VIDEO, "mp4", MediaGalleryFilter.IMAGES))
        assertTrue(MediaGalleryFilterPolicy.includes(MediaKind.VIDEO, "mp4", MediaGalleryFilter.VIDEO))
        assertTrue(MediaGalleryFilterPolicy.includes(MediaKind.AUDIO, "mp3", MediaGalleryFilter.AUDIO))
        assertTrue(MediaGalleryFilterPolicy.includes(MediaKind.OTHER, "dat", MediaGalleryFilter.OTHER))
    }

    @Test
    fun vlcFormatsAreClassifiedByTheirActualAudioOrVideoExtension() {
        assertTrue(MediaGalleryFilterPolicy.includes(MediaKind.VLC, "mkv", MediaGalleryFilter.VIDEO))
        assertTrue(MediaGalleryFilterPolicy.includes(MediaKind.VLC, "webm", MediaGalleryFilter.VIDEO))
        assertTrue(MediaGalleryFilterPolicy.includes(MediaKind.VLC, "opus", MediaGalleryFilter.AUDIO))
        assertTrue(MediaGalleryFilterPolicy.includes(MediaKind.VLC, "flac", MediaGalleryFilter.AUDIO))
        assertFalse(MediaGalleryFilterPolicy.includes(MediaKind.VLC, "opus", MediaGalleryFilter.VIDEO))
    }

    @Test
    fun allFilterKeepsUnknownTypesAndExtensionMatchingIsCaseInsensitive() {
        assertTrue(MediaGalleryFilterPolicy.includes(MediaKind.OTHER, "unknown", MediaGalleryFilter.ALL))
        assertTrue(MediaGalleryFilterPolicy.includes(MediaKind.VLC, "OPUS", MediaGalleryFilter.AUDIO))
    }
}
