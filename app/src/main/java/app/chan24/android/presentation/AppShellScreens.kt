package app.chan24.android.presentation

import androidx.compose.foundation.clickable
import androidx.activity.compose.BackHandler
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import app.chan24.android.data.AppNavigationStore
import app.chan24.android.data.BoardLibraryStore
import app.chan24.android.data.ThreadLibraryStore
import app.chan24.android.data.PostingApi
import app.chan24.android.data.OfflineArchiveStore
import app.chan24.android.data.OfflineDownloadManager
import android.webkit.CookieManager
import android.webkit.WebStorage
import app.chan24.android.domain.AppTab

private data class SettingsEntry(val id: String, val title: String, val subtitle: String, val icon: String)

private val settingsEntries = listOf(
    SettingsEntry("appearance", "Темы и оформление", "Цветовая схема, шрифт и плотность интерфейса", "🎨"),
    SettingsEntry("catalog", "Каталоги", "Вид сетки, колонки, сортировка и обновление", "▦"),
    SettingsEntry("media", "Медиа и медиатека", "Просмотр, воспроизведение и параметры вложений", "▧"),
    SettingsEntry("navigation", "Вкладки и панели", "Порядок разделов, видимость и поведение навигации", "⇄"),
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
                item { Text("Навигация", Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                items(entries.filter { it.id == "navigation" }, key = { it.id }) {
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
fun SettingsCategoryScreen(
    category: String,
    onBack: () -> Unit,
    navigationStore: AppNavigationStore,
    boardLibraryStore: BoardLibraryStore,
    threadLibraryStore: ThreadLibraryStore,
    archiveStore: OfflineArchiveStore,
    downloadManager: OfflineDownloadManager,
    onOpenThread: (String, Int, String) -> Unit,
    onOpenMediaLibrary: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("app-settings", android.content.Context.MODE_PRIVATE) }
    val navigationState by navigationStore.state.collectAsStateWithLifecycle()
    val boardState by boardLibraryStore.state.collectAsStateWithLifecycle()
    var revision by remember { mutableIntStateOf(0) }
    var showOfflineArchives by rememberSaveable(category) { mutableStateOf(false) }
    BackHandler(enabled = showOfflineArchives) { showOfflineArchives = false }
    fun bool(key: String, default: Boolean) = prefs.getBoolean(key, default)
    fun setBool(key: String, value: Boolean) { prefs.edit().putBoolean(key, value).apply(); revision++ }
    val entry = settingsEntries.firstOrNull { it.id == category } ?: settingsEntries.last()
    Scaffold(topBar = {
        if (!showOfflineArchives) {
            TopAppBar(title = { Text(entry.title) }, navigationIcon = {
                TextButton(onClick = onBack) { Text("Назад") }
            })
        }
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
                "navigation" -> NavigationSettingsContent(navigationStore)
                "filters" -> {
                    PreferenceToggle("Скрывать доски 18+", boardState.hideNsfw, boardLibraryStore::setHideNsfw)
                    PreferenceInfo("Редактор скрытых слов, правил и исключений будет перенесён вместе с механизмом фильтрации.")
                }
                "privacy" -> {
                    PreferenceToggle("Отключить историю", !navigationState.historyEnabled, { disabled ->
                        navigationStore.setHistoryEnabled(!disabled)
                        if (disabled) threadLibraryStore.clearHistory()
                    })
                    PreferenceToggle("Режим паранойи", bool("paranoia", false), { setBool("paranoia", it) })
                    PreferenceInfo("При включении отключения истории очистка уже сохранённых записей и запрет новых записей будут связаны с хранилищем в следующем этапе.")
                }
                "appearance" -> {
                    PreferenceInfo("Стили iOS для переноса: Двач классический, 4chan классический, Modern, AMOLED / Midnight, Terminal / Retro и Paper / Editorial. Пока используется системная палитра Android; здесь будет единый движок оформления.")
                }
                "security" -> PreferenceInfo("Биометрическая блокировка и защита содержимого при сворачивании приложения пока не подключены. Переключатель не показываем, чтобы не создавать ложное ощущение защиты.")
                "storage" -> {
                    if (showOfflineArchives) {
                        OfflineArchiveManagementScreen(archiveStore, downloadManager,
                            onBack = { showOfflineArchives = false }, onOpenThread = onOpenThread)
                    } else {
                        val archives by archiveStore.entries.collectAsStateWithLifecycle()
                        val jobs by downloadManager.jobs.collectAsStateWithLifecycle()
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Хранилище", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("Офлайн-треды: " + archives.size + " · активные и прерванные загрузки: " + jobs.size)
                            Button(onClick = { showOfflineArchives = true }, modifier = Modifier.fillMaxWidth()) { Text("Управление скачанными тредами") }
                            OutlinedButton(onClick = onOpenMediaLibrary, modifier = Modifier.fillMaxWidth()) { Text("Открыть медиатеку") }
                            PreferenceInfo("Инструменты управления хранилищем. Списки файлов и содержимое архивов открываются в отдельных разделах, как в iOS.")
                        }
                    }
                }
                "backup" -> PreferenceInfo("Экспорт и восстановление появятся после фиксации версионируемой схемы данных и миграций.")
                "posting" -> PostingSettingsContent()
                else -> {
                    PreferenceInfo("24chan для Android. Нативный клиент 2ch и 4chan. Функции будут переноситься по единому плану совместимости с iOS.")
                }
            }
        }
    }
    @Suppress("UNUSED_EXPRESSION") revision
}

@Composable
private fun NavigationSettingsContent(store: AppNavigationStore) {
    val state by store.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth()) {
        PreferenceToggle("Автоматически скрывать нижнюю панель в открытом треде",
            state.autoHideBottomBar, store::setAutoHideBottomBar)
        PreferenceToggle("Повторное нажатие вкладки возвращает к началу",
            state.reselectTabReturnsToRoot, store::setReselectTabReturnsToRoot)
        Text("Вкладки", Modifier.padding(start = 16.dp, top = 14.dp, bottom = 6.dp),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        state.order.forEachIndexed { index, tab ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(tab.symbol, Modifier.padding(end = 10.dp), style = MaterialTheme.typography.titleMedium)
                Text(tab.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                if (tab != AppTab.SETTINGS) {
                    Switch(checked = tab !in state.hiddenTabs, onCheckedChange = { store.setTabVisible(tab, it) })
                } else {
                    Text("Всегда", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { store.moveTab(tab, -1) }, enabled = index > 0) { Text("↑") }
                TextButton(onClick = { store.moveTab(tab, 1) }, enabled = index < state.order.lastIndex) { Text("↓") }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
        PreferenceInfo("Настройки сохраняются на устройстве. Вкладка «Настройки» всегда остаётся доступной; раздел «История» скрывается при отключении истории.")
    }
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
fun MediaLibraryScreen(
    store: app.chan24.android.data.SavedMediaStore
) {
    val entries by store.entries.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf("saved") }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("all") }
    var sort by rememberSaveable { mutableStateOf("newest") }
    var pendingRemoval by remember { mutableStateOf<app.chan24.android.data.SavedMediaEntry?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { store.reconcile() }
    val visible = remember(entries, query, filter, sort) {
        entries.filter { entry ->
            val matchesQuery = query.isBlank() ||
                entry.name.contains(query, true) ||
                entry.boardId.contains(query, true) ||
                entry.threadTitle.contains(query, true) ||
                entry.postNumber.toString().contains(query)
            val matchesType = when (filter) {
                "images" -> entry.kind == app.chan24.android.domain.MediaKind.IMAGE || entry.kind == app.chan24.android.domain.MediaKind.GIF
                "video" -> entry.kind == app.chan24.android.domain.MediaKind.VIDEO || entry.kind == app.chan24.android.domain.MediaKind.VLC
                "audio" -> entry.kind == app.chan24.android.domain.MediaKind.AUDIO
                "other" -> entry.kind == app.chan24.android.domain.MediaKind.OTHER
                else -> true
            }
            matchesQuery && matchesType
        }.let { values ->
            when (sort) {
                "oldest" -> values.sortedBy { it.savedAt }
                "largest" -> values.sortedByDescending { it.sizeKb }
                "name" -> values.sortedBy { it.name.lowercase() }
                else -> values.sortedByDescending { it.savedAt }
            }
        }
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text("Медиатека", fontWeight = FontWeight.SemiBold) })
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            PrimaryTabRow(selectedTabIndex = when (section) { "downloads" -> 1; "cache" -> 2; else -> 0 }) {
                Tab(section == "saved", { section = "saved" }, text = { Text("Сохранённое") })
                Tab(section == "downloads", { section = "downloads" }, text = { Text("Архивы") })
                Tab(section == "cache", { section = "cache" }, text = { Text("Кэш") })
            }
            if (section == "saved") {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    singleLine = true, label = { Text("Поиск по имени, доске или треду") }
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("all" to "Все", "images" to "Фото", "video" to "Видео", "audio" to "Аудио", "other" to "Другие").forEach { (key, title) ->
                        FilterChip(selected = filter == key, onClick = { filter = key }, label = { Text(title) })
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { expanded = true }) { Text("Сортировка: " + when(sort) {
                            "oldest" -> "старые"; "largest" -> "размер"; "name" -> "имя"; else -> "новые"
                        }) }
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            listOf("newest" to "Сначала новые", "oldest" to "Сначала старые", "largest" to "Сначала большие", "name" to "По имени").forEach { (key, title) ->
                                DropdownMenuItem(text = { Text(title) }, onClick = { sort = key; expanded = false })
                            }
                        }
                    }
                }
                if (visible.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(if (entries.isEmpty()) "Пока нет сохранённых файлов. Сохраняйте вложения прямо из постов." else "Ничего не найдено.")
                    }
                } else {
                    LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(visible, key = { it.id }) { item ->
                            Card(Modifier.fillMaxWidth()) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(item.name, fontWeight = FontWeight.SemiBold, maxLines = 2)
                                        Text("${item.boardId} · тред №${item.threadNumber} · пост №${item.postNumber}",
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text("${item.sizeKb} КБ · ${item.kind.name.lowercase()}",
                                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    TextButton(onClick = { pendingRemoval = item }) { Text("Удалить") }
                                }
                            }
                        }
                    }
                }
            } else {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(if (section == "downloads")
                        "Здесь будут медиа из офлайн-архивов тредов. Сохранённые вручную файлы уже доступны во вкладке «Сохранённое»."
                    else "Здесь будут доступны реальные оригиналы из временного кэша. Миниатюры не считаются скачанными файлами.")
                }
            }
        }
    }
    pendingRemoval?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text("Удалить файл?") },
            text = { Text(item.name + " будет удалён из медиатеки и локального хранилища.") },
            confirmButton = {
                TextButton(onClick = {
                    val selected = item
                    pendingRemoval = null
                    scope.launch { store.remove(selected) }
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text("Отмена") } }
        )
    }
}


@Composable
private fun PostingSettingsContent() {
    val context = LocalContext.current
    val api = remember { PostingApi(context) }
    val prefs = remember { context.getSharedPreferences("app-settings", android.content.Context.MODE_PRIVATE) }
    val draftPrefs = remember { context.getSharedPreferences("posting-drafts", android.content.Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var postName by rememberSaveable { mutableStateOf(prefs.getString("postName", "") ?: "") }
    var fourChanName by rememberSaveable { mutableStateOf(prefs.getString("fourChanPostName", "") ?: "") }
    var stripMetadata by rememberSaveable { mutableStateOf(prefs.getBoolean("stripMetadata", true)) }
    var passcode by rememberSaveable { mutableStateOf("") }
    var status by remember { mutableStateOf("Статус сессии не проверен.") }
    var fourChanStatus by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val twoChanDraftCount = draftPrefs.all.keys.count { it.startsWith("draft:") }
    val fourChanDraftPrefs = remember { context.getSharedPreferences("fourchan-drafts", android.content.Context.MODE_PRIVATE) }
    val fourChanDraftCount = fourChanDraftPrefs.all.size
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("2ch", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = postName, onValueChange = { postName = it; prefs.edit().putString("postName", it).apply() },
            modifier = Modifier.fillMaxWidth(), label = { Text("Имя по умолчанию") }, singleLine = true
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Удалять EXIF и геотеги из картинок", Modifier.weight(1f))
            Switch(checked = stripMetadata, onCheckedChange = {
                stripMetadata = it; prefs.edit().putBoolean("stripMetadata", it).apply()
            })
        }
        Text("Пасскод создаёт серверную сессию. Сам код не сохраняется — хранится только cookie сайта.")
        OutlinedTextField(
            value = passcode, onValueChange = { passcode = it },
            modifier = Modifier.fillMaxWidth(), label = { Text("Пасскод 2ch") }, singleLine = true
        )
        Button(onClick = {
            scope.launch {
                busy = true
                status = try { api.passLogin(passcode); passcode = ""; "Пасскод принят сервером. Сессия создана." }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (e: Exception) { e.localizedMessage ?: "Не удалось войти." }
                busy = false
            }
        }, enabled = !busy && passcode.isNotBlank()) { Text("Войти по пасскоду") }
        OutlinedButton(onClick = {
            scope.launch {
                busy = true
                status = try { if (api.passSessionActive()) "Сервер подтвердил активную сессию без CAPTCHA." else "Сессия не действует; потребуется CAPTCHA или повторный вход." }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (e: Exception) { e.localizedMessage ?: "Не удалось проверить сессию." }
                busy = false
            }
        }, enabled = !busy) { Text("Проверить сессию") }
        TextButton(onClick = { api.logout(); status = "Локальная сессия 2ch очищена." }, enabled = !busy) { Text("Выйти из пасскода") }
        Text("Сохранённые черновики: " + twoChanDraftCount, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = {
            val edit = draftPrefs.edit()
            draftPrefs.all.keys.filter { it.startsWith("draft:") }.forEach { edit.remove(it) }
            edit.apply()
            status = "Черновики 2ch удалены."
        }, enabled = twoChanDraftCount > 0) { Text("Удалить все черновики Двача") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider()
        Text("4chan", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = fourChanName, onValueChange = { fourChanName = it; prefs.edit().putString("fourChanPostName", it).apply() },
            modifier = Modifier.fillMaxWidth(), label = { Text("Имя по умолчанию для 4chan") }, singleLine = true
        )
        Text("Форма, CAPTCHA и вложения работают через сайт внутри приложения. Cookies сохраняются между открытиями.")
        Text("Черновики 4chan: " + fourChanDraftCount, style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = {
            busy = true
            CookieManager.getInstance().removeAllCookies {
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
                fourChanStatus = "Cookies и локальные данные WebView очищены."
                busy = false
            }
        }, enabled = !busy) { Text("Очистить сессию 4chan") }
        OutlinedButton(onClick = {
            val cookies = CookieManager.getInstance().getCookie("https://boards.4chan.org")
            fourChanStatus = if (cookies.isNullOrBlank()) "Локальные cookies 4chan не найдены." else "Локальные cookies 4chan сохранены. Это не гарантирует активность 4chan Pass."
        }, enabled = !busy) { Text("Проверить состояние сессии") }
        TextButton(onClick = {
            fourChanDraftPrefs.edit().clear().apply()
            fourChanStatus = "Черновики 4chan удалены."
        }, enabled = fourChanDraftCount > 0) { Text("Удалить черновики 4chan") }
        fourChanStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Text("Для нового треда 4chan требует изображение. Сайт может потребовать ожидание после CAPTCHA. Режим паранойи должен отключать сохранение черновиков; файлы и CAPTCHA в черновики не включаются.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
