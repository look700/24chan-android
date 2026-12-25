package app.chan24.android.presentation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private data class SettingsEntry(val id: String, val title: String, val subtitle: String, val icon: String)

private val settingsEntries = listOf(
    SettingsEntry("appearance", "Темы и оформление", "Цветовая схема, шрифт и плотность интерфейса", "🎨"),
    SettingsEntry("catalog", "Каталоги", "Вид сетки, колонки, сортировка и обновление", "▦"),
    SettingsEntry("media", "Медиа и медиатека", "Просмотр, воспроизведение и параметры вложений", "▧"),
    SettingsEntry("reading", "Чтение", "Плотность постов, панели и автообновление", "☷"),
    SettingsEntry("filters", "Фильтры содержимого", "18+, скрытые слова и правила фильтрации", "▽"),
    SettingsEntry("privacy", "Приватность и поведение", "История, локальные данные и режим паранойи", "◉"),
    SettingsEntry("security", "Защита приложения", "Блокировка и защита данных", "▣"),
    SettingsEntry("storage", "Хранилище и очистка", "Кэш, архивы и сохранённые файлы", "▤"),
    SettingsEntry("backup", "Резервная копия", "Экспорт и восстановление настроек и данных", "↻"),
    SettingsEntry("posting", "Публикация постов", "Имена, сессии, черновики и вложения", "➤"),
    SettingsEntry("about", "Справка и сведения", "Помощь, версия и информация о приложении", "ⓘ")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsHomeScreen(onOpenCategory: (String) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val entries = remember(search) {
        if (search.isBlank()) settingsEntries else settingsEntries.filter {
            it.title.contains(search, true) || it.subtitle.contains(search, true)
        }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("Настройки", fontWeight = FontWeight.SemiBold) }) }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            OutlinedTextField(
                value = search, onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                singleLine = true, label = { Text("Поиск по настройкам") }
            )
            LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                item { Text("Интерфейс", Modifier.padding(start = 8.dp, top = 8.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                items(entries.filter { it.id in setOf("appearance", "catalog", "media") }, key = { it.id }) {
                    SettingsRow(it, onOpenCategory)
                }
                item { Text("Чтение", Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                items(entries.filter { it.id in setOf("reading", "filters") }, key = { it.id }) {
                    SettingsRow(it, onOpenCategory)
                }
                item { Text("Приватность и защита", Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                items(entries.filter { it.id in setOf("privacy", "security") }, key = { it.id }) {
                    SettingsRow(it, onOpenCategory)
                }
                item { Text("Данные", Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                items(entries.filter { it.id in setOf("storage", "backup") }, key = { it.id }) {
                    SettingsRow(it, onOpenCategory)
                }
                item { Text("Дополнительно", Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                items(entries.filter { it.id in setOf("posting", "about") }, key = { it.id }) {
                    SettingsRow(it, onOpenCategory)
                }
            }
        }
    }
}

@Composable
private fun SettingsRow(entry: SettingsEntry, onClick: (String) -> Unit) {
    ListItem(
        headlineContent = { Text(entry.title, fontWeight = FontWeight.Medium) },
        supportingContent = { Text(entry.subtitle) },
        leadingContent = { Text(entry.icon, style = MaterialTheme.typography.titleLarge) },
        trailingContent = { Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        modifier = Modifier.clickable { onClick(entry.id) }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsCategoryScreen(category: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("app-settings", android.content.Context.MODE_PRIVATE) }
    var revision by remember { mutableIntStateOf(0) }
    fun bool(key: String, default: Boolean) = prefs.getBoolean(key, default)
    fun setBool(key: String, value: Boolean) { prefs.edit().putBoolean(key, value).apply(); revision++ }
    val entry = settingsEntries.firstOrNull { it.id == category } ?: settingsEntries.last()
    Scaffold(topBar = {
        TopAppBar(title = { Text(entry.title) }, navigationIcon = {
            TextButton(onClick = onBack) { Text("Назад") }
        })
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            when (category) {
                "catalog" -> {
                    PreferenceToggle("Режим сетки по умолчанию", bool("catalogGrid", false), { setBool("catalogGrid", it) })
                    PreferenceInfo("Количество колонок и сортировка будут подключены к каталогу отдельным этапом; здесь сохраняется базовый переключатель.")
                }
                "media" -> {
                    PreferenceToggle("Режим только текста (без медиа)", bool("disableMedia", false), { setBool("disableMedia", it) })
                    PreferenceToggle("Показывать расширение файла", bool("showMediaExt", false), { setBool("showMediaExt", it) })
                    PreferenceToggle("Показывать размер файла", bool("showMediaSize", false), { setBool("showMediaSize", it) })
                    PreferenceToggle("Раскрывать изображения в тредах", bool("expandThreads", false), { setBool("expandThreads", it) })
                    PreferenceInfo("Галерея, сохранённые медиа и очередь загрузок будут подключены к этим настройкам при реализации медиатеки.")
                }
                "reading" -> {
                    PreferenceToggle("Автообновление каталога", bool("autoRefreshCatalog", false), { setBool("autoRefreshCatalog", it) })
                    PreferenceToggle("Автообновление постов", bool("autoRefresh", true), { setBool("autoRefresh", it) })
                    PreferenceToggle("Скрывать верхнюю панель при прокрутке", bool("hideTopBar", true), { setBool("hideTopBar", it) })
                    PreferenceToggle("Скрывать медиа при чтении", bool("readingHideMedia", false), { setBool("readingHideMedia", it) })
                    PreferenceInfo("Плотность постов и поведение панелей будут применяться единым слоем оформления, чтобы одинаково работать во всех экранах.")
                }
                "filters" -> {
                    PreferenceToggle("Скрывать доски 18+", bool("hideNSFW", false), { setBool("hideNSFW", it) })
                    PreferenceInfo("Редактор скрытых слов, правил и исключений будет перенесён вместе с механизмом фильтрации.")
                }
                "privacy" -> {
                    PreferenceToggle("Отключить историю", bool("disableHistory", false), { setBool("disableHistory", it) })
                    PreferenceToggle("Режим паранойи", bool("paranoia", false), { setBool("paranoia", it) })
                    PreferenceInfo("При включении отключения истории очистка уже сохранённых записей и запрет новых записей будут связаны с хранилищем в следующем этапе.")
                }
                "appearance" -> {
                    PreferenceInfo("Стили iOS для переноса: Двач классический, 4chan классический, Modern, AMOLED / Midnight, Terminal / Retro и Paper / Editorial. Пока используется системная палитра Android; здесь будет единый движок оформления.")
                }
                "security" -> PreferenceInfo("Биометрическая блокировка и защита содержимого при сворачивании приложения пока не подключены. Переключатель не показываем, чтобы не создавать ложное ощущение защиты.")
                "storage" -> PreferenceInfo("Раздел будет управлять отдельно HTTP-кэшем, медиакэшем, офлайн-архивами и сохранёнными файлами. Сейчас эти категории ещё не разделены.")
                "backup" -> PreferenceInfo("Экспорт и восстановление появятся после фиксации версионируемой схемы данных и миграций.")
                "posting" -> PreferenceInfo("Публикация, CAPTCHA, сессии и черновики будут перенесены как отдельный законченный поток для каждого движка.")
                else -> {
                    PreferenceInfo("24chan для Android. Нативный клиент 2ch и 4chan. Функции будут переноситься по единому плану совместимости с iOS.")
                }
            }
        }
    }
    @Suppress("UNUSED_EXPRESSION") revision
}

@Composable
private fun PreferenceToggle(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    ListItem(headlineContent = { Text(title) }, trailingContent = {
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    })
}

@Composable
private fun PreferenceInfo(message: String) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(message, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaLibraryScreen() {
    var section by rememberSaveable { mutableStateOf("saved") }
    Scaffold(topBar = { TopAppBar(title = { Text("Медиа", fontWeight = FontWeight.SemiBold) }) }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            PrimaryTabRow(selectedTabIndex = when (section) { "downloads" -> 1; "cache" -> 2; else -> 0 }) {
                Tab(section == "saved", { section = "saved" }, text = { Text("Сохранённое") })
                Tab(section == "downloads", { section = "downloads" }, text = { Text("Загрузки") })
                Tab(section == "cache", { section = "cache" }, text = { Text("Кэш") })
            }
            val (title, message) = when (section) {
                "downloads" -> "Медиа из офлайн-тредов" to "Здесь будут вложения из скачанных тредов с переходом к исходному посту."
                "cache" -> "Кэш изображений" to "Здесь появятся объём, сортировка и очистка временного кэша отдельно от сохранённых файлов."
                else -> "Сохранённые медиа" to "Сохраняйте изображения и видео из постов. Здесь будут фильтры по типу, доске и исходному треду."
            }
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("▧", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
