package com.wavemusic.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * «Жидкое стекло»: полупрозрачная панель с градиентной подсветкой и светлой кромкой.
 * Это имитация стекла (без размытия содержимого под панелью): на чёрном AMOLED-фоне выглядит как матовая линза.
 */
fun Modifier.glass(shape: Shape = RoundedCornerShape(20.dp), tint: Color = Color.White): Modifier = this
    .clip(shape)
    .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.16f), tint.copy(alpha = 0.05f))), shape)
    .border(1.dp, Brush.verticalGradient(listOf(tint.copy(alpha = 0.42f), tint.copy(alpha = 0.05f))), shape)
