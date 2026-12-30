package app.chan24.android.presentation

import app.chan24.android.data.SecurePrefs
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import java.io.File
import java.util.Locale
import app.chan24.android.data.MediaRepository
import app.chan24.android.data.OfflineArchiveStore
import app.chan24.android.data.OfflineDownloadManager
import app.chan24.android.data.SavedMediaEntry
import app.chan24.android.data.SavedMediaStore
import app.chan24.android.data.ThreadLibraryStore
import app.chan24.android.domain.MediaKind
import app.chan24.android.domain.MediaAttachment
import app.chan24.android.domain.ThreadRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun MediaLibraryTileActions(
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onOpenSource: () -> Unit,
    onDetails: () -> Unit,
    onSave: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onMove: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null
) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(32.dp)) {
            Icon(
                androidx.compose.material.icons.Icons.Filled.MoreVert,
                contentDescription = "Действия с файлом"
            )
        }
        ModernDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            ModernDropdownMenuItem(text = { Text("Открыть исходный пост") }, onClick = {
                expanded = false
                onOpenSource()
            })
            ModernDropdownMenuItem(text = { Text(if (isFavorite) "Убрать из избранного" else "В избранное") }, onClick = {
                expanded = false
                onToggleFavorite()
            })
            ModernDropdownMenuItem(text = { Text("Сведения") }, onClick = {
                expanded = false
                onDetails()
            })
            onSave?.let { save ->
                ModernDropdownMenuItem(text = { Text("Добавить в медиатеку") }, onClick = {
                    expanded = false
                    save()
                })
            }
            onMove?.let { move ->
                ModernDropdownMenuItem(text = { Text("Переместить в папку") }, onClick = {
                    expanded = false
                    move()
                })
            }
            onRename?.let { rename ->
                ModernDropdownMenuItem(text = { Text("Переименовать") }, onClick = {
                    expanded = false
                    rename()
                })
            }
            onDelete?.let { delete ->
                ModernDropdownMenuItem(text = { Text("Удалить") }, onClick = {
                    expanded = false
                    delete()
                })
            }
        }
    }
}

@Composable
internal fun MediaLibraryTile(
    thumbnail: File?,
    kind: MediaKind,
    name: String,
    showName: Boolean = true,
    showSourceInfo: Boolean = true,
    cardMinHeight: androidx.compose.ui.unit.Dp = 0.dp,
    source: String,
    details: String,
    onOpen: () -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onSelectionToggle: () -> Unit = {},
    trailing: @Composable (() -> Unit)? = null
) {
    val extension = name.substringAfterLast('.', "").lowercase()
    val isVideo = isVideoMedia(kind, extension)
    val videoPoster = rememberVideoPoster(thumbnail.takeIf { isVideo })
    ElevatedCard(
        Modifier.fillMaxWidth().combinedClickable(
            onClick = { if (selectionMode) onSelectionToggle() else onOpen() },
            onLongClick = { if (!selectionMode) onSelectionToggle() }
        ),
        colors = if (selected) CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        ) else CardDefaults.elevatedCardColors()
    ) {
        Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(
                Modifier.fillMaxWidth().height(cardMinHeight.coerceAtLeast(88.dp))
                    .padding(bottom = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                if (selectionMode) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = { onSelectionToggle() },
                        modifier = Modifier.align(Alignment.TopEnd)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f), CircleShape)
                    )
                }
                if (isVideo && videoPoster != null) {
                    Image(
                        bitmap = videoPoster,
                        contentDescription = name,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    Box(
                        Modifier.size(38.dp).background(Color.Black.copy(alpha = 0.62f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "Видео", tint = Color.White)
                    }
                } else if (thumbnail != null && kind in setOf(MediaKind.IMAGE, MediaKind.GIF)) {
                    AsyncImage(
                        model = thumbnail,
                        contentDescription = name,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Text(
                        when (kind) {
                            MediaKind.IMAGE -> "IMAGE"
                            MediaKind.GIF -> "GIF"
                            MediaKind.VIDEO -> "VIDEO"
                            MediaKind.VLC -> if (isVideo) "VIDEO" else "AUDIO"
                            MediaKind.AUDIO -> "AUDIO"
                            else -> "FILE"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
            if (showName) Text(name, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (showSourceInfo) Text(source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(details, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            trailing?.invoke()
        }
    }
}

@Composable
internal fun rememberVideoPoster(file: File?): androidx.compose.ui.graphics.ImageBitmap? {
    // The same cache path can be replaced after a media refresh. Include its
    // metadata in the effect key so a poster is regenerated for the new file.
    val fileKey = file?.let { "${it.absolutePath}:${it.lastModified()}:${it.length()}" }
    val poster by produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null, key1 = fileKey) {
        value = if (fileKey == null) null else withContext(Dispatchers.IO) {
            val source = file?.takeIf { it.isFile }
            val cacheKey = "poster:$fileKey:720"
            val bitmap = MediaPreviewBitmapCache.get(cacheKey)
                ?: source?.let { VideoPosterFactory.create(it, 720)?.also { poster ->
                    MediaPreviewBitmapCache.put(cacheKey, poster)
                } }
            bitmap?.asImageBitmap()
        }
    }
    return poster
}

@Composable
internal fun EmptyMediaState(message: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
