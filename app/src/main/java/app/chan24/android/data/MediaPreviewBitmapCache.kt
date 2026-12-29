package app.chan24.android.presentation

import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import java.io.File
import app.chan24.android.domain.MediaKind

/** Small process-wide cache for decoded previews; raw media bytes have a separate cache. */
internal object MediaPreviewBitmapCache {
    private const val MAX_BYTES = 12 * 1024 * 1024
    private val cache = object : LruCache<String, Bitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            value.allocationByteCount.coerceAtLeast(value.byteCount)
    }

    fun get(key: String): Bitmap? = cache.get(key)?.takeUnless { it.isRecycled }

    fun put(key: String, bitmap: Bitmap) {
        if (!bitmap.isRecycled) cache.put(key, bitmap)
    }

    fun trimToSize(bytes: Int) = cache.trimToSize(bytes.coerceIn(0, MAX_BYTES))

    fun clear() = cache.evictAll()
}

internal fun isVideoMedia(kind: MediaKind, extension: String): Boolean =
    MediaGalleryFilterPolicy.isVideoLike(kind, extension)

/** Uses Android's thumbnail path instead of decoding a full-resolution video frame. */
internal object VideoPosterFactory {
    /**
     * Decodes a poster directly from downloaded bytes. This deliberately avoids a
     * temporary file so previews still work when persistent media caching is disabled.
     */
    fun create(bytes: ByteArray, maxDimension: Int): Bitmap? {
        if (bytes.isEmpty() || maxDimension <= 0 || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        val retriever = MediaMetadataRetriever()
        val frame = try {
            retriever.setDataSource(object : MediaDataSource() {
                override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                    if (position < 0 || position >= bytes.size) return -1
                    val start = position.toInt()
                    val count = minOf(size, bytes.size - start)
                    bytes.copyInto(buffer, offset, start, start + count)
                    return count
                }

                override fun getSize(): Long = bytes.size.toLong()

                override fun close() = Unit
            })
            val scaled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                runCatching {
                    retriever.getScaledFrameAtTime(
                        -1L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        maxDimension,
                        maxDimension
                    )
                }.getOrNull()
            } else {
                null
            }
            scaled ?: retriever.getFrameAtTime(-1L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?.let { scaleToFit(it, maxDimension) }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        } ?: return null
        return scaleToFit(frame, maxDimension)
    }

    private fun scaleToFit(frame: Bitmap, maxDimension: Int): Bitmap {
        val largest = maxOf(frame.width, frame.height)
        if (largest <= maxDimension) return frame
        val scale = maxDimension.toFloat() / largest
        return Bitmap.createScaledBitmap(
            frame,
            (frame.width * scale).toInt().coerceAtLeast(1),
            (frame.height * scale).toInt().coerceAtLeast(1),
            true
        ).also { if (it !== frame) frame.recycle() }
    }

    @Suppress("DEPRECATION")
    fun create(file: File, maxDimension: Int): Bitmap? {
        if (!file.isFile || maxDimension <= 0) return null
        val frame = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ThumbnailUtils.createVideoThumbnail(file, Size(maxDimension, maxDimension), null)
            } else {
                ThumbnailUtils.createVideoThumbnail(
                    file.absolutePath,
                    MediaStore.Images.Thumbnails.MINI_KIND
                )
            }
        } catch (_: Exception) {
            null
        } ?: return null

        return scaleToFit(frame, maxDimension)
    }
}
