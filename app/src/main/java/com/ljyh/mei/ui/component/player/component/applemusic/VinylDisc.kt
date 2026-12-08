package com.ljyh.mei.ui.component.player.component.applemusic

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

internal object VinylDimensions {
    /** At most one third of a phone's width; keep room for the title and lyrics. */
    val discSize = 136.dp
    val infoSideGap = 12.dp
    val discTopGap = 14.dp
}

/** Animation phase must never depend on disc size, crossfade alpha or page progress. */
internal object VinylMotion {
    const val DEGREES_PER_NANO: Float = 360f / 6_000_000_000f
    const val ART_FRACTION: Float = 0.54f
    const val VINYL_FADE_START: Float = 0.42f

    fun vinylFraction(frameWidth: Float, normalSize: Float): Float {
        if (!frameWidth.isFinite() || !normalSize.isFinite() || normalSize <= 0f) return 0f
        return ((frameWidth / normalSize - VINYL_FADE_START) / (1f - VINYL_FADE_START)).coerceIn(0f, 1f)
    }

    fun advanceRotation(rotation: Float, elapsedNanos: Long, isPlaying: Boolean = true): Float {
        if (!isPlaying || elapsedNanos <= 0L) return rotation
        // Double precision prevents accumulated float error at the 360-degree seam.
        val delta = (elapsedNanos % 6_000_000_000L).toDouble() * 360.0 / 6_000_000_000.0
        return ((rotation.toDouble() + delta) % 360.0).toFloat()
    }
}

/** Remembered outside cover transitions: pause, resume and song changes retain phase. */
@Composable
internal fun rememberVinylRotation(isPlaying: Boolean): State<Float> {
    val rotation = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var lastFrame: Long? = null
        while (true) {
            withFrameNanos { now ->
                lastFrame?.let { previous ->
                    rotation.floatValue = VinylMotion.advanceRotation(rotation.floatValue, now - previous)
                }
                lastFrame = now
            }
        }
    }
    return rotation
}

@Composable
internal fun rememberVinylNeedleAngle(isPlaying: Boolean): State<Float> = animateFloatAsState(
    targetValue = if (isPlaying) 0f else -28f,
    animationSpec = spring(dampingRatio = 0.9f, stiffness = 60f),
    label = "VinylNeedle",
)

/** Black record with fine concentric grooves, a small paper label and stationary light. */
@Composable
internal fun VinylArtworkContent(
    painter: Painter?,
    rotation: State<Float>,
    needleAngle: State<Float>,
    vinylFraction: Float,
    modifier: Modifier = Modifier,
) {
    val amount = vinylFraction.coerceIn(0f, 1f)
    Box(modifier.fillMaxSize()) {
        // Separate static queue cover: never scale the angular phase during a crossfade.
        if (painter != null && amount < 1f) {
            Image(painter, "Cover", Modifier.fillMaxSize().graphicsLayer { alpha = 1f - amount },
                contentScale = ContentScale.Crop)
        }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = amount }) {
            Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = rotation.value }) {
                Canvas(Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2f
                    val c = center
                    drawCircle(Brush.radialGradient(
                        0f to Color(0xFF17191B), 0.57f to Color(0xFF090A0C),
                        0.77f to Color(0xFF202225), 0.96f to Color(0xFF0A0B0D),
                        1f to Color(0xFF35373B), center = c, radius = r,
                    ), radius = r)
                    // Hairline grooves, rather than the former five thick grey rings.
                    for (index in 0..49) {
                        val groove = r * (0.575f + index * 0.008f)
                        drawCircle(Color.White.copy(alpha = if (index % 4 == 0) 0.075f else 0.032f),
                            radius = groove, style = Stroke(width = (r * 0.0025f).coerceAtLeast(0.35f)))
                    }
                    drawCircle(Color(0xFF3D4045), radius = r * 0.993f, style = Stroke(r * 0.009f))
                    drawCircle(Color.Black.copy(alpha = 0.7f), radius = r * 0.55f, style = Stroke(r * 0.018f))
                }
                if (painter != null) {
                    Image(
                        painter = painter, contentDescription = "Album label", contentScale = ContentScale.Crop,
                        modifier = Modifier.align(Alignment.Center).fillMaxSize(VinylMotion.ART_FRACTION).clip(CircleShape),
                    )
                } else {
                    Canvas(Modifier.align(Alignment.Center).fillMaxSize(VinylMotion.ART_FRACTION)) {
                        drawCircle(Brush.radialGradient(listOf(Color(0xFF4B5159), Color(0xFF282C32))))
                        drawCircle(Color.White.copy(alpha = 0.08f), radius = size.minDimension * 0.36f,
                            style = Stroke(width = 1.dp.toPx()))
                    }
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2f
                val c = center
                // Broad, subtle light wedges with graduated edges stay fixed to the light source.
                for (step in 0..16) {
                    val alpha = (1f - kotlin.math.abs(step - 8) / 9f) * 0.011f
                    drawArc(Color.White.copy(alpha = alpha), 212f + step * 1.5f, 1.6f, false,
                        topLeft = Offset(c.x - r * 0.78f, c.y - r * 0.78f),
                        size = androidx.compose.ui.geometry.Size(r * 1.56f, r * 1.56f),
                        style = Stroke(width = r * 0.40f))
                    drawArc(Color(0xFFAFC4DB).copy(alpha = alpha * 0.7f), 32f + step * 1.5f, 1.6f, false,
                        topLeft = Offset(c.x - r * 0.78f, c.y - r * 0.78f),
                        size = androidx.compose.ui.geometry.Size(r * 1.56f, r * 1.56f),
                        style = Stroke(width = r * 0.40f))
                }
                drawCircle(Color.Black.copy(alpha = 0.22f), radius = r * 0.538f,
                    style = Stroke(width = r * 0.012f))
                drawCircle(Color(0xFFB4B7BC), radius = r * 0.033f)
                drawCircle(Color(0xFF08090B), radius = r * 0.018f)
            }
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2f
                val c = center
                val pivot = Offset(c.x + r * 0.70f, c.y - r * 0.70f)
                rotate(needleAngle.value, pivot) {
                    val elbow = Offset(pivot.x - r * 0.10f, pivot.y + r * 0.47f)
                    val end = Offset(c.x + r * 0.28f, c.y - r * 0.13f)
                    val shadow = Offset(r * 0.02f, r * 0.025f)
                    drawLine(Color.Black.copy(alpha = 0.35f), pivot + shadow, elbow + shadow,
                        strokeWidth = r * 0.043f, cap = StrokeCap.Round)
                    drawLine(Color.Black.copy(alpha = 0.35f), elbow + shadow, end + shadow,
                        strokeWidth = r * 0.043f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF454B54), pivot, elbow, strokeWidth = r * 0.035f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF454B54), elbow, end, strokeWidth = r * 0.035f, cap = StrokeCap.Round)
                    val highlight = Offset(-r * 0.006f, -r * 0.006f)
                    drawLine(Color(0xFFB0B7C1), pivot + highlight, elbow + highlight,
                        strokeWidth = r * 0.011f, cap = StrokeCap.Round)
                    drawLine(Color(0xFFB0B7C1), elbow + highlight, end + highlight,
                        strokeWidth = r * 0.011f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF1B1E24), end, end + Offset(-r * 0.09f, r * 0.06f),
                        strokeWidth = r * 0.07f, cap = StrokeCap.Round)
                    drawCircle(Brush.radialGradient(listOf(Color(0xFF828A94), Color(0xFF30353D)),
                        center = pivot, radius = r * 0.066f), radius = r * 0.066f, center = pivot)
                    drawCircle(Color(0xFF1A1D23), radius = r * 0.023f, center = pivot)
                    drawCircle(Color(0xFFA8B1BE), radius = r * 0.009f, center = pivot)
                }
            }
        }
    }
}
