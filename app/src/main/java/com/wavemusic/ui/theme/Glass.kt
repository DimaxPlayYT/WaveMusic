package com.wavemusic.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * «Жидкое стекло»: полупрозрачная панель с градиентной подсветкой и светлой кромкой.
 * Имитация стекла (без размытия содержимого под панелью). В светлой теме подсветка тёмная.
 */
fun Modifier.glass(shape: Shape = RoundedCornerShape(20.dp), tint: Color? = null): Modifier = composed {
    val t = tint ?: LocalGlassTint.current
    val dark = LocalIsDark.current
    val top = if (dark) 0.16f else 0.07f
    val bottom = if (dark) 0.05f else 0.03f
    val edge = if (dark) 0.42f else 0.20f
    this
        .clip(shape)
        .background(Brush.verticalGradient(listOf(t.copy(alpha = top), t.copy(alpha = bottom))), shape)
        .border(1.dp, Brush.verticalGradient(listOf(t.copy(alpha = edge), t.copy(alpha = 0.05f))), shape)
}
