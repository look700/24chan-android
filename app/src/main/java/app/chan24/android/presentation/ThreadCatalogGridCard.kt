package app.chan24.android.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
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
    onDownload: () -> Unit
) {
    var menuExpanded by remember(thread.id) { mutableStateOf(false) }
    val previews = remember(thread.attachments) {
        thread.attachments.map { attachment ->
            MediaAttachment(
                path = attachment.url,
                thumbnail = attachment.thumbnailUrl,
                name = attachment.name,
                sizeKb = attachment.sizeKb,
                width = attachment.width,
                height = attachment.height
            )
        }.filter { it.kind == MediaKind.IMAGE || it.kind == MediaKind.GIF }.take(4)
    }

    val readerStyle = LocalReaderStyle.current
    val postPalette = LocalReaderPostPalette.current
    val classicStyle = readerStyle == ReaderStyle.DVACH || readerStyle == ReaderStyle.FOUR_CHAN
    val cardShape = when {
        classicStyle -> androidx.compose.ui.graphics.RectangleShape
        readerStyle == ReaderStyle.MODERN -> RoundedCornerShape(12.dp)
        else -> MaterialTheme.shapes.medium
    }
    val cardColor = if (readerStyle == ReaderStyle.MODERN) MaterialTheme.colorScheme.surface else postPalette.opSurface
    val metrics = LocalReaderMetrics.current

    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).then(
            Modifier.drawWithContent {
                drawContent()
                drawLine(
                    postPalette.separator,
                    androidx.compose.ui.geometry.Offset(0f, size.height),
                    androidx.compose.ui.geometry.Offset(size.width, size.height),
                    1.dp.toPx()
                )
            }
        ),
        shape = cardShape,
        color = cardColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            Modifier.fillMaxWidth().padding(if (readerStyle == ReaderStyle.MODERN) 9.dp else metrics.cardPadding.dp),
            verticalArrangement = Arrangement.spacedBy(if (readerStyle == ReaderStyle.MODERN) 6.dp else metrics.postElementSpacing.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "№ " + thread.id,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (visited) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Просмотрен",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    thread.postsCount.toString() + " ответов",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                thread.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2
            )
            if (collapsed) {
                Text(
                    "Тред свёрнут",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                if (previews.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        previews.chunked(2).forEach { rowItems ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                rowItems.forEach { file ->
                                    CatalogGridThumb(
                                        boardId,
                                        file,
                                        mediaRepository,
                                        Modifier.weight(1f).aspectRatio(1f)
                                    )
                                }
                                if (rowItems.size == 1) {
                                    Spacer(Modifier.weight(1f).aspectRatio(1f))
                                }
                            }
                        }
                    }
                } else if (thread.attachments.isNotEmpty()) {
                    Box(
                        Modifier.fillMaxWidth().height(52.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Вложения · " + thread.attachments.size,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                if (thread.comment.isNotBlank()) {
                    Text(
                        thread.comment,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3
                    )
                }
                Text(
                    thread.filesCount.toString() + " файлов" +
                        if (thread.views > 0) " · " + thread.views + " просмотров" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBookmark, modifier = Modifier.size(40.dp)) {
                    Icon(
                        if (bookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                        contentDescription = if (bookmarked) "Убрать из закладок" else "Добавить в закладки"
                    )
                }
                IconButton(onClick = onToggleCollapsed, modifier = Modifier.size(40.dp)) {
                    Icon(
                        if (collapsed) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                        contentDescription = if (collapsed) "Развернуть" else "Свернуть"
                    )
                }
                IconButton(
                    onClick = onDownload,
                    enabled = !downloadPending,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        if (downloaded) Icons.Filled.CheckCircle else Icons.Filled.Download,
                        contentDescription = if (downloaded) "Обновить офлайн-копию" else "Скачать тред"
                    )
                }
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Действия с тредом")
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text("Открыть тред") },
                            onClick = { menuExpanded = false; onOpen() }
                        )
                        DropdownMenuItem(
                            text = { Text("Скрыть тред") },
                            onClick = { menuExpanded = false; onHide() }
                        )
                        DropdownMenuItem(
                            text = { Text(if (downloaded) "Обновить офлайн-копию" else "Скачать тред") },
                            enabled = !downloadPending,
                            onClick = { menuExpanded = false; onDownload() }
                        )
                    }
                }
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
    val bytes by produceState<ByteArray?>(initialValue = null, key1 = boardId, key2 = file.path, key3 = file.thumbnail) {
        value = try {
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
                if (file.kind == MediaKind.GIF) "GIF" else "▧",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}
