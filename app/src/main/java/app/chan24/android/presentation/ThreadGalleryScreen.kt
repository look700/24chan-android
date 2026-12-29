package app.chan24.android.presentation

import android.Manifest
import android.content.ContentValues
import android.graphics.BitmapFactory
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import app.chan24.android.data.MediaRepository
import app.chan24.android.data.SavedMediaStore
import app.chan24.android.domain.MediaKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale

private data class GalleryDisplayData(val displayed: List<GalleryCell>, val savable: List<GalleryCell>)

private data class GalleryCell(val originalIndex: Int, val item: ThreadMediaItem) {
    val key: String get() = item.postNumber.toString() + ":" + item.file.path
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadGalleryScreen(
    mediaItems: List<ThreadMediaItem>,
    boardId: String,
    threadNumber: Int,
    threadTitle: String,
    expanded: Boolean,
    repository: MediaRepository,
    savedMediaStore: SavedMediaStore,
    onOpenMedia: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val galleryGridState = rememberLazyGridState()
    val metrics = LocalReaderMetrics.current
    var filter by remember { mutableStateOf(MediaGalleryFilter.ALL) }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var filterMenu by remember { mutableStateOf(false) }
    var saveMenuExpanded by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var saveJob by remember { mutableStateOf<Job?>(null) }
    var pendingDeviceItems by remember { mutableStateOf<List<GalleryCell>>(emptyList()) }

    val galleryData by produceState(
        initialValue = GalleryDisplayData(emptyList(), emptyList()),
        mediaItems,
        filter
    ) {
        value = withContext(Dispatchers.Default) {
            val displayed = mediaItems.mapIndexedNotNull { index, item ->
                if (MediaGalleryFilterPolicy.includes(item.file.kind, item.file.extension, filter)) GalleryCell(index, item) else null
            }
            GalleryDisplayData(displayed, displayed.filter { it.item.file.kind != MediaKind.OTHER })
        }
    }
    val displayed = galleryData.displayed
    val savable = galleryData.savable
    val selectedCells by produceState(
        initialValue = emptyList<GalleryCell>(),
        displayed,
        selected
    ) {
        value = withContext(Dispatchers.Default) {
            displayed.filter { it.key in selected }
        }
    }

    suspend fun saveToLibrary(cells: List<GalleryCell>) {
        val valid = cells.filter { it.item.file.kind != MediaKind.OTHER }
        if (valid.isEmpty()) {
            status = "Нет файлов для сохранения в медиатеку."
            return
        }
        saving = true
        var saved = 0
        var failed = 0
        try {
            valid.forEachIndexed { index, cell ->
                status = "Сохраняю в медиатеку ${index + 1} из ${valid.size}…"
                try {
                    savedMediaStore.save(
                        boardId, threadNumber, threadTitle,
                        cell.item.postNumber, cell.item.file, repository
                    )
                    saved++
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed++
                }
            }
        } finally {
            saving = false
        }
        selected = emptySet()
        selecting = false
        status = "В медиатеку сохранено: $saved из ${valid.size}" +
            if (failed > 0) " · ошибок: $failed" else ""
    }

    suspend fun saveToDevice(cells: List<GalleryCell>) {
        val valid = cells.filter { it.item.file.kind != MediaKind.OTHER }
        if (valid.isEmpty()) {
            status = "Нет поддерживаемых файлов для сохранения."
            return
        }
        saving = true
        var saved = 0
        var failed = 0
        try {
            valid.forEachIndexed { index, cell ->
                status = "Сохраняю в галерею ${index + 1} из ${valid.size}…"
                try {
                    saveGalleryItemToDevice(context, boardId, cell.item, repository)
                    saved++
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed++
                }
            }
        } finally {
            saving = false
        }
        selected = emptySet()
        selecting = false
        status = "В галерею устройства сохранено: $saved из ${valid.size}" +
            if (failed > 0) " · ошибок: $failed" else ""
    }

    fun launchSave(operation: suspend () -> Unit) {
        if (saving) return
        saveJob = scope.launch {
            try {
                operation()
            } catch (cancelled: CancellationException) {
                status = "Сохранение отменено."
            } finally {
                saving = false
                saveJob = null
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val queued = pendingDeviceItems
        pendingDeviceItems = emptyList()
        if (granted && queued.isNotEmpty()) {
            launchSave { saveToDevice(queued) }
        } else if (!granted) status = "Разрешите доступ к хранилищу, чтобы сохранить файлы на устройство."
    }

    fun requestDeviceSave(cells: List<GalleryCell>) {
        if (Build.VERSION.SDK_INT <= 28 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingDeviceItems = cells
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            launchSave { saveToDevice(cells) }
        }
    }

    fun cancelSave() {
        pendingDeviceItems = emptyList()
        saveJob?.cancel()
        if (saveJob == null) {
            saving = false
            status = "Сохранение отменено."
        } else {
            status = "Отменяю сохранение…"
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            if (selecting) "Выбрано: ${selected.size} · файлов: ${displayed.size}"
                            else "Файлы: ${displayed.size} / ${mediaItems.size}",
                            maxLines = 1
                        )
                    },
                    navigationIcon = {
                        Box {
                            TextButton(onClick = { saveMenuExpanded = true }) {
                                Text("Сохранить")
                                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
                            }
                            ModernDropdownMenu(
                                expanded = saveMenuExpanded,
                                onDismissRequest = { saveMenuExpanded = false }
                            ) {
                                if (saving) {
                                    ModernDropdownMenuItem(
                                        text = { Text("Отменить сохранение", color = MaterialTheme.colorScheme.error) },
                                        onClick = { saveMenuExpanded = false; cancelSave() }
                                    )
                                } else {
                                    ModernDropdownMenuItem(
                                        text = { Text(if (selecting) "Выбранное в медиатеку (${selectedCells.size})" else "Все в медиатеку (${savable.size})") },
                                        enabled = if (selecting) selectedCells.isNotEmpty() else savable.isNotEmpty(),
                                        onClick = {
                                            val targets = if (selecting) selectedCells else savable
                                            saveMenuExpanded = false
                                            launchSave { saveToLibrary(targets) }
                                        }
                                    )
                                    ModernDropdownMenuItem(
                                        text = { Text(if (selecting) "Выбранное в галерею телефона (${selectedCells.size})" else "Все в галерею телефона (${savable.size})") },
                                        enabled = if (selecting) selectedCells.isNotEmpty() else savable.isNotEmpty(),
                                        onClick = {
                                            val targets = if (selecting) selectedCells else savable
                                            saveMenuExpanded = false
                                            requestDeviceSave(targets)
                                        }
                                    )
                                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                    ModernDropdownMenuItem(
                                        text = { Text(if (selecting) "Снять выбор" else "Выбрать файлы") },
                                        onClick = {
                                            selecting = !selecting
                                            selected = emptySet()
                                            saveMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        Box {
                            IconButton(onClick = { filterMenu = true }) {
                                Icon(Icons.Filled.FilterList, contentDescription = "Фильтры")
                            }
                            ModernDropdownMenu(
                                expanded = filterMenu,
                                onDismissRequest = { filterMenu = false }
                            ) {
                                MediaGalleryFilter.entries.forEach { option ->
                                    ModernDropdownMenuItem(
                                        text = { Text(option.title) },
                                        trailingIcon = {
                                            if (filter == option) Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        },
                                        onClick = { filter = option; selected = emptySet(); filterMenu = false }
                                    )
                                }
                            }
                        }
                        if (selecting) {
                            TextButton(onClick = {
                                selecting = false
                                selected = emptySet()
                            }) { Text("Готово") }
                        }
                    }
                )
                if (displayed.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Нет файлов этого типа", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyVerticalGrid(
                        state = galleryGridState,
                        columns = if (expanded) GridCells.Fixed(1) else GridCells.Adaptive(minSize = maxOf(88, metrics.thumbSize).dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(displayed, key = { it.key }) { cell ->
                            val file = cell.item.file
                            val isVideo = isVideoMedia(file.kind, file.extension)
                            // Videos can generate their poster from the original when no server
                            // thumbnail is supplied; don't replace those tiles with a placeholder.
                            val hasThumbnail = file.kind == MediaKind.IMAGE || file.kind == MediaKind.GIF || isVideo
                            val tileAspect = if (expanded && file.width > 0 && file.height > 0) {
                                (file.width.toFloat() / file.height.toFloat()).coerceIn(0.45f, 2.4f)
                            } else 1f
                            Card(modifier = Modifier.fillMaxWidth().aspectRatio(tileAspect)) {
                                Box(Modifier.fillMaxSize()) {
                                    Box(
                                        Modifier.fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.035f))
                                    ) {
                                        if (hasThumbnail) {
                                            GalleryThumbnail(
                                                boardId = boardId,
                                                item = cell.item,
                                                repository = repository,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                Text(
                                                    when (file.kind) {
                                                        MediaKind.AUDIO -> "AUDIO"
                                                        MediaKind.VIDEO -> "VIDEO"
                                                        MediaKind.VLC -> if (isVideo) "VIDEO" else "AUDIO"
                                                        else -> "FILE"
                                                    },
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                    Box(
                                        Modifier.fillMaxSize().clickable {
                                            if (selecting) {
                                                selected = if (cell.key in selected) selected - cell.key else selected + cell.key
                                            } else {
                                                onOpenMedia(cell.originalIndex)
                                            }
                                        }
                                    )
                                    if (isVideo) {
                                        Box(
                                            Modifier.align(Alignment.Center).size(34.dp)
                                                .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(50)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("▶", color = Color.White)
                                        }
                                    }
                                    if (selecting) {
                                        Checkbox(
                                            checked = cell.key in selected,
                                            onCheckedChange = { checked ->
                                                selected = if (checked) selected + cell.key else selected - cell.key
                                            },
                                            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    FastScrollArrows(galleryGridState)
                    }
                }
                if (selecting) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Start
                    ) {
                        TextButton(onClick = {
                            selected = if (selected.size == savable.size) emptySet() else savable.map { it.key }.toSet()
                        }) { Text(if (selected.size == savable.size) "Снять выбор" else "Выбрать все") }
                    }
                }
                status?.let {
                    Text(it, Modifier.fillMaxWidth().padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun GalleryThumbnail(
    boardId: String,
    item: ThreadMediaItem,
    repository: MediaRepository,
    modifier: Modifier = Modifier
) {
    val file = item.file
    val isVideo = isVideoMedia(file.kind, file.extension)
    val isAudio = file.kind == MediaKind.AUDIO || (file.kind == MediaKind.VLC && !isVideo)
    val path = if (isVideo) file.thumbnail else file.thumbnail.ifBlank { file.path }
    val cacheKey = if (isVideo && path.isBlank()) {
        "video:$boardId:${file.path}:720"
    } else {
        "image:$boardId:$path:720"
    }
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null, key1 = cacheKey) {
        val cached = MediaPreviewBitmapCache.get(cacheKey)
        if (cached != null) {
            value = cached.asImageBitmap()
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            try {
                val bitmap = if (isVideo && path.isBlank()) {
                    val localOriginal = repository.localOriginalFile(boardId, file.path)
                    if (localOriginal != null) {
                        VideoPosterFactory.create(localOriginal, 720)
                    } else {
                        repository.loadOriginal(boardId, file.path).let { bytes ->
                            VideoPosterFactory.create(bytes, 720)
                        }
                    }
                } else if (isVideo) {
                    val thumbnailBytes = try {
                        repository.loadThumbnail(boardId, path)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                    val decodedThumbnail = thumbnailBytes?.let { bytes ->
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        val maxDimension = maxOf(bounds.outWidth, bounds.outHeight)
                        val sample = if (maxDimension > 1440) (maxDimension / 1440).coerceAtLeast(1) else 1
                        BitmapFactory.decodeByteArray(
                            bytes, 0, bytes.size,
                            BitmapFactory.Options().apply { inSampleSize = sample }
                        )
                    }
                    decodedThumbnail ?: repository.loadOriginal(boardId, file.path).let { original ->
                        VideoPosterFactory.create(original, 720)
                    }
                } else {
                    val bytes = repository.loadThumbnail(boardId, path)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    val maxDimension = maxOf(bounds.outWidth, bounds.outHeight)
                    val sample = if (maxDimension > 1440) (maxDimension / 1440).coerceAtLeast(1) else 1
                    BitmapFactory.decodeByteArray(
                        bytes, 0, bytes.size,
                        BitmapFactory.Options().apply { inSampleSize = sample }
                    )
                }
                bitmap?.also { MediaPreviewBitmapCache.put(cacheKey, it) }?.asImageBitmap()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
    }
    if (image != null) {
        Image(bitmap = image!!, contentDescription = file.name, modifier = modifier, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
    } else {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(if (isVideo) "VIDEO" else if (isAudio) "AUDIO" else "IMAGE", color = Color.White.copy(alpha = 0.72f))
        }
    }
}

private suspend fun saveGalleryItemToDevice(
    context: Context,
    boardId: String,
    item: ThreadMediaItem,
    repository: MediaRepository
) = withContext(Dispatchers.IO) {
    val file = item.file
    val extension = file.extension.lowercase(Locale.ROOT)
    val audioLike = file.kind == MediaKind.AUDIO ||
        (file.kind == MediaKind.VLC && extension in setOf("ogg", "opus", "flac", "mka", "wma", "ape", "wv", "amr", "ac3", "dts"))
    val videoLike = file.kind == MediaKind.VIDEO || (file.kind == MediaKind.VLC && !audioLike)
    val imageLike = file.kind == MediaKind.IMAGE || file.kind == MediaKind.GIF
    val collection: Uri = when {
        imageLike -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        videoLike -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        audioLike -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        Build.VERSION.SDK_INT >= 29 -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
        else -> throw IOException("Этот формат нельзя сохранить в общую медиатеку на Android до 10.")
    }
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
        ?: when {
            imageLike -> "image/*"
            videoLike -> "video/*"
            audioLike -> "audio/*"
            else -> "application/octet-stream"
        }
    val baseDirectory = when {
        imageLike -> Environment.DIRECTORY_PICTURES
        videoLike -> Environment.DIRECTORY_MOVIES
        audioLike -> Environment.DIRECTORY_MUSIC
        else -> Environment.DIRECTORY_DOWNLOADS
    }
    val safeName = file.name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").take(120)
        .ifBlank { "24chan-${item.postNumber}.$extension" }
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        if (Build.VERSION.SDK_INT >= 29) {
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$baseDirectory/24chan")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(collection, values) ?: throw IOException("Не удалось создать файл в медиатеке устройства.")
    try {
        val bytes = repository.loadOriginal(boardId, file.path)
        resolver.openOutputStream(uri, "w")?.use { it.write(bytes) }
            ?: throw IOException("Не удалось открыть файл для записи.")
        if (Build.VERSION.SDK_INT >= 29) {
            resolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null)
        }
    } catch (error: Exception) {
        resolver.delete(uri, null, null)
        throw error
    }
}
