package app.chan24.android.presentation

import app.chan24.android.data.SecurePrefs
import android.Manifest
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.runtime.*
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout
import coil3.compose.AsyncImage
import app.chan24.android.data.MediaRepository
import app.chan24.android.data.SavedMediaStore
import app.chan24.android.domain.MediaAttachment
import app.chan24.android.domain.MediaKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
internal fun MediaUnavailablePage(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(message, color = Color.White)
    }
}

internal fun viewerImageSampleSize(width: Int, height: Int, maxDimension: Int): Int {
    if (width <= 0 || height <= 0 || maxDimension <= 0) return 1
    var sample = 1
    while ((width / sample > maxDimension || height / sample > maxDimension) &&
        sample <= (1 shl 29)
    ) {
        sample *= 2
    }
    return sample
}

internal fun decodeViewerImage(bytes: ByteArray, maxDimension: Int): Bitmap? {
    if (bytes.isEmpty() || maxDimension <= 0) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    return BitmapFactory.decodeByteArray(
        bytes,
        0,
        bytes.size,
        BitmapFactory.Options().apply {
            inSampleSize = viewerImageSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
    )
}

internal fun decodeViewerImage(file: File, maxDimension: Int): Bitmap? {
    if (!file.isFile || maxDimension <= 0) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    return BitmapFactory.decodeFile(
        file.absolutePath,
        BitmapFactory.Options().apply {
            inSampleSize = viewerImageSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
    )
}

/** Opens the public image URL in a reverse-image-search engine, matching the iOS viewer menu. */
internal fun openReverseSearch(
    context: android.content.Context,
    boardId: String,
    item: ThreadMediaItem?,
    google: Boolean
) {
    val imageUrl = item?.let { app.chan24.android.data.MediaUrlResolver.resolve(boardId, it.file.path) } ?: return
    val target = if (google) {
        Uri.parse("https://lens.google.com/upload").buildUpon()
            .appendQueryParameter("url", imageUrl.toString())
    } else {
        Uri.parse("https://yandex.com/images/search").buildUpon()
            .appendQueryParameter("rpt", "imageview")
            .appendQueryParameter("url", imageUrl.toString())
    }.build()
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}


internal fun safeMediaFileName(rawName: String): String {
    val base = rawName.substringAfterLast('/').substringAfterLast('\\')
        .replace(Regex("[\\\\/:*?\\\"<>|]"), "_")
        .trim()
        .take(120)
    return base.ifBlank { "24chan-media" }
}

internal fun mediaFileName(item: ThreadMediaItem): String {
    val safe = safeMediaFileName(item.file.name)
    if (safe.substringAfterLast('.', "").isNotBlank()) return safe
    val extension = when (item.file.kind) {
        MediaKind.IMAGE -> "jpg"
        MediaKind.GIF -> "gif"
        MediaKind.VIDEO, MediaKind.VLC -> "mp4"
        MediaKind.AUDIO -> "mp3"
        MediaKind.OTHER -> "bin"
    }
    return "$safe.$extension"
}

internal fun mediaMimeType(fileName: String, kind: MediaKind): String {
    val extension = fileName.substringAfterLast('.', "").lowercase()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: when (kind) {
        MediaKind.IMAGE -> "image/jpeg"
        MediaKind.GIF -> "image/gif"
        MediaKind.VIDEO, MediaKind.VLC -> "video/mp4"
        MediaKind.AUDIO -> "audio/mpeg"
        MediaKind.OTHER -> "application/octet-stream"
    }
}

internal fun uniqueMediaFile(directory: File, fileName: String): File {
    val initial = File(directory, fileName)
    if (!initial.exists()) return initial
    val extension = initial.extension
    val base = initial.nameWithoutExtension
    val uniqueName = if (extension.isBlank()) {
        "${base}_${System.currentTimeMillis()}"
    } else {
        "${base}_${System.currentTimeMillis()}.$extension"
    }
    return File(directory, uniqueName)
}

suspend fun saveMediaToGallery(
    context: Context,
    boardId: String,
    item: ThreadMediaItem,
    repository: MediaRepository
) = withContext(Dispatchers.IO) {
    val isImage = item.file.kind == MediaKind.IMAGE || item.file.kind == MediaKind.GIF
    val isVideo = item.file.kind == MediaKind.VIDEO || item.file.kind == MediaKind.VLC
    if (!isImage && !isVideo) throw IOException("Этот формат нельзя сохранить в галерею")
    val bytes = item.localFilePath?.let { path ->
        File(path).takeIf { it.isFile }?.readBytes()
    } ?: repository.loadOriginal(boardId, item.file.path)
    if (bytes.isEmpty()) throw IOException("Пустой файл")
    val fileName = mediaFileName(item)
    val mimeType = mediaMimeType(fileName, item.file.kind)
    val resolver = context.contentResolver

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val collection = if (isImage) MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val relativePath = if (isImage) {
            "${Environment.DIRECTORY_PICTURES}/24chan"
        } else {
            "${Environment.DIRECTORY_MOVIES}/24chan"
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("Не удалось создать файл в галерее")
        try {
            val output = resolver.openOutputStream(uri, "w") ?: throw IOException("Не удалось открыть файл галереи")
            output.use { it.write(bytes) }
            val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            if (resolver.update(uri, ready, null, null) <= 0) throw IOException("Не удалось завершить сохранение")
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            throw error
        }
    } else {
        @Suppress("DEPRECATION")
        val publicDirectory = Environment.getExternalStoragePublicDirectory(
            if (isImage) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_MOVIES
        )
        val directory = File(publicDirectory, "24chan")
        if (!directory.exists() && !directory.mkdirs()) throw IOException("Не удалось создать папку галереи")
        val target = uniqueMediaFile(directory, fileName)
        try {
            target.outputStream().use { it.write(bytes) }
        } catch (error: Exception) {
            target.delete()
            throw error
        }
        MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mimeType), null)
    }
}

internal suspend fun prepareMediaShare(
    context: Context,
    boardId: String,
    item: ThreadMediaItem,
    repository: MediaRepository
): Pair<Uri, String> = withContext(Dispatchers.IO) {
    val bytes = item.localFilePath?.let { path ->
        File(path).takeIf { it.isFile }?.readBytes()
    } ?: repository.loadOriginal(boardId, item.file.path)
    if (bytes.isEmpty()) throw IOException("Пустой файл")
    val fileName = mediaFileName(item)
    val directory = File(context.cacheDir, "shared-media")
    if (!directory.exists() && !directory.mkdirs()) throw IOException("Не удалось подготовить временную папку")
    val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
    directory.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
    val target = uniqueMediaFile(directory, fileName)
    try {
        target.outputStream().use { it.write(bytes) }
    } catch (error: Exception) {
        target.delete()
        throw error
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
    uri to mediaMimeType(fileName, item.file.kind)
}
