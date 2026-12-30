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
    downloadManager: app.chan24.android.data.OfflineDownloadManager? = null,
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
                                            val sourceBoard = activeItem.sourceBoardId ?: boardId
                                            val sourceThread = activeItem.sourceThreadNumber ?: threadNumber
                                            val sourceTitle = activeItem.sourceThreadTitle ?: threadTitle
                                            val manager = downloadManager
                                            if (manager != null) {
                                                val queued = manager.startMediaDownload(
                                                    sourceBoard, sourceThread, sourceTitle,
                                                    activeItem.postNumber, activeItem.file, savedMediaStore
                                                )
                                                actionStatus = activeItem.file.path to
                                                    if (queued) "Добавлено в очередь загрузок" else "Уже сохранено или загружается"
                                            } else {
                                                val didSave = savedMediaStore.save(
                                                    sourceBoard, sourceThread, sourceTitle,
                                                    activeItem.postNumber, activeItem.file, repository
                                                )
                                                actionStatus = activeItem.file.path to
                                                    if (didSave) "Добавлено в медиатеку" else "Уже сохранено в медиатеку"
                                            }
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
internal fun MediaViewerPage(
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
internal fun StaticImagePage(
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
            // Decode saved/offline/disk-cached files directly. Reading a large local
            // original into a second ByteArray before decoding needlessly doubles peak
            // memory while the decoded Bitmap is being allocated.
            val localFile = item.localFilePath?.let(::File)?.takeIf { it.isFile }
                ?: withContext(Dispatchers.IO) { repository.localOriginalFile(boardId, item.file.path) }
            val localBitmap = localFile?.let { file ->
                withContext(Dispatchers.IO) { decodeViewerImage(file, 2048) }
            }
            bitmap = localBitmap ?: run {
                val bytes = repository.loadOriginal(boardId, item.file.path)
                withContext(Dispatchers.Default) { decodeViewerImage(bytes, 2048) }
            }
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
            offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
            offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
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
internal fun AnimatedGifPage(boardId: String, item: ThreadMediaItem, repository: MediaRepository, active: Boolean) {
    var retry by remember(item.file.path) { mutableIntStateOf(0) }
    var mediaFile by remember(item.file.path, item.localFilePath) { mutableStateOf<File?>(null) }
    var ownsTemporaryFile by remember(item.file.path, item.localFilePath) { mutableStateOf(false) }
    var loading by remember(item.file.path) { mutableStateOf(true) }
    var failed by remember(item.file.path, item.localFilePath) { mutableStateOf(false) }

    DisposableEffect(mediaFile, ownsTemporaryFile) {
        val fileToDelete = mediaFile.takeIf { ownsTemporaryFile }
        onDispose { fileToDelete?.delete() }
    }

    LaunchedEffect(boardId, item.file.path, item.localFilePath, retry, active) {
        mediaFile = null
        ownsTemporaryFile = false
        if (!active) {
            loading = false
            failed = false
            return@LaunchedEffect
        }
        loading = true
        failed = false
        try {
            val localFile = item.localFilePath?.let(::File)?.takeIf { it.isFile }
                ?: repository.localOriginalFile(boardId, item.file.path)
            if (localFile != null && localFile.isFile) {
                mediaFile = localFile
            } else {
                mediaFile = repository.downloadOriginalPreviewFile(boardId, item.file.path)
                ownsTemporaryFile = true
            }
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
            mediaFile != null -> AsyncImage(
                model = mediaFile,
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
                OutlinedButton(onClick = { retry++ }) { Text("Повторить", color = Color.White) }
            }
        }
    }
}
