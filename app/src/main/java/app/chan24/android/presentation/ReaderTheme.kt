package app.chan24.android.presentation

import app.chan24.android.data.SecurePrefs
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext

enum class ReaderStyle(val title: String, val subtitle: String) {
    DVACH("Двач — классический", "Знакомое оформление 2ch.su"),
    FOUR_CHAN("4chan — классический", "Классическая палитра 4chan"),
    MODERN("Modern iOS", "Современный нативный интерфейс"),
    AMOLED("AMOLED / Midnight", "Минимализм и глубокий чёрный"),
    TERMINAL("Terminal / Retro", "Моноширинная ретро-эстетика"),
    PAPER("Paper / Editorial", "Тёплая бумага и спокойная типографика");

    val defaultFont: String
        get() = when (this) {
            TERMINAL -> "monospaced"
            PAPER -> "serif"
            else -> "system"
        }

    val defaultDensity: String
        get() = when (this) {
            DVACH, FOUR_CHAN, AMOLED, TERMINAL -> "compact"
            MODERN -> "standard"
            PAPER -> "spacious"
        }

    companion object {
        fun from(raw: String?): ReaderStyle = entries.firstOrNull { it.name.equals(raw, true) }
            ?: when (raw) {
                "dvach" -> DVACH
                "fourChan" -> FOUR_CHAN
                "modern" -> MODERN
                "amoled" -> AMOLED
                "terminal" -> TERMINAL
                "paper" -> PAPER
                else -> MODERN
            }
    }
}

data class ReaderMetrics(
    val cardPadding: Int = 10,
    val postElementSpacing: Int = 8,
    val threadPostSpacing: Int = 10,
    val catalogContentSpacing: Int = 7,
    val cardCornerRadius: Int = 14,
    val thumbSize: Int = 110,
    val postFontSize: Float = 17f,
    val metadataFontSize: Float = 12f,
    val fontFamily: FontFamily = FontFamily.Default,
    val lightFont: Boolean = false,
    val blurThumbs: Boolean = false,
    val showReactions: Boolean = true,
    val relativeTime: Boolean = false,
    val dateUS: Boolean = false
)

val LocalReaderMetrics = compositionLocalOf { ReaderMetrics() }
val LocalReaderStyle = compositionLocalOf { ReaderStyle.MODERN }

data class ReaderPostPalette(val opSurface: Color, val replySurface: Color, val separator: Color)
val LocalReaderPostPalette = compositionLocalOf {
    ReaderPostPalette(Color.White, Color.White, Color.LightGray)
}

private data class ReaderPalette(
    val canvas: Color,
    val surface: Color,
    val postSurface: Color,
    val replySurface: Color,
    val text: Color,
    val secondaryText: Color,
    val separator: Color,
    val accent: Color,
    val link: Color,
    val quote: Color,
    val bar: Color,
    val radius: Int
)

private fun palette(style: ReaderStyle, dark: Boolean): ReaderPalette {
    if (style == ReaderStyle.MODERN) {
        return if (dark) ReaderPalette(
            Color(0xFF1C1B1F), Color(0xFF29282D), Color(0xFF29282D), Color(0xFF242329),
            Color(0xFFE6E1E9), Color(0xFFCAC4D0), Color(0xFF49454F), Color(0xFFD0BCFF),
            Color(0xFFD0BCFF), Color(0xFF9CCC65), Color(0xFF1C1B1F), 14
        ) else ReaderPalette(
            Color(0xFFF7F5FA), Color(0xFFFFFFFF), Color(0xFFFFFFFF), Color(0xFFF4F0F7),
            Color(0xFF1C1B1F), Color(0xFF625D68), Color(0xFFD8D3DD), Color(0xFF6750A4),
            Color(0xFF315CA8), Color(0xFF38834A), Color(0xFFFFFFFF), 14
        )
    }
    return when (style) {
        ReaderStyle.DVACH -> if (dark) ReaderPalette(
            Color(0xFF1D1D1D), Color(0xFF1D1D1D), Color(0xFF1D1D1D), Color(0xFF1D1D1D),
            Color(0xFFC8C8C8), Color(0xFF8C8C8C), Color(0xFF5D5D5D), Color(0xFFFF6600),
            Color(0xFF0077A6), Color(0xFF769070), Color(0xFF232323), 0
        ) else ReaderPalette(
            Color(0xFFEEEEEE), Color(0xFFEEEEEE), Color(0xFFEEEEEE), Color(0xFFEEEEEE),
            Color(0xFF333333), Color(0xFF4F4F4F), Color(0xFFB5B5B5), Color(0xFFFF6600),
            Color(0xFF0077A6), Color(0xFF789A22), Color(0xFFCCCCCC), 0
        )
        ReaderStyle.FOUR_CHAN -> if (dark) ReaderPalette(
            Color(0xFF171820), Color(0xFF171820), Color(0xFF171820), Color(0xFF171820),
            Color(0xFFE9E9F0), Color(0xFFB0B0C0), Color(0xFF45465A), Color(0xFFB5B7E8),
            Color(0xFFB5B7E8), Color(0xFF9CCB78), Color(0xFF252633), 0
        ) else ReaderPalette(
            Color(0xFFEEF2FF), Color(0xFFEEF2FF), Color(0xFFEEF2FF), Color(0xFFEEF2FF),
            Color(0xFF000000), Color(0xFF55556A), Color(0xFFB7C5D9), Color(0xFF34345C),
            Color(0xFF34345C), Color(0xFF789922), Color(0xFFD6DAF0), 0
        )
        ReaderStyle.AMOLED -> if (dark) ReaderPalette(
            Color(0xFF000000), Color(0xFF101010), Color(0xFF111111), Color(0xFF090909),
            Color(0xFFF2F2F2), Color(0xFFA5A5A5), Color(0xFF292929), Color(0xFF83A9FF),
            Color(0xFF83A9FF), Color(0xFF8ACB7A), Color(0xFF050505), 16
        ) else ReaderPalette(
            Color(0xFFF4F4F4), Color(0xFFFFFFFF), Color(0xFFFFFFFF), Color(0xFFFAFAFA),
            Color(0xFF151515), Color(0xFF686868), Color(0xFFDDDDDD), Color(0xFF315FB5),
            Color(0xFF315FB5), Color(0xFF397A36), Color(0xFFFFFFFF), 16
        )
        ReaderStyle.TERMINAL -> if (dark) ReaderPalette(
            Color(0xFF06100B), Color(0xFF0D1C13), Color(0xFF102117), Color(0xFF0B1810),
            Color(0xFFD3F2DA), Color(0xFF8BB79A), Color(0xFF285039), Color(0xFF5FE08B),
            Color(0xFF76E6A1), Color(0xFFA0D77E), Color(0xFF0D1C13), 16
        ) else ReaderPalette(
            Color(0xFFE7F1E9), Color(0xFFF3FAF4), Color(0xFFF3FAF4), Color(0xFFEAF5EC),
            Color(0xFF183323), Color(0xFF52725C), Color(0xFFB7D0BE), Color(0xFF236A3C),
            Color(0xFF1F7040), Color(0xFF527F3A), Color(0xFFF3FAF4), 16
        )
        ReaderStyle.PAPER -> if (dark) ReaderPalette(
            Color(0xFF211F1A), Color(0xFF2B2822), Color(0xFF302C25), Color(0xFF28251F),
            Color(0xFFEFE6D6), Color(0xFFB9AD99), Color(0xFF51483A), Color(0xFFD0A57D),
            Color(0xFFDAB28A), Color(0xFFA9C27E), Color(0xFF2B2822), 16
        ) else ReaderPalette(
            Color(0xFFF1EBDD), Color(0xFFF7F2E8), Color(0xFFE9E0CE), Color(0xFFF5F0E6),
            Color(0xFF332D24), Color(0xFF756B5D), Color(0xFFD8CDBA), Color(0xFF805B3B),
            Color(0xFF805B3B), Color(0xFF647C4A), Color(0xFFFBF8F0), 16
        )
        ReaderStyle.MODERN -> error("Handled above")
    }
}

@Composable
fun ReaderTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { SecurePrefs.open(context, "app-settings") }
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val style = remember(revision) { ReaderStyle.from(prefs.getString("appearanceStyle", "modern")) }
    val colorMode = remember(revision) { prefs.getInt("theme", 0).coerceIn(0, 2) }
    val dark = when (colorMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val colors = remember(style, dark) {
        if (style == ReaderStyle.MODERN) {
            if (dark) darkColorScheme() else lightColorScheme()
        } else {
            val p = palette(style, dark)
            if (dark) darkColorScheme(
                primary = p.accent, onPrimary = Color.Black, secondary = p.link, onSecondary = Color.Black,
                tertiary = p.quote, onTertiary = Color.Black, background = p.canvas, onBackground = p.text,
                surface = p.surface, onSurface = p.text, surfaceVariant = p.postSurface,
                onSurfaceVariant = p.secondaryText, outline = p.separator, outlineVariant = p.separator,
                surfaceTint = p.accent
            ) else lightColorScheme(
                primary = p.accent, onPrimary = Color.White, secondary = p.link, onSecondary = Color.White,
                tertiary = p.quote, onTertiary = Color.White, background = p.canvas, onBackground = p.text,
                surface = p.surface, onSurface = p.text, surfaceVariant = p.postSurface,
                onSurfaceVariant = p.secondaryText, outline = p.separator, outlineVariant = p.separator,
                surfaceTint = p.accent
            )
        }
    }
    val postPalette = remember(style, dark) {
        val p = palette(style, dark)
        ReaderPostPalette(p.postSurface, p.replySurface, p.separator)
    }
    val fontFamilyRaw = remember(revision) { prefs.getString("appearanceFontFamily", "styleDefault") ?: "styleDefault" }
    val fontFamily = when (if (fontFamilyRaw == "styleDefault") style.defaultFont else fontFamilyRaw) {
        "rounded" -> FontFamily.SansSerif
        "serif" -> FontFamily.Serif
        "monospaced" -> FontFamily.Monospace
        else -> FontFamily.Default
    }
    val postSize = remember(revision) { prefs.getFloat("postFontSize", 17f).coerceIn(12f, 26f) }
    val metadataSize = remember(revision) { prefs.getFloat("postMetadataFontSize", 12f).coerceIn(9f, 16f) }
    val lightFont = remember(revision) { prefs.getBoolean("lightFont", false) }
    val densityRaw = remember(revision) { prefs.getString("appearanceLayoutDensity", "styleDefault") ?: "styleDefault" }
    val density = if (densityRaw == "styleDefault") style.defaultDensity else densityRaw
    val metrics = when (density) {
        "compact" -> ReaderMetrics(7, 5, 6, 4)
        "spacious" -> ReaderMetrics(14, 11, 14, 10)
        else -> ReaderMetrics(10, 8, 10, 7)
    }.copy(
        thumbSize = prefs.getFloat("thumbSize", 110f).toInt().coerceIn(80, 180),
        postFontSize = postSize,
        metadataFontSize = metadataSize,
        fontFamily = fontFamily,
        lightFont = lightFont,
        blurThumbs = prefs.getBoolean("blurThumbs", false),
        showReactions = prefs.getBoolean("showReactions", true),
        relativeTime = prefs.getBoolean("relativeTime", false),
        dateUS = prefs.getBoolean("dateUS", false)
    )
    val radius = if (style == ReaderStyle.DVACH || style == ReaderStyle.FOUR_CHAN) 0.dp else palette(style, dark).radius.dp
    val fontStep = prefs.getInt("fontStep", 2).coerceIn(0, 6)
    val uiScale = 1f + (fontStep - 2) * 0.04f
    val defaults = Typography()
    // App chrome is intentionally denser; post text remains controlled by postFontSize.
    val base = defaults.copy(
        headlineLarge = defaults.headlineLarge.copy(fontSize = 24.sp, lineHeight = 30.sp),
        headlineMedium = defaults.headlineMedium.copy(fontSize = 22.sp, lineHeight = 28.sp),
        headlineSmall = defaults.headlineSmall.copy(fontSize = 20.sp, lineHeight = 26.sp),
        titleLarge = defaults.titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp),
        titleMedium = defaults.titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp),
        titleSmall = defaults.titleSmall.copy(fontSize = 14.sp, lineHeight = 20.sp),
        bodyLarge = defaults.bodyLarge.copy(fontSize = 15.sp, lineHeight = 21.sp),
        bodyMedium = defaults.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = defaults.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
        labelLarge = defaults.labelLarge.copy(fontSize = 13.sp, lineHeight = 18.sp),
        labelMedium = defaults.labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp),
        labelSmall = defaults.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp)
    )
    fun scaled(style: androidx.compose.ui.text.TextStyle) = style.copy(
        fontSize = style.fontSize * uiScale,
        lineHeight = style.lineHeight * uiScale,
        fontFamily = fontFamily
    )
    val typography = base.copy(
        displayLarge = scaled(base.displayLarge),
        displayMedium = scaled(base.displayMedium),
        displaySmall = scaled(base.displaySmall),
        headlineLarge = scaled(base.headlineLarge),
        headlineMedium = scaled(base.headlineMedium),
        headlineSmall = scaled(base.headlineSmall),
        titleLarge = scaled(base.titleLarge),
        titleMedium = scaled(base.titleMedium),
        titleSmall = scaled(base.titleSmall),
        bodyLarge = scaled(base.bodyLarge),
        bodyMedium = scaled(base.bodyMedium),
        bodySmall = scaled(base.bodySmall),
        labelLarge = scaled(base.labelLarge),
        labelMedium = scaled(base.labelMedium),
        labelSmall = scaled(base.labelSmall)
    )
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(radius),
        small = RoundedCornerShape(radius),
        medium = RoundedCornerShape(radius),
        large = RoundedCornerShape(radius)
    )
    androidx.compose.runtime.CompositionLocalProvider(
        LocalReaderMetrics provides metrics,
        LocalReaderStyle provides style,
        LocalReaderPostPalette provides postPalette
    ) {
        MaterialTheme(colorScheme = colors, typography = typography, shapes = shapes, content = content)
    }
}
