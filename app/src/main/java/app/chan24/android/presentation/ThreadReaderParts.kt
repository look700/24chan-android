@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.chan24.android.presentation

import app.chan24.android.data.SecurePrefs
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowUp

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.content.Intent
import android.net.Uri
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.draw.blur
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import app.chan24.android.domain.ThreadPost
import app.chan24.android.domain.MediaKind
import app.chan24.android.data.MediaRepository
import app.chan24.android.data.ContentFilterStore
import app.chan24.android.data.ContentFilterEvaluator
import app.chan24.android.data.ThreadLibraryStore
import app.chan24.android.data.ThreadCollectionsStore
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.util.Date
import java.util.Locale
import java.text.SimpleDateFormat

@Composable
internal fun MediaThumbnail(
    boardId: String,
    file: app.chan24.android.domain.MediaAttachment,
    repository: MediaRepository,
    expanded: Boolean,
    thumbSize: Int,
    blur: Boolean,
    square: Boolean = false,
    fillBounds: Boolean = false,
    crop: Boolean = false,
    onClick: () -> Unit
) {
    val isVideo = isVideoMedia(file.kind, file.extension)
    val imagePath = file.thumbnail.ifBlank { file.path }
    val displaySize = if (fillBounds) maxOf(thumbSize, 640) else if (expanded) maxOf(thumbSize, 320) else thumbSize
    val maxDimensionPx = with(LocalDensity.current) { displaySize.dp.roundToPx() }
    val cacheKey = if (isVideo && file.thumbnail.isBlank()) {
        "video:$boardId:${file.path}:$maxDimensionPx"
    } else {
        "image:$boardId:$imagePath:$maxDimensionPx"
    }
    val bitmap by produceState<android.graphics.Bitmap?>(null, cacheKey, repository) {
        val cached = MediaPreviewBitmapCache.get(cacheKey)
        if (cached != null) {
            value = cached
            return@produceState
        }
        value = try {
            val decoded = if (isVideo) {
                if (file.thumbnail.isBlank()) {
                    val localFile = withContext(kotlinx.coroutines.Dispatchers.IO) {
                        repository.localOriginalFile(boardId, file.path)
                    }
                    if (localFile != null) {
                        withContext(kotlinx.coroutines.Dispatchers.IO) {
                            VideoPosterFactory.create(localFile, maxDimensionPx)
                        }
                    } else {
                        val temporary = repository.downloadOriginalPreviewFile(boardId, file.path)
                        try {
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                VideoPosterFactory.create(temporary, maxDimensionPx)
                            }
                        } finally {
                            temporary.delete()
                        }
                    }
                } else {
                    val thumbnailBytes = try {
                        repository.loadThumbnail(boardId, imagePath)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                    val thumbnailBitmap = thumbnailBytes?.let { bytes ->
                        withContext(kotlinx.coroutines.Dispatchers.Default) {
                            decodeThumbnail(bytes, maxDimensionPx)
                        }
                    }
                    thumbnailBitmap ?: repository.loadOriginal(boardId, file.path).let { bytes ->
                        withContext(kotlinx.coroutines.Dispatchers.IO) {
                            VideoPosterFactory.create(bytes, maxDimensionPx)
                        }
                    }
                }
            } else {
                val bytes = repository.loadThumbnail(boardId, imagePath)
                withContext(kotlinx.coroutines.Dispatchers.Default) {
                    decodeThumbnail(bytes, maxDimensionPx)
                }
            }
            decoded?.also { MediaPreviewBitmapCache.put(cacheKey, it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = file.name,
            modifier = (when {
                fillBounds -> Modifier.fillMaxSize()
                square -> Modifier.size(displaySize.dp)
                else -> Modifier.sizeIn(maxWidth = displaySize.dp, maxHeight = displaySize.dp)
            }).then(if (blur) Modifier.blur(14.dp) else Modifier)
                .clickable(onClick = onClick),
            contentScale = if (crop || square) androidx.compose.ui.layout.ContentScale.Crop else androidx.compose.ui.layout.ContentScale.Fit
        )
    } else {
        Surface(
            modifier = (if (fillBounds) Modifier.fillMaxSize() else Modifier.size(displaySize.dp))
                .clickable(onClick = onClick),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                Text(if (isVideo) "Видео" else if (file.kind == MediaKind.AUDIO || file.kind == MediaKind.VLC) "Аудио" else "Миниатюра", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}



internal fun formatPostDate(post: ThreadPost, relative: Boolean, dateUS: Boolean): String {
    if (post.timestamp <= 0L) return post.date
    val millis = if (post.timestamp < 10_000_000_000L) post.timestamp * 1000L else post.timestamp
    if (relative) {
        return android.text.format.DateUtils.getRelativeTimeSpanString(
            millis, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS
        ).toString()
    }
    val pattern = if (dateUS) "MM/dd/yyyy, h:mm a" else "dd.MM.yyyy, HH:mm"
    return SimpleDateFormat(pattern, if (dateUS) Locale.US else Locale.getDefault()).format(Date(millis))
}

internal fun decodeThumbnail(bytes: ByteArray, maxDimensionPx: Int): android.graphics.Bitmap? {
    if (maxDimensionPx <= 0 || bytes.isEmpty()) return null
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    while (bounds.outWidth / sampleSize > maxDimensionPx * 2 ||
        bounds.outHeight / sampleSize > maxDimensionPx * 2
    ) {
        sampleSize *= 2
    }
    val options = android.graphics.BitmapFactory.Options().apply {
        inJustDecodeBounds = false
        inSampleSize = sampleSize
        inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
    }
    return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}



/** Two-letter ISO country code to a flag emoji (regional indicators); null for XX or invalid codes. */
internal fun countryFlagEmoji(code: String?): String? {
    val value = code?.trim().orEmpty()
    if (value.length != 2 || value.equals("XX", ignoreCase = true)) return null
    if (!value.all { it in 'A'..'Z' || it in 'a'..'z' }) return null
    val upper = value.uppercase()
    return String(Character.toChars(0x1F1E6 + (upper[0] - 'A'))) + String(Character.toChars(0x1F1E6 + (upper[1] - 'A')))
}



/** 2ch reactions: shown only where the server returns counters; the chosen side is kept locally to block repeat votes (iOS PostReactions). */
@Composable
internal fun PostReactions(boardId: String, post: ThreadPost, fontSize: Float) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember { SecurePrefs.open(context, "reaction-votes") }
    val api = remember { sharedVoteApi(context) }
    val key = "$boardId/${post.number}"
    val paranoia = SecurePrefs.open(context, "app-settings").getBoolean("paranoia", false)
    var likes by remember(key, post.likes) { mutableIntStateOf((post.likes ?: 0).coerceAtLeast(0)) }
    var dislikes by remember(key, post.dislikes) { mutableIntStateOf((post.dislikes ?: 0).coerceAtLeast(0)) }
    var voted by remember(key) { mutableStateOf(store.getString(key, null)) }
    var pending by remember(key) { mutableStateOf(false) }
    var notice by remember(key) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun send(side: String) {
        if (pending || voted != null) return
        pending = true; notice = null
        scope.launch {
            try {
                when (val result = api.vote(boardId, post.number, side == "dislike")) {
                    is app.chan24.android.data.PostingApi.VoteResult.Accepted -> {
                        voted = side
                        if (!paranoia) store.edit().putString(key, side).apply()
                        if (side == "like") likes++ else dislikes++
                    }
                    is app.chan24.android.data.PostingApi.VoteResult.AlreadyVoted -> {
                        voted = "unknown"
                        if (!paranoia) store.edit().putString(key, "unknown").apply()
                        notice = "Голос уже был учтён сервером."
                    }
                    is app.chan24.android.data.PostingApi.VoteResult.Rejected -> notice = result.message
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                notice = error.message ?: "Не удалось отправить голос."
            } finally { pending = false }
        }
    }
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("like" to likes, "dislike" to dislikes).forEach { (side, count) ->
                val tint = when {
                    voted == side && side == "like" -> androidx.compose.ui.graphics.Color(0xFF2E7D32)
                    voted == side -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Row(
                    Modifier.clickable(enabled = !pending && voted == null) { send(side) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (side == "like") androidx.compose.material.icons.Icons.Filled.ThumbUp else androidx.compose.material.icons.Icons.Filled.ThumbDown,
                        contentDescription = if (side == "like") "Нравится" else "Не нравится",
                        tint = tint, modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(count.toString(), style = MaterialTheme.typography.labelSmall.copy(fontSize = fontSize.sp), color = tint)
                }
            }
            if (pending) CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
        }
        notice?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Volatile private var voteApiInstance: app.chan24.android.data.PostingApi? = null
/** One OkHttp client for all reaction buttons instead of one per post card. */
internal fun sharedVoteApi(context: android.content.Context): app.chan24.android.data.PostingApi =
    voteApiInstance ?: app.chan24.android.data.PostingApi(context.applicationContext).also { voteApiInstance = it }

