package com.wavemusic.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.wavemusic.data.AppSettings
import com.wavemusic.data.ThemeMode

/** Акценты на выбор. Первый — зелёный, как на иконке приложения. */
val AccentPresets = listOf(
    "Зелёный" to Color(0xFF22C55E),
    "Бирюзовый" to Color(0xFF2DD4BF),
    "Синий" to Color(0xFF3B82F6),
    "Фиолетовый" to Color(0xFFA78BFA),
    "Оранжевый" to Color(0xFFF97316),
    "Розовый" to Color(0xFFEC4899),
)

val LocalGlassTint = staticCompositionLocalOf { Color.White }
val LocalIsDark = staticCompositionLocalOf { true }

@Composable
fun WaveTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val dark = when (settings.themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val accent = AccentPresets.getOrElse(settings.accentIndex) { AccentPresets[0] }.second
    val scheme = if (dark) {
        val amoled = settings.amoled
        darkColorScheme(
            primary = accent,
            onPrimary = Color(0xFF04120A),
            background = if (amoled) Color.Black else Color(0xFF121214),
            onBackground = Color(0xFFEDEDED),
            surface = if (amoled) Color(0xFF0B0B0C) else Color(0xFF1B1B1E),
            onSurface = Color(0xFFEDEDED),
            surfaceVariant = if (amoled) Color(0xFF161618) else Color(0xFF26262A),
            onSurfaceVariant = Color(0xFF9A9AA0),
            surfaceContainer = if (amoled) Color(0xFF0B0B0C) else Color(0xFF1B1B1E),
            surfaceContainerHigh = if (amoled) Color(0xFF161618) else Color(0xFF26262A),
            outline = Color(0xFF3A3A3E),
        )
    } else {
        lightColorScheme(
            primary = lerp(accent, Color.Black, 0.22f),
            onPrimary = Color.White,
            background = Color(0xFFF5F6F8),
            onBackground = Color(0xFF111214),
            surface = Color.White,
            onSurface = Color(0xFF111214),
            surfaceVariant = Color(0xFFE8EAEE),
            onSurfaceVariant = Color(0xFF5B5F66),
            surfaceContainer = Color.White,
            surfaceContainerHigh = Color(0xFFEDEFF2),
            outline = Color(0xFFC3C6CC),
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val c = WindowCompat.getInsetsController(window, view)
                c.isAppearanceLightStatusBars = !dark
                c.isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(
        LocalGlassTint provides (if (dark) Color.White else Color.Black),
        LocalIsDark provides dark,
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
