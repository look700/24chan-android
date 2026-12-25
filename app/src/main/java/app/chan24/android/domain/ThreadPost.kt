package app.chan24.android.domain

enum class MediaKind { IMAGE, GIF, VIDEO, VLC, AUDIO, OTHER }

data class MediaAttachment(
    val path: String,
    val thumbnail: String = "",
    val name: String,
    /** API-reported size in KiB. */
    val sizeKb: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    val duration: String = ""
) {
    val id: String get() = path
    val extension: String get() = path.substringAfterLast('.', "").lowercase()

    val kind: MediaKind get() = when (extension) {
        "jpg", "jpeg", "png", "webp", "bmp", "heic", "heif", "avif", "tif", "tiff" -> MediaKind.IMAGE
        "gif" -> MediaKind.GIF
        "mp4", "mov", "m4v" -> MediaKind.VIDEO
        "webm", "mkv", "avi", "flv", "wmv", "ogv", "3gp", "3g2", "mpeg", "mpg",
        "m2v", "ts", "mts", "m2ts", "vob" -> MediaKind.VLC
        "mp3", "m4a", "wav", "aac", "aiff", "aif", "caf", "wma", "mka", "opus",
        "flac", "ogg", "oga", "amr", "ac3", "dts", "ape", "wv" -> MediaKind.AUDIO
        else -> MediaKind.OTHER
    }
}

data class ThreadPost(
    val number: Int,
    val subject: String = "",
    val name: String = "",
    val date: String = "",
    val timestamp: Long = 0,
    val plainText: String = "",
    /** Original server HTML is retained for rich rendering; never replace it with plainText. */
    val html: String = "",
    val isOriginalPost: Boolean = false,
    val references: List<Int> = emptyList(),
    val files: List<MediaAttachment> = emptyList(),
    val likes: Int? = null,
    val dislikes: Int? = null,
    val trip: String? = null,
    val posterId: String? = null,
    val countryCode: String? = null,
    val countryName: String? = null,
    val boardFlagCode: String? = null,
    val boardFlagName: String? = null,
    val capcode: String? = null,
    val iconPath: String? = null,
    val flagPath: String? = null
) {
    val id: Int get() = number

    val displayName: String?
        get() = name.trim().takeIf {
            it.isNotEmpty() && !it.equals("anonymous", ignoreCase = true) &&
                !it.equals("аноним", ignoreCase = true)
        }
}

data class ThreadSnapshot(
    val boardId: String,
    val threadNumber: Int,
    val posts: List<ThreadPost>,
    val fetchedAtEpochMillis: Long = 0
)
