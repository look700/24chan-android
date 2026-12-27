package app.chan24.android.presentation

import android.content.Context
import android.os.StatFs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.chan24.android.data.OfflineArchiveStore
import app.chan24.android.data.OfflineDownloadManager
import app.chan24.android.data.ThreadLibraryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private data class StorageBucket(
    val id: String,
    val title: String,
    val description: String,
    val relativePath: String,
    val clearable: Boolean
)

private val storageBuckets = listOf(
    StorageBucket("images", "Изображения и миниатюры", "Временные копии изображений для быстрого просмотра.", "cache/media-thumbnails", true),
    StorageBucket("threads", "Данные тредов", "Локальный HTTP-кэш тредов. При очистке данные загрузятся с сервера повторно.", "files/thread-http-cache", true),
    StorageBucket("catalog", "Снимки каталогов", "Кэш списков тредов досок.", "files/catalog-data-cache", true),
    StorageBucket("boards", "Данные досок", "Кэш справочников досок 2ch и 4chan.", "files/board-http-cache", true),
    StorageBucket("archiveThreads", "Скачанные треды", "Офлайн-копии тредов. Защищённые пользовательские данные.", "files/offline-archives", false),
    StorageBucket("archiveMedia", "Медиа офлайн-архивов", "Вложения, сохранённые вместе со скачанными тредами.", "files/offline-archive-media", false),
    StorageBucket("savedMedia", "Сохранённые файлы", "Файлы из медиатеки. Удаляются только из самой медиатеки.", "files/saved-media", false)
)

@Composable
fun StorageManagementScreen(
    threadLibraryStore: ThreadLibraryStore,
    archiveStore: OfflineArchiveStore,
    downloadManager: OfflineDownloadManager,
    onOpenArchives: () -> Unit,
    onOpenMediaLibrary: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val archives by archiveStore.entries.collectAsState()
    val jobs by downloadManager.jobs.collectAsState()
    val sizes = remember { mutableStateMapOf<String, Long>() }
    var availableBytes by remember { mutableStateOf(0L) }
    var loading by remember { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        scope.launch {
            loading = true
            val result = withContext(Dispatchers.IO) { calculateStorage(context) }
            sizes.clear()
            sizes.putAll(result.first)
            availableBytes = result.second
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("Хранилище", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { refresh() }, enabled = !loading) { Text("Обновить") }
        }
        val measuredTotal = sizes.values.sum()
        Text("Учтённые данные: ${formatStorageSize(measuredTotal)}")
        Text("Свободно на устройстве: ${formatStorageSize(availableBytes)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (loading) CircularProgressIndicator()
        storageBuckets.forEach { bucket ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(bucket.title, fontWeight = FontWeight.Medium)
                        Text("${formatStorageSize(sizes[bucket.id] ?: 0L)}", style = MaterialTheme.typography.bodyMedium)
                    }
                    if (bucket.clearable) {
                        OutlinedButton(onClick = { confirmation = bucket.id }, enabled = !loading && (sizes[bucket.id] ?: 0L) > 0L) {
                            Text("Очистить")
                        }
                    } else {
                        Text("Защищено", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                    }
                }
                Text(bucket.description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider()
        }
        Text("Офлайн-треды: ${archives.size} · активные и прерванные загрузки: ${jobs.size}", style = MaterialTheme.typography.bodyMedium)
        Button(onClick = onOpenArchives, modifier = Modifier.fillMaxWidth()) { Text("Управление скачанными тредами") }
        OutlinedButton(onClick = onOpenMediaLibrary, modifier = Modifier.fillMaxWidth()) { Text("Открыть медиатеку") }
        OutlinedButton(onClick = { confirmation = "readMarks" }, modifier = Modifier.fillMaxWidth()) { Text("Сбросить отметки прочтения") }
        status?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }

    confirmation?.let { action ->
        val bucket = storageBuckets.firstOrNull { it.id == action }
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text(if (action == "readMarks") "Сбросить отметки прочтения?" else "Очистить «${bucket?.title}»?") },
            text = { Text(if (action == "readMarks") {
                "Будут сброшены отметки прочтения и сохранённые позиции прокрутки. Закладки и история останутся."
            } else {
                "Будут удалены только временные файлы этой категории. Скачанные треды, офлайн-медиа и сохранённые файлы не затрагиваются."
            }) },
            confirmButton = {
                TextButton(onClick = {
                    confirmation = null
                    scope.launch {
                        loading = true
                        val result = runCatching {
                            if (action == "readMarks") {
                                threadLibraryStore.clearReadProgress()
                                "Отметки прочтения и позиции прокрутки сброшены."
                            } else {
                                withContext(Dispatchers.IO) { clearStorageBucket(context, action) }
                                "Категория «${bucket?.title}» очищена."
                            }
                        }
                        status = result.getOrElse { it.localizedMessage ?: "Не удалось выполнить операцию." }
                        val updated = withContext(Dispatchers.IO) { calculateStorage(context) }
                        sizes.clear()
                        sizes.putAll(updated.first)
                        availableBytes = updated.second
                        loading = false
                    }
                }) { Text("Очистить") }
            },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("Отмена") } }
        )
    }
}

private fun calculateStorage(context: Context): Pair<Map<String, Long>, Long> {
    val app = context.applicationContext
    val result = storageBuckets.associate { bucket ->
        val root = storageBucketFile(app, bucket.id)
        bucket.id to directorySize(root)
    }
    val available = runCatching { StatFs(app.filesDir.absolutePath).availableBytes }.getOrDefault(0L)
    return result to available
}

private fun storageBucketFile(context: Context, id: String): File = when (id) {
    "images" -> File(context.cacheDir, "media-thumbnails")
    "threads" -> File(context.filesDir, "thread-http-cache")
    "catalog" -> File(context.filesDir, "catalog-data-cache")
    "boards" -> File(context.filesDir, "board-http-cache")
    "archiveThreads" -> File(context.filesDir, "offline-archives")
    "archiveMedia" -> File(context.filesDir, "offline-archive-media")
    "savedMedia" -> File(context.filesDir, "saved-media")
    else -> error("Unknown storage bucket")
}

private fun directorySize(file: File): Long {
    if (!file.exists()) return 0L
    if (file.isFile) return file.length().coerceAtLeast(0L)
    return file.listFiles()?.sumOf(::directorySize) ?: 0L
}

private fun clearStorageBucket(context: Context, id: String) {
    require(id in setOf("images", "threads", "catalog", "boards")) { "Эту категорию нельзя очищать здесь." }
    val root = storageBucketFile(context.applicationContext, id)
    val children = root.listFiles() ?: return
    children.forEach { child ->
        if (!child.deleteRecursively()) throw IllegalStateException("Не удалось удалить ${child.name}")
    }
    if (id == "threads") {
        if (!context.getSharedPreferences("thread-http-cache-metadata", Context.MODE_PRIVATE).edit().clear().commit()) {
            throw IllegalStateException("Не удалось очистить метаданные кэша тредов")
        }
    }
}

private fun formatStorageSize(bytes: Long): String {
    if (bytes < 1024L) return "${bytes.coerceAtLeast(0L)} Б"
    val units = arrayOf("КБ", "МБ", "ГБ", "ТБ")
    var value = bytes.toDouble()
    var unit = -1
    do { value /= 1024.0; unit++ } while (value >= 1024.0 && unit < units.lastIndex)
    return String.format(Locale.getDefault(), "%.1f %s", value, units[unit])
}
