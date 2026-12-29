package app.chan24.android.presentation

import app.chan24.android.data.SecurePrefs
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
fun AppearanceSettingsContent() {
    val context = LocalContext.current
    val prefs = remember { SecurePrefs.open(context, "app-settings") }
    var style by rememberSaveable { mutableStateOf(prefs.getString("appearanceStyle", "modern") ?: "modern") }
    var theme by rememberSaveable { mutableIntStateOf(prefs.getInt("theme", 0).coerceIn(0, 2)) }
    var fontFamily by rememberSaveable { mutableStateOf(prefs.getString("appearanceFontFamily", "styleDefault") ?: "styleDefault") }
    var density by rememberSaveable { mutableStateOf(prefs.getString("appearanceLayoutDensity", "styleDefault") ?: "styleDefault") }
    var fontStep by rememberSaveable { mutableIntStateOf(prefs.getInt("fontStep", 2).coerceIn(0, 6)) }
    var postFontSize by rememberSaveable { mutableFloatStateOf(prefs.getFloat("postFontSize", 17f).coerceIn(12f, 26f)) }
    var metadataFontSize by rememberSaveable { mutableFloatStateOf(prefs.getFloat("postMetadataFontSize", 12f).coerceIn(9f, 16f)) }
    var lightFont by rememberSaveable { mutableStateOf(prefs.getBoolean("lightFont", false)) }
    var relativeTime by rememberSaveable { mutableStateOf(prefs.getBoolean("relativeTime", false)) }
    var dateUS by rememberSaveable { mutableStateOf(prefs.getBoolean("dateUS", false)) }
    var thumbSize by rememberSaveable { mutableFloatStateOf(prefs.getFloat("thumbSize", 110f).coerceIn(80f, 180f)) }
    var blurThumbs by rememberSaveable { mutableStateOf(prefs.getBoolean("blurThumbs", false)) }
    var showReactions by rememberSaveable { mutableStateOf(prefs.getBoolean("showReactions", true)) }
    var fontMenu by remember { mutableStateOf(false) }
    var densityMenu by remember { mutableStateOf(false) }

    fun saveString(key: String, value: String) = prefs.edit().putString(key, value).apply()
    fun saveBoolean(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Готовые стили", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        ReaderStyle.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { option ->
                    val raw = when (option) {
                        ReaderStyle.DVACH -> "dvach"
                        ReaderStyle.FOUR_CHAN -> "fourChan"
                        ReaderStyle.MODERN -> "modern"
                        ReaderStyle.AMOLED -> "amoled"
                        ReaderStyle.TERMINAL -> "terminal"
                        ReaderStyle.PAPER -> "paper"
                    }
                    ElevatedCard(
                        onClick = { style = raw; saveString("appearanceStyle", raw) },
                        modifier = Modifier.weight(1f),
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = if (style == raw) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(option.title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            Text(option.subtitle, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (style == raw) Text("Выбрано", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Text("Стили меняют визуальное оформление, но не функции, навигацию и поведение приложения.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        HorizontalDivider()
        Text("Цветовая схема", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "Системная", 1 to "Светлая", 2 to "Тёмная").forEach { (value, title) ->
                FilterChip(selected = theme == value, onClick = {
                    theme = value
                    prefs.edit().putInt("theme", value).apply()
                }, label = { Text(title) })
            }
        }

        HorizontalDivider()
        Text("Плотность и компоновка", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Плотность интерфейса", Modifier.weight(1f))
            Box {
                TextButton(onClick = { densityMenu = true }) {
                    Text(when (density) {
                        "compact" -> "Компактная"
                        "standard" -> "Стандартная"
                        "spacious" -> "Свободная"
                        else -> "Как в стиле"
                    })
                }
                ModernDropdownMenu(expanded = densityMenu, onDismissRequest = { densityMenu = false }) {
                    listOf("styleDefault" to "Как задумано в стиле", "compact" to "Компактная",
                        "standard" to "Стандартная", "spacious" to "Свободная").forEach { (key, title) ->
                        ModernDropdownMenuItem(text = { Text(title) }, onClick = {
                            density = key; saveString("appearanceLayoutDensity", key); densityMenu = false
                        })
                    }
                }
            }
        }

        HorizontalDivider()
        Text("Типографика", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Шрифт интерфейса", Modifier.weight(1f))
            Box {
                TextButton(onClick = { fontMenu = true }) {
                    Text(when (fontFamily) {
                        "system" -> "Системный"
                        "rounded" -> "Округлый"
                        "serif" -> "С засечками"
                        "monospaced" -> "Моноширинный"
                        else -> "Как задумано в стиле"
                    })
                }
                ModernDropdownMenu(expanded = fontMenu, onDismissRequest = { fontMenu = false }) {
                    listOf("styleDefault" to "Как задумано в стиле", "system" to "Системный",
                        "rounded" to "Округлый", "serif" to "С засечками", "monospaced" to "Моноширинный")
                        .forEach { (key, title) ->
                            ModernDropdownMenuItem(text = { Text(title) }, onClick = {
                                fontFamily = key; saveString("appearanceFontFamily", key); fontMenu = false
                            })
                        }
                }
            }
        }
        Text("Пример текста поста: >>123456 — цитата, обычный текст остаётся читаемым и на русском языке.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)

        HorizontalDivider()
        Text("Размеры и насыщенность текста", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text("Размер интерфейса: " + (fontStep + 1) + " из 7")
        Slider(value = fontStep.toFloat(), onValueChange = {
            fontStep = it.toInt().coerceIn(0, 6)
            prefs.edit().putInt("fontStep", fontStep).apply()
        }, valueRange = 0f..6f, steps = 5)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Размер текста постов", Modifier.weight(1f))
            Text(postFontSize.toInt().toString() + " sp", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(value = postFontSize, onValueChange = {
            postFontSize = it; prefs.edit().putFloat("postFontSize", it).apply()
        }, valueRange = 12f..26f, steps = 13)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Размер метаданных постов", Modifier.weight(1f))
            Text(metadataFontSize.toInt().toString() + " sp", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(value = metadataFontSize, onValueChange = {
            metadataFontSize = it; prefs.edit().putFloat("postMetadataFontSize", it).apply()
        }, valueRange = 9f..16f, steps = 6)
        AppearanceSwitch("Тонкий шрифт в постах", lightFont) {
            lightFont = it; saveBoolean("lightFont", it)
        }

        HorizontalDivider()
        Text("Детали отображения", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        AppearanceSwitch("Время «5 мин. назад» вместо даты", relativeTime) {
            relativeTime = it; saveBoolean("relativeTime", it)
        }
        AppearanceSwitch("Дата в американском формате", dateUS) {
            dateUS = it; saveBoolean("dateUS", it)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Размер миниатюр", Modifier.weight(1f))
            Text(thumbSize.toInt().toString() + " dp", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(value = thumbSize, onValueChange = {
            thumbSize = it; prefs.edit().putFloat("thumbSize", it).apply()
        }, valueRange = 80f..180f, steps = 9)
        AppearanceSwitch("Размывать миниатюры", blurThumbs) {
            blurThumbs = it; saveBoolean("blurThumbs", it)
        }
        AppearanceSwitch("Показывать реакции", showReactions) {
            showReactions = it; saveBoolean("showReactions", it)
        }

        HorizontalDivider()
        ElevatedCard {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Предпросмотр", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("№ 123456 · Аноним · OP", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Пример поста в выбранном стиле. Размер текста и метаданных меняется вместе с настройками.",
                    style = MaterialTheme.typography.bodyMedium)
                Text("> Цитата из другого поста", color = MaterialTheme.colorScheme.tertiary)
                Text(">>123456", color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun AppearanceSwitch(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
