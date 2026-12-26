package app.chan24.android.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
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
    onToggleCollapsed: () -> Unit
) {
    var menuExpanded by remember(thread.id) { mutableStateOf(false) }
    ElevatedCard(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("№ " + thread.id, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (visited) {
                    Text("Просмотрен", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.weight(1f))
                Text(thread.postsCount.toString() + " ответов", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(thread.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 3)
            if (collapsed) {
                Text("Тред свёрнут", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val previews = thread.attachments.map { attachment ->
                    MediaAttachment(
                        path = attachment.url,
                        thumbnail = attachment.thumbnailUrl,
                        name = attachment.name,
                        sizeKb = attachment.sizeKb,
                        width = attachment.width,
                        height = attachment.height
                    )
                }.filter {
                    it.kind == MediaKind.IMAGE || it.kind == MediaKind.GIF
                }.take(4)
                if (previews.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        previews.chunked(2).forEach { rowItems ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                rowItems.forEach { file ->
                                    CatalogGridThumb(boardId, file, mediaRepository, Modifier.weight(1f).aspectRatio(1f))
                                }
                                if (rowItems.size == 1) Spacer(Modifier.weight(1f).aspectRatio(1f))
                            }
                        }
                    }
                } else if (thread.attachments.isNotEmpty()) {
                    Box(
                        Modifier.fillMaxWidth().height(64.dp).background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Вложения · " + thread.attachments.size, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (thread.comment.isNotBlank()) {
                    Text(thread.comment, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 5)
                }
                Text(
                    thread.filesCount.toString() + " файлов" +
                        if (thread.views > 0) " · " + thread.views + " просмотров" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBookmark) { Text(if (bookmarked) "★" else "☆") }
                TextButton(onClick = onToggleCollapsed) { Text(if (collapsed) "Развернуть" else "Свернуть") }
                Spacer(Modifier.weight(1f))
                Box {
                    TextButton(onClick = { menuExpanded = true }) { Text("⋮") }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(text = { Text("Открыть тред") }, onClick = {
                            menuExpanded = false
                            onOpen()
                        })
                        DropdownMenuItem(text = { Text("Скрыть тред") }, onClick = {
                            menuExpanded = false
                            onHide()
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogGridThumb(
    boardId: String,
    file: MediaAttachment,
    repository: MediaRepository,
    modifier: Modifier
) {
    val bytes by produceState<ByteArray?>(initialValue = null, key1 = boardId, key2 = file.path) {
        value = try {
            repository.loadThumbnail(boardId, file.thumbnail.ifBlank { file.path })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
    if (bytes != null) {
        AsyncImage(
            model = bytes,
            contentDescription = file.name,
            modifier = modifier,
            contentScale = ContentScale.Crop
        )
    } else {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Text(if (file.kind == MediaKind.GIF) "GIF" else "▧",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
