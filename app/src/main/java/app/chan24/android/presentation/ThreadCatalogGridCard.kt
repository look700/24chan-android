package app.chan24.android.presentation

import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import app.chan24.android.data.MediaRepository
import app.chan24.android.domain.CatalogThread
import app.chan24.android.domain.MediaAttachment
import app.chan24.android.domain.MediaKind
import kotlinx.coroutines.CancellationException

@Composable
fun ThreadCatalogGridCard(
    boardId: String,
    thread: CatalogThread,
    mediaRepository: MediaRepository,
    bookmarked: Boolean,
    visited: Boolean,
    collapsed: Boolean,
    onOpen: () -> Unit,
    onBookmark: () -> Unit,
    onHide: () -> Unit,
    onToggleCollapsed: () -> Unit,
    downloaded: Boolean,
    downloadPending: Boolean,
    onDownload: () -> Unit,
    selected: Boolean = false
) {
    var menuExpanded by remember(thread.id) { mutableStateOf(false) }
    // iOS GridCard shows the first attachment; the list layout shows up to four.
    val previews = remember(thread.attachments) {
        thread.attachments.take(1).map {
            MediaAttachment(
                path = it.url,
                thumbnail = it.thumbnailUrl,
                name = it.name,
                sizeKb = it.sizeKb,
                width = it.width,
                height = it.height
            )
        }
    }
    val readerStyle = LocalReaderStyle.current
    val postPalette = LocalReaderPostPalette.current
    val classicStyle = readerStyle == ReaderStyle.DVACH || readerStyle == ReaderStyle.FOUR_CHAN
    val cardShape = when {
        classicStyle -> androidx.compose.ui.graphics.RectangleShape
        readerStyle == ReaderStyle.MODERN -> RoundedCornerShape(8.dp)
        else -> MaterialTheme.shapes.medium
    }
    val baseCardColor = if (readerStyle == ReaderStyle.MODERN) MaterialTheme.colorScheme.surface else postPalette.opSurface
    // Two-pane (tablet/foldable): the thread open on the right is tinted here.
    val cardColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f).compositeOver(baseCardColor) else baseCardColor

    Surface(
        modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = if (visited) 0.6f else 1f }.clickable(onClick = onOpen).drawWithContent {
            drawContent()
            drawLine(
                postPalette.separator,
                androidx.compose.ui.geometry.Offset(0f, size.height),
                androidx.compose.ui.geometry.Offset(size.width, size.height),
                1.dp.toPx()
            )
        },
        shape = cardShape,
        color = cardColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            Modifier.fillMaxWidth().padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                if (previews.isNotEmpty() && !collapsed) {
                    Row(
                        Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        previews.forEach { preview ->
                            CatalogGridThumb(
                                boardId,
                                preview,
                                mediaRepository,
                                Modifier.weight(1f).fillMaxHeight()
                            )
                        }
                    }
                } else {
                    Box(
                        Modifier.fillMaxSize()
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (collapsed) "Свёрнут" else "Нет медиа",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (downloaded || downloadPending || bookmarked || visited) {
                    Row(
                        Modifier.align(Alignment.TopStart).padding(5.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (bookmarked) Icon(
                            Icons.Filled.Bookmark,
                            contentDescription = "В закладках",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        if (downloaded || downloadPending) Icon(
                            if (downloaded) Icons.Filled.CheckCircle else Icons.Filled.Download,
                            contentDescription = if (downloaded) "Скачан" else "Загрузка",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Box(Modifier.align(Alignment.TopEnd)) {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.padding(2.dp).size(32.dp)
                    ) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Действия с тредом")
                    }
                    ModernDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        ModernDropdownMenuItem(
                            text = { Text(if (bookmarked) "Убрать из закладок" else "В закладки") },
                            leadingIcon = {
                                Icon(if (bookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, null)
                            },
                            onClick = { menuExpanded = false; onBookmark() }
                        )
                        ModernDropdownMenuItem(
                            text = { Text(if (collapsed) "Развернуть тред" else "Свернуть тред") },
                            leadingIcon = {
                                Icon(if (collapsed) Icons.Filled.Visibility else Icons.Filled.VisibilityOff, null)
                            },
                            onClick = { menuExpanded = false; onToggleCollapsed() }
                        )
                        ModernDropdownMenuItem(
                            text = {
                                Text(
                                    when {
                                        downloadPending -> "Загрузка…"
                                        downloaded -> "Обновить офлайн-копию"
                                        else -> "Скачать тред"
                                    }
                                )
                            },
                            leadingIcon = {
                                Icon(if (downloaded) Icons.Filled.CheckCircle else Icons.Filled.Download, null)
                            },
                            enabled = !downloadPending,
                            onClick = { menuExpanded = false; onDownload() }
                        )
                        HorizontalDivider()
                        ModernDropdownMenuItem(
                            text = { Text("Скрыть тред") },
                            onClick = { menuExpanded = false; onHide() }
                        )
                    }
                }
            }
            Text(
                thread.title,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 2,
                minLines = 2
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "◉ ${thread.postsCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Text(
                    "▧ ${thread.filesCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                if (thread.views > 0) Text(
                    "◉ ${thread.views}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Spacer(Modifier.weight(1f))
                if (visited) Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = "Просмотрен",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
internal fun CatalogGridThumb(
    boardId: String,
    file: MediaAttachment,
    repository: MediaRepository,
    modifier: Modifier
) {
    val isVideo = file.name.substringAfterLast(".", "").lowercase() in
        setOf("mp4", "webm", "mov", "m4v", "avi", "mkv")
    val bytes by produceState<ByteArray?>(initialValue = null, key1 = boardId, key2 = file.path, key3 = file.thumbnail) {
        // Never try to decode a video file as an image when the server has no poster.
        value = if (isVideo && file.thumbnail.isBlank()) null else try {
            repository.loadThumbnail(boardId, file.thumbnail.ifBlank { file.path })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
    Box(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (bytes != null) {
            AsyncImage(
                model = bytes,
                contentDescription = file.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Text(
                when {
                    isVideo -> "▶"
                    file.kind == MediaKind.GIF -> "GIF"
                    else -> "▧"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}
