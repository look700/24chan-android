package app.chan24.android.presentation

import app.chan24.android.data.SecurePrefs
import androidx.compose.material.icons.automirrored.filled.ArrowBack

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaLibrarySettingsContent(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { SecurePrefs.open(context, "media-library-settings") }
    var rememberLast by rememberSaveable { mutableStateOf(prefs.getBoolean("mediaLibraryRememberLastSection", true)) }
    var defaultSection by rememberSaveable { mutableStateOf(prefs.getString("mediaLibraryDefaultSection", "saved") ?: "saved") }
    var defaultSort by rememberSaveable { mutableStateOf(prefs.getString("mediaLibraryDefaultSort", "newest") ?: "newest") }
    var showSaved by rememberSaveable { mutableStateOf(prefs.getBoolean("mediaLibraryShowSaved", true)) }
    var showDownloaded by rememberSaveable { mutableStateOf(prefs.getBoolean("mediaLibraryShowDownloadedThreads", true)) }
    var showCache by rememberSaveable { mutableStateOf(prefs.getBoolean("mediaLibraryShowCache", true)) }
    var gridSize by rememberSaveable { mutableFloatStateOf(prefs.getFloat("mediaLibraryGridSize", 112f).coerceIn(88f, 160f)) }
    var showFileNames by rememberSaveable { mutableStateOf(prefs.getBoolean("mediaLibraryShowFileNames", true)) }
    var showSourceInfo by rememberSaveable { mutableStateOf(prefs.getBoolean("mediaLibraryShowSourceInfo", true)) }
    var resetConfirmation by remember { mutableStateOf(false) }
    var sectionMenu by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }

    fun visibleSections(): List<Pair<String, String>> = buildList {
        if (showSaved) add("saved" to "Скачанные")
        if (showDownloaded) add("downloaded" to "Скачанные треды")
        if (showCache) add("cache" to "Кэш")
    }
    fun normalizeSections() {
        if (!showSaved && !showDownloaded && !showCache) showSaved = true
        val visible = visibleSections()
        if (visible.none { it.first == defaultSection }) defaultSection = visible.first().first
        prefs.edit()
            .putBoolean("mediaLibraryShowSaved", showSaved)
            .putBoolean("mediaLibraryShowDownloadedThreads", showDownloaded)
            .putBoolean("mediaLibraryShowCache", showCache)
            .putString("mediaLibraryDefaultSection", defaultSection)
            .apply()
    }

    Column(Modifier.fillMaxSize()) {
        CenterAlignedTopAppBar(title = { Text("Настройки медиатеки") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") }
        })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Открытие медиатеки", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            MediaSettingSwitch("Запоминать последний раздел", rememberLast) {
                rememberLast = it
                prefs.edit().putBoolean("mediaLibraryRememberLastSection", it).apply()
            }
            if (!rememberLast) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Открывать по умолчанию", Modifier.weight(1f))
                    Box {
                        TextButton(onClick = { sectionMenu = true }) {
                            Text(visibleSections().firstOrNull { it.first == defaultSection }?.second ?: "Скачанные")
                        }
                        ModernDropdownMenu(expanded = sectionMenu, onDismissRequest = { sectionMenu = false }) {
                            visibleSections().forEach { (key, title) ->
                                ModernDropdownMenuItem(text = { Text(title) }, onClick = {
                                    defaultSection = key
                                    prefs.edit().putString("mediaLibraryDefaultSection", key).apply()
                                    sectionMenu = false
                                })
                            }
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Сортировка по умолчанию", Modifier.weight(1f))
                Box {
                    TextButton(onClick = { sortMenu = true }) {
                        Text(when (defaultSort) {
                            "oldest" -> "Сначала старые"
                            "largest" -> "Сначала большие"
                            "name" -> "По имени"
                            "source" -> "По источнику"
                            else -> "Сначала новые"
                        })
                    }
                    ModernDropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        listOf("newest" to "Сначала новые", "oldest" to "Сначала старые",
                            "largest" to "Сначала большие", "name" to "По имени", "source" to "По источнику")
                            .forEach { (key, title) ->
                                ModernDropdownMenuItem(text = { Text(title) }, onClick = {
                                    defaultSort = key
                                    prefs.edit().putString("mediaLibraryDefaultSort", key).apply()
                                    sortMenu = false
                                })
                            }
                    }
                }
            }

            HorizontalDivider()
            Text("Разделы медиатеки", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            MediaSettingSwitch("Сохранённые файлы", showSaved, enabled = !(showSaved && !showDownloaded && !showCache)) { showSaved = it; normalizeSections() }
            MediaSettingSwitch("Скачанные треды", showDownloaded, enabled = !(showDownloaded && !showSaved && !showCache)) { showDownloaded = it; normalizeSections() }
            MediaSettingSwitch("Кэш", showCache, enabled = !(showCache && !showSaved && !showDownloaded)) { showCache = it; normalizeSections() }
            Text("Хотя бы один раздел должен оставаться доступным. Скрытие раздела не удаляет файлы.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            HorizontalDivider()
            Text("Отображение", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Размер карточек", Modifier.weight(1f))
                Text(gridSize.toInt().toString() + " dp", style = MaterialTheme.typography.labelLarge)
            }
            Slider(value = gridSize, onValueChange = {
                gridSize = it
                prefs.edit().putFloat("mediaLibraryGridSize", it).apply()
            }, valueRange = 88f..160f, steps = 8)
            Row {
                Text("Компактно", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Крупно", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            MediaSettingSwitch("Показывать имена файлов", showFileNames) {
                showFileNames = it
                prefs.edit().putBoolean("mediaLibraryShowFileNames", it).apply()
            }
            MediaSettingSwitch("Показывать доску и источник", showSourceInfo) {
                showSourceInfo = it
                prefs.edit().putBoolean("mediaLibraryShowSourceInfo", it).apply()
            }
            Text("Эти параметры относятся только к карточкам медиатеки и не меняют отображение вложений в тредах и галерее.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            HorizontalDivider()
            OutlinedButton(onClick = { resetConfirmation = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Вернуть настройки медиатеки по умолчанию")
            }
            Text("Сброс меняет только параметры медиатеки и не удаляет сохранённые файлы.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (resetConfirmation) {
        AlertDialog(
            onDismissRequest = { resetConfirmation = false },
            title = { Text("Сбросить настройки медиатеки?") },
            text = { Text("Будут сброшены только параметры отображения и открытия медиатеки. Сохранённые файлы не затрагиваются.") },
            confirmButton = {
                TextButton(onClick = {
                    rememberLast = true; defaultSection = "saved"; defaultSort = "newest"
                    showSaved = true; showDownloaded = true; showCache = true
                    gridSize = 112f; showFileNames = true; showSourceInfo = true
                    prefs.edit()
                        .putBoolean("mediaLibraryRememberLastSection", true)
                        .putString("mediaLibraryDefaultSection", "saved")
                        .putString("mediaLibraryDefaultSort", "newest")
                        .putBoolean("mediaLibraryShowSaved", true)
                        .putBoolean("mediaLibraryShowDownloadedThreads", true)
                        .putBoolean("mediaLibraryShowCache", true)
                        .putFloat("mediaLibraryGridSize", 112f)
                        .putBoolean("mediaLibraryShowFileNames", true)
                        .putBoolean("mediaLibraryShowSourceInfo", true)
                        .putString("mediaLibraryLastSection", "saved")
                        .apply()
                    resetConfirmation = false
                }) { Text("Сбросить") }
            },
            dismissButton = { TextButton(onClick = { resetConfirmation = false }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun MediaSettingSwitch(
    title: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}
