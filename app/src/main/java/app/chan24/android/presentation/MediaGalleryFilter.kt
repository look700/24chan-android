package app.chan24.android.presentation

import app.chan24.android.domain.MediaKind
import java.util.Locale

enum class MediaGalleryFilter(val title: String) {
    ALL("Все"),
    IMAGES("Изображения и GIF"),
    VIDEO("Видео"),
    AUDIO("Аудио"),
    OTHER("Другие")
}

object MediaLibraryStoragePolicy {
    fun includesDownloadedMedia(kind: MediaKind): Boolean = kind != MediaKind.OTHER

    fun includesCachedMedia(
        kind: MediaKind,
        hasOriginalCache: Boolean,
        hasOfflineArchive: Boolean
    ): Boolean = kind == MediaKind.IMAGE && hasOriginalCache && !hasOfflineArchive
}

object MediaGalleryFilterPolicy {
    private val audioExtensions = setOf(
        "mp3", "m4a", "wav", "aac", "aiff", "aif", "caf", "wma", "mka",
        "opus", "flac", "ogg", "oga", "amr", "ac3", "dts", "ape", "wv"
    )

    fun isAudioLike(kind: MediaKind, extension: String): Boolean {
        val ext = extension.lowercase(Locale.ROOT)
        return kind == MediaKind.AUDIO || (kind == MediaKind.VLC && ext in audioExtensions)
    }

    fun isVideoLike(kind: MediaKind, extension: String): Boolean =
        kind == MediaKind.VIDEO || (kind == MediaKind.VLC && !isAudioLike(kind, extension))

    fun includes(kind: MediaKind, extension: String, filter: MediaGalleryFilter): Boolean =
        when (filter) {
            MediaGalleryFilter.ALL -> true
            MediaGalleryFilter.IMAGES -> kind == MediaKind.IMAGE || kind == MediaKind.GIF
            MediaGalleryFilter.VIDEO -> isVideoLike(kind, extension)
            MediaGalleryFilter.AUDIO -> isAudioLike(kind, extension)
            MediaGalleryFilter.OTHER -> kind == MediaKind.OTHER
        }
}
