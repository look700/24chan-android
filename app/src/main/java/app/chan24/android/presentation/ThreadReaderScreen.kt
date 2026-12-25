package app.chan24.android.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import app.chan24.android.domain.ThreadPost

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadReaderScreen(
    boardTitle: String,
    viewModel: ThreadReaderViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    DisposableEffect(viewModel) {
        viewModel.activate()
        onDispose { viewModel.deactivate() }
    }
    Scaffold(topBar = {
        TopAppBar(
            title = {
                Column {
                    Text(boardTitle, fontWeight = FontWeight.SemiBold)
                    Text("Тред №${state.threadNumber} · ${state.posts.size} постов",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            navigationIcon = { TextButton(onClick = onBack) { Text("Назад") } },
            actions = { TextButton(onClick = { viewModel.refresh(true) }, enabled = !state.isLoading) { Text("Обновить") } }
        )
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            if (state.isLoading && state.posts.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(40.dp)) { CircularProgressIndicator() }
            }
            state.errorMessage?.let { message ->
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(message, color = MaterialTheme.colorScheme.error)
                    Button(onClick = { viewModel.refresh() }) { Text("Повторить") }
                }
            }
            state.notice?.let { Text(it, Modifier.fillMaxWidth().padding(12.dp), color = MaterialTheme.colorScheme.error) }
            LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.posts, key = { it.number }) { post -> PostCard(post) }
            }
        }
    }
}

@Composable
private fun PostCard(post: ThreadPost) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    buildString {
                        append(if (post.isOriginalPost) "OP" else "№")
                        if (!post.isOriginalPost) append(post.number)
                        if (post.displayName != null) append(" · ${post.displayName}")
                        post.trip?.let { append(" · $it") }
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(post.date, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (post.subject.isNotBlank()) Text(post.subject, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (post.plainText.isNotBlank()) Text(post.plainText, style = MaterialTheme.typography.bodyMedium)
            if (post.files.isNotEmpty()) {
                HorizontalDivider()
                post.files.forEach { file ->
                    Text(
                        "${file.name} · ${file.width}×${file.height}" + if (file.sizeKb > 0) " · ${file.sizeKb} КБ" else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
            if (post.references.isNotEmpty()) Text(
                "Ответы: " + post.references.joinToString { ">>$it" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
