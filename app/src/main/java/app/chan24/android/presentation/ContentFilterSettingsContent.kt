package app.chan24.android.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chan24.android.data.BoardLibraryStore
import app.chan24.android.data.ContentFilterEvaluator
import app.chan24.android.data.ContentFilterField
import app.chan24.android.data.ContentFilterRule
import app.chan24.android.data.ContentFilterStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentFilterSettingsContent(boardLibraryStore: BoardLibraryStore) {
    val context = LocalContext.current
    val store = remember { ContentFilterStore.getInstance(context) }
    val filters by store.state.collectAsStateWithLifecycle()
    val boards by boardLibraryStore.state.collectAsStateWithLifecycle()
    var hiddenWord by rememberSaveable { mutableStateOf("") }
    var pattern by rememberSaveable { mutableStateOf("") }
    var field by rememberSaveable { mutableStateOf(ContentFilterField.POST_TEXT) }
    var board by rememberSaveable { mutableStateOf("") }
    var usesRegex by rememberSaveable { mutableStateOf(false) }
    var validation by remember { mutableStateOf<String?>(null) }
    var fieldMenu by remember { mutableStateOf(false) }
    var clearAction by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Фильтры содержимого", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Скрывать доски 18+", Modifier.weight(1f))
            Switch(checked = boards.hideNsfw, onCheckedChange = boardLibraryStore::setHideNsfw)
        }

        HorizontalDivider()
        Text("Скрытые слова", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = hiddenWord, onValueChange = { hiddenWord = it },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Новое слово") }
        )
        Button(
            onClick = { store.addHiddenWord(hiddenWord); hiddenWord = "" },
            enabled = hiddenWord.trim().isNotEmpty()
        ) { Text("Добавить слово") }
        Text(
            "Треды, где слово встречается в заголовке или тексте первого поста, скрываются в каталоге.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (filters.hiddenWords.isEmpty()) {
            Text("Скрытых слов пока нет.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            filters.hiddenWords.forEach { word ->
                ListItem(
                    headlineContent = { Text(word) },
                    trailingContent = {
                        TextButton(onClick = { store.removeHiddenWord(word) }) { Text("Удалить") }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            }
        }

        HorizontalDivider()
        Text("Правила фильтрации", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = pattern, onValueChange = { pattern = it; validation = null },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Слово или выражение") }
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Искать в", Modifier.weight(1f))
            Box {
                TextButton(onClick = { fieldMenu = true }) { Text(field.title) }
                ModernDropdownMenu(expanded = fieldMenu, onDismissRequest = { fieldMenu = false }) {
                    ContentFilterField.entries.forEach { option ->
                        ModernDropdownMenuItem(text = { Text(option.title) }, onClick = {
                            field = option
                            fieldMenu = false
                        })
                    }
                }
            }
        }
        OutlinedTextField(
            value = board, onValueChange = { board = it },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Доска (пусто — все)") },
            placeholder = { Text("Например: b или 4:g") }
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Регулярное выражение", Modifier.weight(1f))
            Switch(checked = usesRegex, onCheckedChange = { usesRegex = it; validation = null })
        }
        Text(
            when (field) {
                ContentFilterField.POST_TEXT -> "Скрывает отдельные посты при совпадении в теме или тексте."
                ContentFilterField.AUTHOR -> "Ищет совпадения в имени, tripcode, ID, стране, флаге и capcode."
                ContentFilterField.THREAD_TEXT -> "Скрывает тред целиком в каталоге."
                ContentFilterField.MEDIA_NAME -> "Скрывает посты, если совпадает имя файла или путь вложения."
                ContentFilterField.MEDIA_TYPE -> "Тип вложения: изображение, GIF, видео, аудио или прочее."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        validation?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Button(
            onClick = {
                val value = pattern.trim()
                when {
                    value.isEmpty() -> validation = "Введите слово или выражение."
                    usesRegex && !ContentFilterEvaluator.isValidRegex(value) ->
                        validation = "Некорректное или слишком рискованное регулярное выражение."
                    else -> {
                        store.addRule(ContentFilterRule(pattern = value, field = field, board = board, usesRegex = usesRegex))
                        pattern = ""
                        validation = null
                    }
                }
            },
            enabled = pattern.trim().isNotEmpty()
        ) { Text("Добавить правило") }

        Text("Правила · " + filters.rules.count { it.isEnabled } + " активно",
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (filters.rules.isEmpty()) {
            Text("Правил пока нет.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            filters.rules.forEach { rule ->
                ElevatedCard {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(rule.pattern, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            Switch(checked = rule.isEnabled, onCheckedChange = { store.setRuleEnabled(rule.id, it) })
                        }
                        Text(
                            buildString {
                                append(rule.field.title)
                                if (rule.usesRegex) append(" · regex")
                                if (rule.board.isNotBlank()) append(" · /" + rule.board + "/")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { store.removeRule(rule.id) }) { Text("Удалить") }
                        }
                    }
                }
            }
        }

        HorizontalDivider()
        Text("Управление скрытием", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text("Скрытых тредов: " + filters.hiddenThreads.size)
        OutlinedButton(
            onClick = { clearAction = "hidden" },
            enabled = filters.hiddenThreads.isNotEmpty(),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Вернуть скрытые треды") }
        Text("Свёрнутых тредов: " + filters.collapsedThreads.size)
        OutlinedButton(
            onClick = { clearAction = "collapsed" },
            enabled = filters.collapsedThreads.isNotEmpty(),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Развернуть все треды") }
        Text(
            "Фильтры применяются к каталогам и лентам. Отключённые правила сохраняются. Исключения для отдельных постов доступны прямо в треде.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    clearAction?.let { action ->
        AlertDialog(
            onDismissRequest = { clearAction = null },
            title = { Text(if (action == "hidden") "Вернуть скрытые треды?" else "Развернуть свёрнутые треды?") },
            text = { Text("Будут сброшены только отметки скрытия/сворачивания. Сами треды и закладки не удаляются.") },
            confirmButton = {
                TextButton(onClick = {
                    if (action == "hidden") store.clearHiddenThreads() else store.clearCollapsedThreads()
                    clearAction = null
                }) { Text("Подтвердить") }
            },
            dismissButton = { TextButton(onClick = { clearAction = null }) { Text("Отмена") } }
        )
    }
}
