package app.chan24.android.presentation

import app.chan24.android.data.ArchiveDownloadJob
import app.chan24.android.data.OfflineDownloadManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun DownloadManagementScreen(manager: OfflineDownloadManager) {
    val jobs by manager.jobs.collectAsStateWithLifecycle()
    val active = jobs.filter { it.error == null || it.isPaused || it.isCancelling }
    val attention = jobs.filter { it.error != null && !it.isPaused && !it.isCancelling }

    if (jobs.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("Нет текущих загрузок", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "Здесь будут отображаться скачивание тредов и медиа, их прогресс и управление.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (active.isNotEmpty()) {
            item {
                Text("Текущие загрузки", style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
            }
            items(active, key = { it.id }) { job ->
                DownloadJobCard(job, manager)
            }
        }
        if (attention.isNotEmpty()) {
            item {
                Text("Требуют внимания", style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
            }
            items(attention, key = { it.id }) { job ->
                DownloadJobCard(job, manager)
            }
        }
    }
}

@Composable
private fun DownloadJobCard(job: ArchiveDownloadJob, manager: OfflineDownloadManager) {
    val elapsedSeconds = ((System.currentTimeMillis() - job.startedAt).coerceAtLeast(1L) / 1000L).coerceAtLeast(1L)
    val averageBytesPerSecond = job.bytesDownloaded / elapsedSeconds
    val currentFraction = if (job.currentFileExpectedBytes > 0L) {
        (job.currentFileBytes.toFloat() / job.currentFileExpectedBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val progress = if (job.totalFiles > 0) {
        ((job.completedFiles + currentFraction) / job.totalFiles.toFloat()).coerceIn(0f, 1f)
    } else 0f
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(job.title.ifBlank { "Тред №${job.threadNumber}" }, fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleSmall)
            Text(
                (if (job.jobType == app.chan24.android.data.DownloadJobType.MEDIA) "Медиа" else "Архив треда") +
                    " · ${job.boardId} · тред №${job.threadNumber}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    if (job.jobType == app.chan24.android.data.DownloadJobType.MEDIA) {
                        if (job.error == null) "Сохранение медиа" else "Медиа не сохранено"
                    } else "Файлы: ${job.completedFiles} / ${job.totalFiles}",
                    style = MaterialTheme.typography.bodySmall
                )
                Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "${formatDownloadBytes(job.bytesDownloaded)} из ${formatDownloadBytes(job.expectedBytes)}",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                "Средняя скорость: ${formatDownloadBytes(averageBytesPerSecond)}/с",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            job.currentFileName?.takeIf { it.isNotBlank() }?.let {
                Text("Сейчас: $it", style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (job.currentFileExpectedBytes > 0L) {
                    Text(
                        "Текущий файл: ${formatDownloadBytes(job.currentFileBytes)} из ${formatDownloadBytes(job.currentFileExpectedBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (job.currentFileBytes > 0L) {
                    Text(
                        "Текущий файл: ${formatDownloadBytes(job.currentFileBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            when {
                job.isCancelling -> Text("Отмена загрузки…", color = MaterialTheme.colorScheme.error)
                job.isPaused -> Text("Приостановлено. Текущий файл продолжится с того же места.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                job.error != null -> Text(job.error, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (job.error == null) {
                    if (job.isPaused) {
                        Button(onClick = { manager.resume(job.id) }, enabled = !job.isCancelling) {
                            androidx.compose.material3.Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Text("Продолжить")
                        }
                    } else {
                        OutlinedButton(onClick = { manager.pause(job.id) }, enabled = !job.isCancelling) {
                            androidx.compose.material3.Icon(Icons.Filled.Pause, contentDescription = null)
                            Text("Пауза")
                        }
                    }
                    OutlinedButton(onClick = { manager.cancel(job.id) }, enabled = !job.isCancelling) {
                        androidx.compose.material3.Icon(Icons.Filled.Cancel, contentDescription = null)
                        Text("Отменить")
                    }
                } else {
                    Button(onClick = { manager.retry(job.id) }) { Text("Повторить") }
                    OutlinedButton(onClick = { manager.cancel(job.id) }) { Text("Убрать") }
                }
            }
        }
    }
}

private fun formatDownloadBytes(bytes: Long): String {
    val value = bytes.coerceAtLeast(0L).toDouble()
    return when {
        value >= 1024.0 * 1024.0 * 1024.0 -> "%.2f ГБ".format(value / (1024.0 * 1024.0 * 1024.0))
        value >= 1024.0 * 1024.0 -> "%.1f МБ".format(value / (1024.0 * 1024.0))
        value >= 1024.0 -> "%.0f КБ".format(value / 1024.0)
        else -> "${bytes.coerceAtLeast(0L)} Б"
    }
}
