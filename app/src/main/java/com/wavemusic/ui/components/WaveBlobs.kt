package com.wavemusic.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private data class Blob(val color: Color, val x: Float, val y: Float, val r: Float, val speed: Int, val shift: Float)

private val BLOBS = listOf(
    Blob(Color(0xFF00E676), 0.25f, 0.35f, 0.62f, 1, 0.0f),
    Blob(Color(0xFF2DD4BF), 0.75f, 0.30f, 0.55f, 2, 1.7f),
    Blob(Color(0xFF40C4FF), 0.60f, 0.75f, 0.58f, 1, 3.1f),
    Blob(Color(0xFFB388FF), 0.20f, 0.80f, 0.50f, 2, 4.4f),
    Blob(Color(0xFFB2FF59), 0.85f, 0.85f, 0.45f, 3, 5.6f),
)

/**
 * Живой фон «Моей волны»: цветные пятна плавно плывут и пульсируют. Пока играет волна — движение
 * и яркость сильнее. Анимация реагирует на воспроизведение, а не на реальный бит трека.
 */
@Composable
fun WaveBlobs(active: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(durationMillis = 16000, easing = LinearEasing)),
        label = "phase",
    )
    val intensity by animateFloatAsState(if (active) 1f else 0.3f, tween(900), label = "intensity")
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        BLOBS.forEach { b ->
            val p = phase * b.speed + b.shift
            val cx = w * (b.x + 0.20f * intensity * sin(p))
            val cy = h * (b.y + 0.18f * intensity * cos(p * 2f))
            val r = min(w, h) * b.r * (0.85f + 0.25f * intensity * sin(p + b.shift))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(b.color.copy(alpha = 0.50f + 0.35f * intensity), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = r,
                ),
                radius = r,
                center = Offset(cx, cy),
            )
        }
    }
}

/** Расходящиеся кольца вокруг кнопки воспроизведения, пока волна играет. */
@Composable
fun PulseRings(active: Boolean, modifier: Modifier = Modifier) {
    if (!active) return
    val transition = rememberInfiniteTransition(label = "pulse")
    val t1 by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearOutSlowInEasing)), label = "r1")
    val t2 by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, delayMillis = 1100, easing = LinearOutSlowInEasing)), label = "r2")
    Canvas(modifier) {
        listOf(t1, t2).forEach { t ->
            drawCircle(
                color = Color.White.copy(alpha = 0.45f * (1f - t)),
                radius = size.minDimension / 2f * (0.5f + 0.5f * t),
                style = Stroke(width = 2.dp.toPx()),
            )
        }
    }
}
