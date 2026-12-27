package com.wavemusic.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp

/** Источник всегда отдельный от стекла, поэтому слой не записывает сам себя. */
class Backdrop(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberBackdrop(): Backdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { Backdrop(layer) }
}

fun Modifier.behindGlass(source: Backdrop): Modifier {
    if (Build.VERSION.SDK_INT < 31) return this
    return onGloballyPositioned { source.origin = it.positionInRoot() }.drawWithContent {
        source.layer.record { this@drawWithContent.drawContent() }
        drawLayer(source.layer)
    }
}

/** Размывается только вырезка из фона. Текст, обложки и кнопки рисуются поверх неё. */
fun Modifier.liquid(source: Backdrop, shape: Shape, onArtwork: Boolean = false): Modifier = composed {
    val dark = onArtwork || LocalIsDark.current
    val base = if (onArtwork) Color(0xFF051611) else MaterialTheme.colorScheme.surface
    val blur = Build.VERSION.SDK_INT >= 31
    val pane = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Zero) }
    val strength = if (!blur) 0.90f else if (onArtwork) 0.31f else if (dark) 0.69f else 0.78f
    val radius = with(androidx.compose.ui.platform.LocalDensity.current) { 13.dp.toPx() }
    val effect = remember(radius) { if (blur) BlurEffect(radius, radius, TileMode.Clamp) else null }
    clip(shape).onGloballyPositioned { origin = it.positionInRoot() }.drawBehind {
        if (blur && size.minDimension > 0f) {
            val delta = source.origin - origin
            pane.renderEffect = effect
            pane.record {
                scale(1.06f) { translate(delta.x, delta.y) { drawLayer(source.layer) } }
            }
            drawLayer(pane)
        }
        drawRect(base.copy(alpha = strength))
    }.glass(shape, if (onArtwork) Color.White else null)
}

fun Modifier.glass(shape: Shape = RoundedCornerShape(22.dp), tint: Color? = null): Modifier = composed {
    val t = tint ?: LocalGlassTint.current
    val dark = LocalIsDark.current || tint == Color.White
    val accent = MaterialTheme.colorScheme.primary
    val fill = Brush.linearGradient(listOf(
        t.copy(alpha = if (dark) .14f else .035f),
        t.copy(alpha = if (dark) .045f else .015f),
        accent.copy(alpha = .08f)
    ))
    val rim = Brush.linearGradient(listOf(
        Color.White.copy(alpha = if (dark) .55f else .96f), t.copy(alpha = .12f),
        accent.copy(alpha = .17f), t.copy(alpha = .27f)
    ))
    clip(shape).background(fill, shape).border(1.dp, rim, shape)
}
