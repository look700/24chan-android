package app.chan24.android.presentation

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

data class ThreadMediaItem(
    val postNumber: Int,
    val file: MediaAttachment,
    val sourceBoardId: String? = null,
    val sourceThreadNumber: Int? = null,
    val sourceThreadTitle: String? = null,
    val localFilePath: String? = null
)

@androidx.media3.common.util.UnstableApi
@Composable
fun ThreadMediaViewer(
    items: List<ThreadMediaItem>,
    initialIndex: Int,
    boardId: String,
    repository: MediaRepository,
    savedMediaStore: SavedMediaStore,
    threadNumber: Int,
    threadTitle: String,
    allowSave: Boolean = true,
    allowPrefetch: Boolean = true,
    onDismiss: () -> Unit,
    onOpenPost: ((Int) -> Unit)? = null,
    onOpenMediaPost: ((ThreadMediaItem) -> Unit)? = null
) {
    if (items.isEmpty()) return
    val safeInitial = initialIndex.coerceIn(items.indices)
    // Keep pager identity compact: joining every path creates a large temporary string
    // whenever a library/gallery list is rebuilt.
    val pagerIdentity = remember(items) {
        items.fold(1) { hash, item ->
            var next = 31 * hash + item.sourceBoardId.orEmpty().hashCode()
            next = 31 * next + item.postNumber
            31 * next + item.file.path.hashCode()
        }
    }
    val pagerState = key(pagerIdentity, safeInitial) {
        rememberPagerState(initialPage = safeInitial, pageCount = { items.size })
    }
    val current = items.getOrNull(pagerState.currentPage)
    val currentBoardId = current?.sourceBoardId ?: boardId
    val scope = rememberCoroutineScope()
    var savingPath by remember { mutableStateOf<String?>(null) }
    var actionStatus by remember { mutableStateOf<Pair<String, String>?>(null) }
    var gallerySavingPath by remember { mutableStateOf<String?>(null) }
    var sharingPath by remember { mutableStateOf<String?>(null) }
    var pendingGalleryItem by remember { mutableStateOf<ThreadMediaItem?>(null) }
    val context = LocalContext.current

    fun startGallerySave(target: ThreadMediaItem) {
        scope.launch {
            gallerySavingPath = target.file.path
            try {
                saveMediaToGallery(context, target.sourceBoardId ?: boardId, target, repository)
                actionStatus = target.file.path to "Сохранено в галерею"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                actionStatus = target.file.path to "Не удалось сохранить в галерею"
            } finally {
                if (gallerySavingPath == target.file.path) gallerySavingPath = null
            }
        }
    }

    val galleryPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        pendingGalleryItem?.let { target ->
            pendingGalleryItem = null
            if (granted) startGallerySave(target)
            else actionStatus = target.file.path to "Нет разрешения на запись в память"
        }
    }

    fun requestGallerySave(target: ThreadMediaItem) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingGalleryItem = target
            galleryPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            startGallerySave(target)
        }
    }

    fun startShare(target: ThreadMediaItem) {
        scope.launch {
            sharingPath = target.file.path
            try {
                val (uri, mimeType) = prepareMediaShare(context, target.sourceBoardId ?: boardId, target, repository)
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newUri(context.contentResolver, "Медиа 24chan", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(
                    Intent.createChooser(sendIntent, "Поделиться медиа")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                actionStatus = target.file.path to "Открыто меню отправки"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                actionStatus = target.file.path to "Не удалось подготовить файл для отправки"
            } finally {
                if (sharingPath == target.file.path) sharingPath = null
            }
        }
    }
    var isZoomed by remember { mutableStateOf(false) }
    var dismissOffset by remember { mutableFloatStateOf(0f) }
    val dismissThreshold = with(LocalDensity.current) { 128.dp.toPx() }
    val dismissVelocityThreshold = with(LocalDensity.current) { 650.dp.toPx() }
    LaunchedEffect(pagerState.currentPage) {
        isZoomed = false
        dismissOffset = 0f
        actionStatus = null
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            Column(
                Modifier.fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .graphicsLayer {
                        translationY = dismissOffset
                        alpha = (1f - (abs(dismissOffset) / 760f).coerceIn(0f, 0.58f))
                    }
                    .pointerInput(isZoomed, dismissThreshold, dismissVelocityThreshold, onDismiss) {
                        if (isZoomed) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val velocityTracker = VelocityTracker()
                            velocityTracker.addPosition(down.uptimeMillis, down.position)
                            var totalY = 0f
                            var accepted = false
                            val dragStart = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
                                val singlePointer = currentEvent.changes.count { it.pressed } == 1
                                if (singlePointer && overSlop > 0f) {
                                    accepted = true
                                    totalY = overSlop
                                    dismissOffset = totalY
                                    change.consume()
                                }
                            }
                            if (dragStart == null || !accepted) {
                                dismissOffset = 0f
                            } else {
                                var tracking = true
                                while (tracking) {
                                    val event = awaitPointerEvent()
                                    if (event.changes.count { it.pressed } > 1) {
                                        dismissOffset = 0f
                                        break
                                    }
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    if (change.pressed) {
                                        totalY = (totalY + change.positionChange().y).coerceAtLeast(0f)
                                        dismissOffset = totalY
                                        change.consume()
                                    } else {
                                        val velocityY = velocityTracker.calculateVelocity().y
                                        if (totalY >= dismissThreshold || velocityY > dismissVelocityThreshold) onDismiss()
                                        else dismissOffset = 0f
                                        change.consume()
                                        tracking = false
                                    }
                                }
                                if (tracking) dismissOffset = 0f
                            }
                        }
                    }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 4.dp)
                        .heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            current?.file?.name.orEmpty(),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            "Пост №" + (current?.postNumber?.toString() ?: "") +
                                " · " + (pagerState.currentPage + 1) + " из " + items.size,
                            color = Color.LightGray,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    val viewerContext = LocalContext.current
                    val searchable = current?.file?.kind == MediaKind.IMAGE || current?.file?.kind == MediaKind.GIF
                    var searchMenu by remember { mutableStateOf(false) }
                    if (current != null) {
                        val activeItem = current
                        if (allowSave) {
                            IconButton(
                                enabled = savingPath != activeItem.file.path &&
                                    gallerySavingPath != activeItem.file.path && sharingPath != activeItem.file.path,
                                onClick = {
                                    scope.launch {
                                        savingPath = activeItem.file.path
                                        try {
                                            val didSave = savedMediaStore.save(
                                                activeItem.sourceBoardId ?: boardId,
                                                activeItem.sourceThreadNumber ?: threadNumber,
                                                activeItem.sourceThreadTitle ?: threadTitle,
                                                activeItem.postNumber, activeItem.file, repository
                                            )
                                            actionStatus = activeItem.file.path to if (didSave) "Добавлено в медиатеку" else "Уже сохранено в медиатеку"
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            actionStatus = activeItem.file.path to "Не удалось сохранить медиа"
                                        } finally {
                                            if (savingPath == activeItem.file.path) savingPath = null
                                        }
                                    }
                                }
                            ) {
                                if (savingPath == activeItem.file.path) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                                else Icon(Icons.Filled.Download, contentDescription = "Сохранить в медиатеку", tint = Color.White)
                            }
                        }
                        if (onOpenMediaPost != null || onOpenPost != null) {
                            IconButton(onClick = {
                                onDismiss()
                                onOpenMediaPost?.invoke(activeItem) ?: onOpenPost?.invoke(activeItem.postNumber)
                            }) {
                                Icon(Icons.Filled.Reply, contentDescription = "Перейти к посту", tint = Color.White)
                            }
                        }
                    }
                    if (searchable) {
                        Box {
                            TextButton(
                                onClick = { searchMenu = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) { Text("Поиск", color = Color.White) }
                            ModernDropdownMenu(expanded = searchMenu, onDismissRequest = { searchMenu = false }) {
                                ModernDropdownMenuItem(text = { Text("Найти похожее в Google") }, onClick = {
                                    searchMenu = false
                                    openReverseSearch(viewerContext, currentBoardId, current, google = true)
                                })
                                ModernDropdownMenuItem(text = { Text("Найти похожее в Яндексе") }, onClick = {
                                    searchMenu = false
                                    openReverseSearch(viewerContext, currentBoardId, current, google = false)
                                })
                            }
                        }
                    }
                    if (current != null) {
                        var actionsMenu by remember { mutableStateOf(false) }
                        IconButton(
                            enabled = gallerySavingPath != current.file.path && sharingPath != current.file.path,
                            onClick = { actionsMenu = true }
                        ) {
                            if (gallerySavingPath == current.file.path || sharingPath == current.file.path) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.MoreVert, contentDescription = "Действия с файлом", tint = Color.White)
                            }
                        }
                        ModernDropdownMenu(expanded = actionsMenu, onDismissRequest = { actionsMenu = false }) {
                            ModernDropdownMenuItem(
                                text = { Text("Поделиться / в Файлы") },
                                onClick = {
                                    actionsMenu = false
                                    startShare(current)
                                }
                            )
                            if (current.file.kind in setOf(MediaKind.IMAGE, MediaKind.GIF, MediaKind.VIDEO, MediaKind.VLC)) {
                                ModernDropdownMenuItem(
                                    text = { Text("Сохранить в галерею телефона") },
                                    onClick = {
                                        actionsMenu = false
                                        requestGallerySave(current)
                                    }
                                )
                            }
                        }
                    }
                }
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    userScrollEnabled = !isZoomed && items.size > 1,
                    beyondViewportPageCount = 1,
                    key = { index -> (items[index].sourceBoardId ?: boardId) + ":" + items[index].postNumber + ":" + items[index].file.path }
                ) { page ->
                    MediaViewerPage(
                        items[page].sourceBoardId ?: boardId,
                        items[page],
                        repository,
                        active = pagerState.currentPage == page,
                        allowPrefetch = allowPrefetch,
                        onZoomChanged = { zoomed ->
                            if (pagerState.currentPage == page) isZoomed = zoomed
                        }
                    )
                }
                actionStatus?.takeIf { it.first == current?.file?.path }?.let { status ->
                    Text(
                        status.second,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
                        color = Color.LightGray,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

@androidx.media3.common.util.UnstableApi
@Composable
private fun MediaViewerPage(
    boardId: String,
    item: ThreadMediaItem,
    repository: MediaRepository,
    active: Boolean,
    allowPrefetch: Boolean,
    onZoomChanged: (Boolean) -> Unit
) {
    when (item.file.kind) {
        MediaKind.IMAGE -> StaticImagePage(boardId, item, repository, active, allowPrefetch, onZoomChanged)
        MediaKind.GIF -> AnimatedGifPage(boardId, item, repository, active)
        MediaKind.VIDEO, MediaKind.VLC, MediaKind.AUDIO -> Media3PlayerPage(boardId, item, repository, active = active)
        MediaKind.OTHER -> MediaUnavailablePage("Предпросмотр этого формата не поддерживается.")
    }
}

@Composable
private fun StaticImagePage(
    boardId: String,
    item: ThreadMediaItem,
    repository: MediaRepository,
    active: Boolean,
    allowPrefetch: Boolean,
    onZoomChanged: (Boolean) -> Unit
) {
    var retry by remember(item.file.path) { mutableIntStateOf(0) }
    var bitmap by remember(item.file.path, item.localFilePath) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(item.file.path, item.localFilePath) { mutableStateOf(true) }
    var failed by remember(item.file.path, item.localFilePath) { mutableStateOf(false) }

    val shouldLoad = active || allowPrefetch
    LaunchedEffect(boardId, item.file.path, item.localFilePath, retry, shouldLoad) {
        if (!shouldLoad) {
            bitmap = null
            failed = false
            loading = false
            return@LaunchedEffect
        }
        loading = true
        failed = false
        bitmap = null
        try {
            val bytes = item.localFilePath?.let { path ->
                withContext(Dispatchers.IO) { File(path).takeIf { it.isFile }?.readBytes() }
            } ?: repository.loadOriginal(boardId, item.file.path)
            bitmap = withContext(Dispatchers.Default) { decodeViewerImage(bytes, 2048) }
            failed = bitmap == null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }

    var scale by remember(boardId, item.file.path) { mutableFloatStateOf(1f) }
    var offsetX by remember(boardId, item.file.path) { mutableFloatStateOf(0f) }
    var offsetY by remember(boardId, item.file.path) { mutableFloatStateOf(0f) }
    var viewportSize by remember(boardId, item.file.path) { mutableStateOf(IntSize.Zero) }

    // A page can remain composed while the pager moves away and back. Re-sync the
    // parent gesture lock when it becomes active again, otherwise a retained zoom
    // state can coexist with an enabled pager and the swipe-to-dismiss gesture.
    LaunchedEffect(active) {
        if (active) onZoomChanged(scale > 1.02f)
    }

    val transformState = rememberTransformableState { zoom, pan, _ ->
        val nextScale = (scale * zoom).coerceIn(1f, 6f)
        scale = nextScale
        val image = bitmap
        if (nextScale > 1f && viewportSize != IntSize.Zero && image != null) {
            // Clamp against the fitted bitmap, not the whole viewport: portrait
            // images otherwise get a much larger horizontal pan range than they need.
            val fitScale = minOf(
                viewportSize.width / image.width.toFloat(),
                viewportSize.height / image.height.toFloat()
            )
            val maxX = ((image.width * fitScale * nextScale - viewportSize.width) / 2f).coerceAtLeast(0f)
            val maxY = ((image.height * fitScale * nextScale - viewportSize.height) / 2f).coerceAtLeast(0f)
            // Compose reports the raw finger delta. A modest gain makes panning
            // feel responsive on high-density phones and when the image is deeply zoomed,
            // while the fitted-image bounds below still prevent exposing empty space.
            val panGain = 1.55f
            offsetX = (offsetX + pan.x * panGain).coerceIn(-maxX, maxX)
            offsetY = (offsetY + pan.y * panGain).coerceIn(-maxY, maxY)
        } else {
            offsetX = 0f
            offsetY = 0f
        }
        onZoomChanged(nextScale > 1.02f)
    }

    LaunchedEffect(viewportSize, scale, bitmap?.width, bitmap?.height) {
        val image = bitmap
        if (image != null && viewportSize != IntSize.Zero) {
            val fitScale = minOf(
                viewportSize.width / image.width.toFloat(),
                viewportSize.height / image.height.toFloat()
            )
            val maxX = ((image.width * fitScale * scale - viewportSize.width) / 2f).coerceAtLeast(0f)
            val maxY = ((image.height * fitScale * scale - viewportSize.height) / 2f).coerceAtLeast(0f)
            offsetX = offsetX.coerceIn(-maxX, maxX)
            offsetY = offsetY.coerceIn(-maxY, maxY)
        }
    }

    Box(
        Modifier.fillMaxSize().clipToBounds()
            .onSizeChanged { viewportSize = it },
        contentAlignment = Alignment.Center
    ) {
        when {
            bitmap != null -> Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = item.file.name,
                modifier = Modifier.fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offsetX
                        translationY = offsetY
                    }
                    .transformable(transformState, canPan = { scale > 1.02f })
                    .pointerInput(boardId, item.file.path) {
                        detectTapGestures(onDoubleTap = { tap ->
                            if (scale > 1.02f) {
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            } else {
                                // iOS: double-tap zooms to 3x around the tapped point.
                                scale = 3f
                                val image = bitmap
                                if (image != null && viewportSize != IntSize.Zero) {
                                    val fitScale = minOf(
                                        viewportSize.width / image.width.toFloat(),
                                        viewportSize.height / image.height.toFloat()
                                    )
                                    val maxX = ((image.width * fitScale * scale - viewportSize.width) / 2f)
                                        .coerceAtLeast(0f)
                                    val maxY = ((image.height * fitScale * scale - viewportSize.height) / 2f)
                                        .coerceAtLeast(0f)
                                    offsetX = ((viewportSize.width / 2f - tap.x) * (scale - 1f))
                                        .coerceIn(-maxX, maxX)
                                    offsetY = ((viewportSize.height / 2f - tap.y) * (scale - 1f))
                                        .coerceIn(-maxY, maxY)
                                } else {
                                    offsetX = 0f
                                    offsetY = 0f
                                }
                            }
                            onZoomChanged(scale > 1.02f)
                        })
                    },
                contentScale = ContentScale.Fit
            )
            loading -> CircularProgressIndicator(color = Color.White)
            failed -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Не удалось загрузить изображение", color = Color.White)
                OutlinedButton(onClick = { retry++ }) {
                    Text("Повторить", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun AnimatedGifPage(boardId: String, item: ThreadMediaItem, repository: MediaRepository, active: Boolean) {
    var retry by remember(item.file.path) { mutableIntStateOf(0) }
    var bytes by remember(item.file.path, item.localFilePath) { mutableStateOf<ByteArray?>(null) }
    var loading by remember(item.file.path) { mutableStateOf(true) }
    var failed by remember(item.file.path, item.localFilePath) { mutableStateOf(false) }
    LaunchedEffect(boardId, item.file.path, item.localFilePath, retry, active) {
        if (!active) {
            bytes = null
            loading = false
            return@LaunchedEffect
        }
        loading = true
        failed = false
        bytes = null
        try {
            bytes = item.localFilePath?.let { path ->
                withContext(Dispatchers.IO) { File(path).takeIf { it.isFile }?.readBytes() }
            } ?: repository.loadOriginal(boardId, item.file.path)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            bytes != null -> AsyncImage(
                model = bytes!!,
                contentDescription = item.file.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )
            loading -> CircularProgressIndicator(color = Color.White)
            failed -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Не удалось загрузить GIF", color = Color.White)
                OutlinedButton(onClick = { retry++ }) {
                    Text("Повторить", color = Color.White)
                }
            }
        }
    }
}

@UnstableApi
@Composable
fun ThreadInlineMediaPlayer(
    boardId: String,
    file: MediaAttachment,
    repository: MediaRepository,
    onOpenFullScreen: () -> Unit = {}
) {
    Media3PlayerPage(
        boardId, ThreadMediaItem(0, file), repository,
        inline = true, onOpenFullScreen = onOpenFullScreen
    )
}

@UnstableApi
@Composable
private fun Media3PlayerPage(
    boardId: String,
    item: ThreadMediaItem,
    repository: MediaRepository,
    inline: Boolean = false,
    active: Boolean = true,
    onOpenFullScreen: () -> Unit = {}
) {
    val context = LocalContext.current
    val settings = remember {
        context.getSharedPreferences("app-settings", android.content.Context.MODE_PRIVATE)
    }
    val muteByDefault = settings.getBoolean("muteVideosByDefault", false)
    val initialPlaybackSpeed = settings.getFloat("playbackSpeed", 1f).coerceIn(0.5f, 2f)
    var playbackSpeed by remember(item.file.path) { mutableFloatStateOf(initialPlaybackSpeed) }
    var muted by remember(item.file.path) { mutableStateOf(settings.getBoolean("playerMuted", false)) }
    var muteOverride by remember(item.file.path) { mutableStateOf(false) }
    var speedMenu by remember(item.file.path) { mutableStateOf(false) }
    var controlsVisible by remember(item.file.path) { mutableStateOf(true) }
    val effectiveMuted = (isVideoMedia(item.file.kind, item.file.extension) && muteByDefault && !muteOverride) || muted
    val uri = remember(boardId, item.file.path, item.localFilePath, repository) {
        item.localFilePath?.let { path ->
            File(path).takeIf { it.isFile }?.let(Uri::fromFile)
        } ?: repository.localOriginalFile(boardId, item.file.path)?.let { Uri.fromFile(it) }
            ?: repository.resolveMediaUrl(boardId, item.file.path)?.let(Uri::parse)
    }
    var retry by remember(item.file.path) { mutableIntStateOf(0) }
    var playbackError by remember(item.file.path) { mutableStateOf(false) }
    var playbackState by remember(item.file.path) { mutableIntStateOf(Player.STATE_IDLE) }
    var isPlaying by remember(item.file.path) { mutableStateOf(false) }
    var positionMs by remember(item.file.path) { mutableLongStateOf(0L) }
    var durationMs by remember(item.file.path) { mutableLongStateOf(0L) }
    var isSeeking by remember(item.file.path) { mutableStateOf(false) }
    var seekFraction by remember(item.file.path) { mutableFloatStateOf(0f) }

    // Resume position for long videos (iOS PlaybackMemory: >= 60 s, off in paranoia mode).
    val memory = remember { context.getSharedPreferences("playback-memory", android.content.Context.MODE_PRIVATE) }
    val memoryKey = "$boardId/${item.file.path}"
    val paranoiaMode = settings.getBoolean("paranoia", false) || settings.getBoolean("paranoia_cleanup_pending", false)
    val exoPlayer = remember(uri, retry, active) {
        if (uri == null || !active) null else {
            val httpFactory = OkHttpDataSource.Factory(repository.playbackCallFactory(boardId))
                .setUserAgent("24chan-android/0.1.0")
            val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
            val mediaSourceFactory = DefaultMediaSourceFactory(context)
                .setDataSourceFactory(dataSourceFactory)
            ExoPlayer.Builder(context).setMediaSourceFactory(mediaSourceFactory)
                .setAudioAttributes(
                    androidx.media3.common.AudioAttributes.Builder()
                        .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                        .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    true
                )
                .build().apply {
                    setMediaItem(MediaItem.fromUri(uri))
                    volume = if (effectiveMuted) 0f else 1f
                    setPlaybackParameters(PlaybackParameters(playbackSpeed))
                    if (!paranoiaMode) {
                        val saved = memory.getLong(memoryKey, 0L)
                        if (saved > 0L) seekTo(saved)
                    }
                    playWhenReady = !inline
                    prepare()
                }
        }
    }

    LaunchedEffect(exoPlayer) {
        val player = exoPlayer ?: return@LaunchedEffect
        while (true) {
            val duration = player.duration
            durationMs = if (duration > 0L) duration else 0L
            if (!isSeeking) positionMs = player.currentPosition.coerceAtLeast(0L)
            playbackState = player.playbackState
            isPlaying = player.isPlaying
            delay(200)
        }
    }

    LaunchedEffect(exoPlayer, playbackSpeed, effectiveMuted) {
        exoPlayer?.setPlaybackParameters(PlaybackParameters(playbackSpeed))
        exoPlayer?.volume = if (effectiveMuted) 0f else 1f
    }

    LaunchedEffect(controlsVisible, isPlaying, speedMenu) {
        if (controlsVisible && isPlaying && !speedMenu) {
            delay(2_800L)
            controlsVisible = false
        }
    }

    DisposableEffect(exoPlayer) {
        if (exoPlayer == null) onDispose { }
        else {
            val listener = object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    playbackError = true
                }
            }
            exoPlayer.addListener(listener)
            onDispose {
                if (!settings.getBoolean("paranoia", false) &&
                    !settings.getBoolean("paranoia_cleanup_pending", false) &&
                    isVideoMedia(item.file.kind, item.file.extension)) {
                    val duration = exoPlayer.duration
                    val position = exoPlayer.currentPosition
                    if (duration >= 60_000L && position > 3_000L && position < duration - 5_000L) {
                        memory.edit().putLong(memoryKey, position).apply()
                    } else {
                        memory.edit().remove(memoryKey).apply()
                    }
                }
                exoPlayer.removeListener(listener)
                exoPlayer.release()
            }
        }
    }

    if (inline) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (uri == null) {
                Text("Не удалось разрешить безопасный адрес файла.", color = Color.White)
            } else if (playbackError) {
                Text("Не удалось воспроизвести файл. Формат или кодек может не поддерживаться устройством.", color = Color.White)
                OutlinedButton(onClick = { playbackError = false; retry++ }) {
                    Text("Повторить", color = Color.White)
                }
            } else if (exoPlayer != null) {
                Box(Modifier.fillMaxWidth().height(220.dp)) {
                    AndroidView(
                        factory = { viewContext ->
                            PlayerView(viewContext).apply {
                                useController = true
                                player = exoPlayer
                            }
                        },
                        update = { it.player = exoPlayer },
                        modifier = Modifier.fillMaxSize()
                    )
                    Row(
                        Modifier.align(Alignment.TopEnd).padding(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = {
                                muteOverride = true
                                muted = !effectiveMuted
                                settings.edit().putBoolean("playerMuted", muted).apply()
                            },
                            modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape)
                        ) {
                            Icon(
                                if (effectiveMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                                contentDescription = if (effectiveMuted) "Включить звук" else "Выключить звук",
                                tint = Color.White
                            )
                        }
                        IconButton(
                            onClick = {
                                exoPlayer.pause()
                                onOpenFullScreen()
                            },
                            modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape)
                        ) {
                            Icon(Icons.Filled.Fullscreen, contentDescription = "Открыть на весь экран", tint = Color.White)
                        }
                    }
                }
            }
        }
        return
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (uri == null) {
            Text(
                "Не удалось разрешить безопасный адрес файла.",
                color = Color.White,
                modifier = Modifier.align(Alignment.Center)
            )
        } else if (playbackError) {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Не удалось воспроизвести файл. Формат или кодек может не поддерживаться устройством.",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedButton(onClick = { playbackError = false; retry++ }) {
                    Text("Повторить", color = Color.White)
                }
            }
        } else if (exoPlayer != null) {
            AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        setKeepContentOnPlayerReset(true)
                        player = exoPlayer
                    }
                },
                update = {
                    it.player = exoPlayer
                    it.useController = false
                    it.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                },
                modifier = Modifier.fillMaxSize()
            )

            Box(
                Modifier.fillMaxSize().pointerInput(item.file.path) {
                    detectTapGestures(onTap = { controlsVisible = !controlsVisible })
                }
            )

            if (item.file.kind == MediaKind.AUDIO) {
                Text(
                    "♫",
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.displayLarge
                )
            }
            if (playbackState == Player.STATE_BUFFERING) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.White,
                    strokeWidth = 2.5.dp
                )
            }
            if (controlsVisible && (!isPlaying || playbackState == Player.STATE_ENDED)) {
                IconButton(
                    onClick = {
                        if (playbackState == Player.STATE_ENDED) exoPlayer.seekTo(0L)
                        exoPlayer.play()
                    },
                    modifier = Modifier.align(Alignment.Center).size(68.dp)
                        .background(Color.Black.copy(alpha = 0.52f), CircleShape)
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = "Воспроизвести",
                        tint = Color.White,
                        modifier = Modifier.size(42.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = controlsVisible,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.90f))
                        )
                    )
                    .padding(start = 16.dp, end = 16.dp, top = 26.dp, bottom = 12.dp)
            ) {
                val fraction = if (durationMs > 0L) {
                    (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f
                Slider(
                    value = if (isSeeking) seekFraction else fraction,
                    onValueChange = {
                        seekFraction = it
                        isSeeking = true
                    },
                    onValueChangeFinished = {
                        if (durationMs > 0L) {
                            positionMs = (seekFraction * durationMs).toLong()
                            exoPlayer.seekTo(positionMs)
                        }
                        isSeeking = false
                    },
                    enabled = durationMs > 0L,
                    modifier = Modifier.fillMaxWidth().height(28.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = Color.White.copy(alpha = 0.34f)
                    )
                )
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        formatPlaybackTime(if (isSeeking) (seekFraction * durationMs).toLong() else positionMs),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(" / " + formatPlaybackTime(durationMs), color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = {
                            if (isPlaying) exoPlayer.pause() else {
                                if (playbackState == Player.STATE_ENDED) exoPlayer.seekTo(0L)
                                exoPlayer.play()
                            }
                        },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "Пауза" else "Воспроизвести",
                            tint = Color.White
                        )
                    }
                    IconButton(
                        onClick = {
                            muteOverride = true
                            muted = !effectiveMuted
                            settings.edit().putBoolean("playerMuted", muted).apply()
                        },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            if (effectiveMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                            contentDescription = if (effectiveMuted) "Включить звук" else "Выключить звук",
                            tint = Color.White
                        )
                    }
                    Box {
                        TextButton(
                            onClick = { speedMenu = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                playbackSpeed.toString().removeSuffix(".0") + "×",
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        ModernDropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                            listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { rate ->
                                ModernDropdownMenuItem(
                                    text = { Text(rate.toString().removeSuffix(".0") + "×") },
                                    onClick = {
                                        playbackSpeed = rate
                                        settings.edit().putFloat("playbackSpeed", rate).apply()
                                        speedMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

private fun formatPlaybackTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1_000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

@Composable
private fun MediaUnavailablePage(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(message, color = Color.White)
    }
}

private fun decodeViewerImage(bytes: ByteArray, maxDimension: Int): Bitmap? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sample = 1
    while (bounds.outWidth / sample > maxDimension ||
        bounds.outHeight / sample > maxDimension
    ) sample *= 2

    return BitmapFactory.decodeByteArray(
        bytes,
        0,
        bytes.size,
        BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
    )
}

/** Opens the public image URL in a reverse-image-search engine, matching the iOS viewer menu. */
private fun openReverseSearch(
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


private fun safeMediaFileName(rawName: String): String {
    val base = rawName.substringAfterLast('/').substringAfterLast('\\')
        .replace(Regex("[\\\\/:*?\\\"<>|]"), "_")
        .trim()
        .take(120)
    return base.ifBlank { "24chan-media" }
}

private fun mediaFileName(item: ThreadMediaItem): String {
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

private fun mediaMimeType(fileName: String, kind: MediaKind): String {
    val extension = fileName.substringAfterLast('.', "").lowercase()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: when (kind) {
        MediaKind.IMAGE -> "image/jpeg"
        MediaKind.GIF -> "image/gif"
        MediaKind.VIDEO, MediaKind.VLC -> "video/mp4"
        MediaKind.AUDIO -> "audio/mpeg"
        MediaKind.OTHER -> "application/octet-stream"
    }
}

private fun uniqueMediaFile(directory: File, fileName: String): File {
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

private suspend fun prepareMediaShare(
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
