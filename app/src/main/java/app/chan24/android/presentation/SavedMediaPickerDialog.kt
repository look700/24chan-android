package app.chan24.android.presentation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.chan24.android.data.PostingAttachment
import app.chan24.android.data.SavedMediaEntry
import app.chan24.android.data.SavedMediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
internal fun SavedMediaPickerDialog(
    store: SavedMediaStore,
    onDismiss: () -> Unit,
    onSelected: (SavedMediaEntry) -> Unit
) {
    val entries by store.entries.collectAsState()
    val available = entries.filter { store.localFile(it.boardId, it.path) != null }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Выбрать из медиатеки") },
        text = {
            if (available.isEmpty()) {
                Text("Нет доступных локальных файлов. Сначала сохраните медиа в медиатеку.")
            } else {
                Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    available.forEach { entry ->
                        TextButton(onClick = { onSelected(entry) }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(entry.name, maxLines = 1)
                                Text(
                                    "${entry.boardId} · тред №${entry.threadNumber} · ${entry.sizeKb} КБ",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } }
    )
}

internal suspend fun readSavedPostingAttachment(
    store: SavedMediaStore,
    entry: SavedMediaEntry
): PostingAttachment {
    val file = store.localFile(entry.boardId, entry.path)
        ?: throw IllegalStateException("Локальный файл больше недоступен.")
    val extension = entry.name.substringAfterLast('.', "").lowercase()
    val mime = when (extension) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "ogg" -> "audio/ogg"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "wav" -> "audio/wav"
        else -> throw IllegalArgumentException("Формат файла не поддерживается.")
    }
    val bytes = withContext(Dispatchers.IO) { file.readBytes() }
    require(bytes.isNotEmpty() && bytes.size <= SavedMediaStore.MAX_SAVED_MEDIA_BYTES) {
        "Недопустимый размер вложения."
    }
    val safeExtension = extension.takeIf { it.matches(Regex("[a-z0-9]{1,8}")) } ?: "bin"
    val name = UUID.randomUUID().toString().replace("-", "").take(12) + "." + safeExtension
    return PostingAttachment(name, mime, bytes)
}
