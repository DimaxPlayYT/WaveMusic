package com.wavemusic.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val WaveAccent = Color(0xFF2DD4BF)
val WaveBackground = Color(0xFF0B0F14)
val WaveSurface = Color(0xFF141A21)
val WaveSurfaceHigh = Color(0xFF1C242D)

private val DarkColors = darkColorScheme(
    primary = WaveAccent,
    onPrimary = Color(0xFF00201C),
    background = WaveBackground,
    onBackground = Color(0xFFE8EEF2),
    surface = WaveSurface,
    onSurface = Color(0xFFE8EEF2),
    surfaceVariant = WaveSurfaceHigh,
    onSurfaceVariant = Color(0xFF9AA7B2),
)

private val LightColors = lightColorScheme(primary = Color(0xFF0F766E))

/** По умолчанию — тёмная тема. Переключатель появится в настройках (этап 6). */
@Composable
fun WaveTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
