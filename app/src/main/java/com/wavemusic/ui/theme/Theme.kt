package com.wavemusic.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val WaveAccent = Color(0xFF2DD4BF)
val WaveBackground = Color.Black          // AMOLED: чисто чёрный
val WaveSurface = Color(0xFF0B0B0C)
val WaveSurfaceHigh = Color(0xFF161618)

private val DarkColors = darkColorScheme(
    primary = WaveAccent,
    onPrimary = Color(0xFF00201C),
    background = WaveBackground,
    onBackground = Color(0xFFEDEDED),
    surface = WaveSurface,
    onSurface = Color(0xFFEDEDED),
    surfaceVariant = WaveSurfaceHigh,
    onSurfaceVariant = Color(0xFF9A9AA0),
    surfaceContainer = WaveSurface,
    surfaceContainerHigh = WaveSurfaceHigh,
    outline = Color(0xFF3A3A3E),
)

private val LightColors = lightColorScheme(primary = Color(0xFF0F766E))

/** По умолчанию — тёмная AMOLED-тема. Переключатель появится в настройках (этап 6). */
@Composable
fun WaveTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
