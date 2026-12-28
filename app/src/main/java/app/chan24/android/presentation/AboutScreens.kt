package app.chan24.android.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chan24.android.BuildConfig
import app.chan24.android.data.AppLog

private data class FaqItem(val title: String, val text: String)
private data class FaqSection(val title: String, val items: List<FaqItem>)

private val faqData = listOf(
    FaqSection("Основы", listOf(
        FaqItem("Что умеет приложение", "24chan — клиент имиджборд 2ch и 4chan: список досок, каталог тредов с превью, чтение треда, просмотр и скачивание медиа, ответы и новые треды, перевод постов 4chan."),
        FaqItem("Как открыть тред", "Вкладка «Доски» → выберите доску → в каталоге нажмите на тред. Каталог сортируется и фильтруется из меню по названию доски, ищется через лупу и обновляется потягиванием вниз."),
        FaqItem("Панели при прокрутке", "В треде верхняя панель скрывается при прокрутке вниз. Отключается в Настройки → Чтение. Нижняя панель вкладок скрывается в открытом треде, если включено в Настройки → Вкладки и панели.")
    )),
    FaqSection("Чтение треда", listOf(
        FaqItem("Ответы и ветки", "Под постом, на который отвечали, есть надпись «N ответов». Нажмите на неё — откроется окно с постом и ответами, по веткам можно идти дальше."),
        FaqItem("Ссылки >>123", "Ссылки вида >>123 открывают нужный пост."),
        FaqItem("Спойлеры", "Спойлеры скрыты серым. Кнопка «Показать спойлеры» под постом раскрывает их."),
        FaqItem("Бегунок прокрутки", "В больших тредах у правого края появляется полоска. Зажмите её и ведите вверх или вниз, чтобы быстро пролистать тред. Рядом показывается номер поста."),
        FaqItem("Перевод", "Для постов 4chan в меню поста («⋮») есть «Перевести». Текст открывается в Google Переводчике."),
        FaqItem("Поиск по треду", "Лупа вверху открывает поиск по тексту, автору, файлам и номеру; стрелки переходят между совпадениями."),
        FaqItem("Новые посты", "Тред обновляется сам раз в 30 секунд (выключается в Настройках). Кнопка обновления вверху обновляет вручную, а также можно потянуть ленту вниз."),
        FaqItem("Меню треда", "Нажмите на название треда: галерея, «Только медиа», закладки, добавление в подборку, переходы по треду, скачивание, ссылка и открытие в браузере.")
    )),
    FaqSection("4chan", listOf(
        FaqItem("Чем отличается", "Постинг на 4chan идёт через встроенную форму официального сайта: CAPTCHA и ограничения обрабатывает сайт. Для нового треда обязательно изображение. Просмотров у тредов нет."),
        FaqItem("Если не открывается", "4chan может блокироваться частью провайдеров и VPN. Проверьте, открывается ли boards.4chan.org в браузере.")
    )),
    FaqSection("Постинг на 2ch", listOf(
        FaqItem("Ответ и новый тред", "Кнопка ответа вверху треда открывает форму. В каталоге кнопка «+» создаёт тред. После «Отправить» нужно пройти капчу."),
        FaqItem("Файлы в посте", "Из JPEG и PNG по умолчанию удаляются EXIF и геотеги (выключается в Настройки → Публикация постов)."),
        FaqItem("Черновики", "Для каждого треда можно вести независимые черновики; текст и вложения сохраняются автоматически. Режим паранойи отключает автосохранение."),
        FaqItem("Мои посты", "Отправленные из приложения посты помечаются «МОЙ ПОСТ», ответы на них — «ОТВЕТ НА МОЙ ПОСТ». Удаление записи убирает только локальное отслеживание."),
        FaqItem("Если не отправляется", "Красная строка в форме показывает ответ сайта. Если связь оборвалась, сначала проверьте тред: пост мог успеть опубликоваться.")
    )),
    FaqSection("Медиа", listOf(
        FaqItem("Просмотр", "Нажмите на миниатюру. Картинка масштабируется щипком или двойным касанием, листается влево и вправо, закрывается жестом вниз или кнопкой. В меню действий можно поделиться файлом или сохранить изображение и видео в галерею."),
        FaqItem("Видео", "Видеоплеер поддерживает паузу, перемотку, скорость и отключение звука; встроенное видео можно открыть на весь экран."),
        FaqItem("Поиск похожих", "В просмотрщике кнопка «Поиск» открывает Google Lens или Яндекс по адресу картинки."),
        FaqItem("Галерея", "Меню треда → «Галерея» показывает все файлы сеткой."),
        FaqItem("Скачивание", "«Скачать тред» сохраняет посты и вложения для чтения без сети. «Сохранить медиа» добавляет вложения в медиатеку приложения; экспорт в галерею и отправка файла доступны в просмотрщике.")
    )),
    FaqSection("Закладки, история, фильтры", listOf(
        FaqItem("Закладки и подборки", "Закладка ставится из каталога или меню треда. Закладки можно распределять по папкам, а независимые подборки тредов собирать из меню треда или массового выбора закладок. При открытии списка проверка активности выполняется не чаще раза в 15 минут; потягивание вниз запускает принудительное обновление."),
        FaqItem("История", "Последние открытые треды. В Настройки → Приватность историю можно отключить полностью."),
        FaqItem("Фильтры", "Настройки → Фильтры содержимого: скрытые слова, правила по автору, ID, стране, флагу и трипкоду, скрытие 18+."),
        FaqItem("Режим паранойи", "Не записывает новые посещения, отметки прочтения и позиции прокрутки, отключает временные сетевые кэши и журнал событий. Ранее сохранённые закладки, история, архивы и медиа остаются.")
    )),
    FaqSection("Защита", listOf(
        FaqItem("Блокировка приложения", "Настройки → Защита приложения → блокировка биометрией или кодом устройства. Приложение закрывается заглушкой при запуске и при возврате из фона."),
        FaqItem("Скрытие экрана", "«Скрывать содержимое в списке приложений» убирает снимок приложения из списка недавних задач. Отдельная настройка «Защищать экран от скриншотов и записи» блокирует снимки и запись экрана. На Android 12 и старше системное ограничение для скрытия снимка также блокирует скриншоты.")
    ))
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutContent() {
    var page by rememberSaveable { mutableStateOf("home") }
    BackHandler(enabled = page != "home") { page = "home" }
    when (page) {
        "faq" -> FaqPage(onBack = { page = "home" })
        "log" -> LogPage(onBack = { page = "home" })
        else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            ListItem(
                headlineContent = { Text("Справка и FAQ", fontWeight = FontWeight.Medium) },
                supportingContent = { Text("Как пользоваться приложением") },
                trailingContent = { Text("›", style = MaterialTheme.typography.titleLarge) },
                modifier = Modifier.clickable { page = "faq" }
            )
            ListItem(
                headlineContent = { Text("Журнал", fontWeight = FontWeight.Medium) },
                supportingContent = { Text("Сетевые ошибки и ошибки отправки") },
                trailingContent = { Text("›", style = MaterialTheme.typography.titleLarge) },
                modifier = Modifier.clickable { page = "log" }
            )
            HorizontalDivider()
            ListItem(headlineContent = { Text("Версия") }, trailingContent = { Text(BuildConfig.VERSION_NAME) })
            ListItem(headlineContent = { Text("Сборка") }, trailingContent = { Text(BuildConfig.VERSION_CODE.toString()) })
            Card(Modifier.fillMaxWidth().padding(16.dp)) {
                Text(
                    "24chan для Android — нативный клиент 2ch и 4chan. Приложение не использует аккаунты, аналитику и сторонние трекеры; данные хранятся на устройстве.",
                    Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FaqPage(onBack: () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(setOf<String>()) }
    Column(Modifier.fillMaxSize()) {
        SubPageBar("Справка и FAQ", onBack)
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            faqData.forEach { section ->
                item(key = "s:" + section.title) {
                    Text(section.title, Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                items(section.items, key = { section.title + "/" + it.title }) { item ->
                    val id = section.title + "/" + item.title
                    val open = id in expanded
                    Column(Modifier.fillMaxWidth().clickable { expanded = if (open) expanded - id else expanded + id }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(item.title, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
                        }
                        if (open) Text(item.text, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogPage(onBack: () -> Unit) {
    val entries by AppLog.entries.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        SubPageBar("Журнал", onBack) {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Действия") }
                ModernDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    ModernDropdownMenuItem(text = { Text("Скопировать всё") }, onClick = {
                        menu = false
                        clipboard.setText(AnnotatedString(AppLog.report("24chan Android ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")))
                        copied = true
                    })
                    ModernDropdownMenuItem(text = { Text("Очистить") }, onClick = { menu = false; AppLog.clear() })
                }
            }
        }
        if (copied) Text("Отчёт скопирован в буфер обмена.", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
        if (entries.isEmpty()) {
            Text("Журнал пуст. Здесь появятся сетевые ошибки, ошибки разбора и ответы сайта при отправке постов.",
                Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(entries.asReversed(), key = { it.time.toString() + it.tag + it.text.hashCode() }) { entry ->
                Column {
                    Text("${AppLog.timeText(entry.time)} · ${entry.tag}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SelectionContainer { Text(entry.text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                }
            }
        }
        Text("Токены, пасскоды и тексты ваших постов в журнал не попадают. В режиме паранойи журнал не ведётся.",
            Modifier.padding(16.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SubPageBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        actions()
    }
}
