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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.res.painterResource
import com.ljyh.mei.R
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
    targetValue = if (isPlaying) 0f else -12f,
    animationSpec = spring(dampingRatio = 0.9f, stiffness = 60f),
    label = "VinylNeedle",
)

/**
 * Material-only presentation. The record is radial, so only its paper label needs
 * a rotating layer. Lighting and the arm belong to the room, never to the phase.
 * Textures are original, deterministic assets; no per-frame bitmap generation.
 */
@Composable
internal fun VinylArtworkContent(
    painter: Painter?,
    rotation: State<Float>,
    needleAngle: State<Float>,
    vinylFraction: Float,
    modifier: Modifier = Modifier,
) {
    val amount = vinylFraction.coerceIn(0f, 1f)
    val surface = painterResource(R.drawable.player_vinyl_surface)
    val reflection = painterResource(R.drawable.player_vinyl_reflection)
    Box(modifier.fillMaxSize()) {
        if (painter != null && amount < 1f) {
            Image(painter, "Cover", Modifier.fillMaxSize().graphicsLayer { alpha = 1f - amount },
                contentScale = ContentScale.Crop)
        }
        // Cache the contact shadow; the small player needs separation, not a grey rim.
        Box(Modifier.fillMaxSize().graphicsLayer {
            alpha = amount
            // Fade the composite once: overlapping light/label/arm must not darken mid-transition.
            compositingStrategy = CompositingStrategy.Offscreen
        }.drawWithCache {
            val radius = size.minDimension / 2f
            val softShadow = Brush.radialGradient(
                0f to Color.Black.copy(alpha = 0.20f),
                0.89f to Color.Black.copy(alpha = 0.20f),
                0.96f to Color.Black.copy(alpha = 0.11f),
                1f to Color.Transparent,
                center = Offset(size.width / 2f, size.height / 2f + radius * 0.025f), radius = radius,
            )
            onDrawBehind { drawCircle(softShadow, radius = radius) }
        }) {
            Image(surface, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High)
            Box(Modifier.align(Alignment.Center).fillMaxSize(VinylMotion.ART_FRACTION)
                .graphicsLayer { rotationZ = rotation.value }.clip(CircleShape)) {
                if (painter != null) {
                    Image(painter, "Album label", Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.High)
                } else {
                    Canvas(Modifier.fillMaxSize()) {
                        drawCircle(Brush.radialGradient(listOf(Color(0xFF4A5159), Color(0xFF23272C))))
                    }
                }
                Canvas(Modifier.fillMaxSize()) {
                    // Slight paper shading integrates the artwork rather than pasting it on top.
                    drawCircle(Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.045f), Color.Transparent, Color.Black.copy(alpha = 0.14f)),
                        start = Offset.Zero, end = Offset(size.width, size.height),
                    ))
                    drawCircle(Color(0xFF08090B).copy(alpha = 0.58f), radius = size.minDimension * 0.492f,
                        style = Stroke(width = size.minDimension * 0.012f))
                }
            }
            Image(reflection, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High)
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2f
                // A recessed spindle hole, not a bright decorative dot.
                drawCircle(Color(0xFF4D5359), radius = r * 0.024f)
                drawCircle(Color(0xFF0B0D10), radius = r * 0.018f)
                drawCircle(Color.Black, radius = r * 0.008f)
            }
            VinylTonearm(needleAngle)
        }
    }
}

/** Counterweight, brushed aluminium tube and cartridge, parked outside the paper label. */
@Composable
private fun VinylTonearm(needleAngle: State<Float>) {
    Canvas(Modifier.fillMaxSize()) {
        val r = size.minDimension / 2f
        val c = center
        val pivot = c + Offset(r * 0.58f, -r * 0.66f)
        rotate(needleAngle.value, pivot) {
            val elbow = c + Offset(r * 0.67f, -r * 0.12f)
            val end = c + Offset(r * 0.56f, r * 0.32f)
            val tube = r * 0.019f
            val drop = Offset(r * 0.014f, r * 0.022f)
            val metal = Brush.linearGradient(
                0f to Color(0xFF30363D), 0.24f to Color(0xFFBBC3C8),
                0.45f to Color(0xFF6E7881), 0.69f to Color(0xFFE0E3E2),
                1f to Color(0xFF424A53),
                start = pivot - Offset(tube, 0f), end = end + Offset(tube, 0f),
            )
            drawLine(Color.Black.copy(alpha = 0.34f), pivot + drop, elbow + drop,
                strokeWidth = tube * 1.7f, cap = StrokeCap.Round)
            drawLine(Color.Black.copy(alpha = 0.34f), elbow + drop, end + drop,
                strokeWidth = tube * 1.7f, cap = StrokeCap.Round)
            drawLine(Color(0xFF252A30), pivot, elbow, strokeWidth = tube * 1.28f, cap = StrokeCap.Round)
            drawLine(Color(0xFF252A30), elbow, end, strokeWidth = tube * 1.28f, cap = StrokeCap.Round)
            drawLine(metal, pivot, elbow, strokeWidth = tube, cap = StrokeCap.Round)
            drawLine(metal, elbow, end, strokeWidth = tube, cap = StrokeCap.Round)
            val edge = Offset(-tube * 0.24f, -tube * 0.10f)
            drawLine(Color(0xFFE8ECEB).copy(alpha = 0.63f), pivot + edge, elbow + edge,
                strokeWidth = tube * 0.20f, cap = StrokeCap.Round)
            drawLine(Color(0xFFD9DEDE).copy(alpha = 0.52f), elbow + edge, end + edge,
                strokeWidth = tube * 0.20f, cap = StrokeCap.Round)
            val cartridge = Path().apply {
                moveTo(c.x + r * 0.60f, c.y + r * 0.24f)
                lineTo(c.x + r * 0.645f, c.y + r * 0.265f)
                lineTo(c.x + r * 0.58f, c.y + r * 0.405f)
                lineTo(c.x + r * 0.52f, c.y + r * 0.38f)
                close()
            }
            drawPath(cartridge, Brush.linearGradient(
                listOf(Color(0xFF616971), Color(0xFF20242A), Color(0xFF101318)),
                start = end - Offset(r * 0.04f, 0f), end = end + Offset(r * 0.06f, r * 0.07f),
            ))
            drawPath(cartridge, Color(0xFF9BA3AA).copy(alpha = 0.40f), style = Stroke(r * 0.003f))
            drawLine(Color(0xFFBCAE91), c + Offset(r * 0.535f, r * 0.38f),
                c + Offset(r * 0.524f, r * 0.418f), strokeWidth = r * 0.005f, cap = StrokeCap.Round)
            drawCircle(Color.Black.copy(alpha = 0.25f), radius = r * 0.092f, center = pivot + drop)
            drawCircle(Color(0xFF24292F), radius = r * 0.084f, center = pivot)
            drawCircle(Brush.radialGradient(
                listOf(Color(0xFF8D989F), Color(0xFF49535D), Color(0xFF293039)),
                center = pivot - Offset(r * 0.025f, r * 0.025f), radius = r * 0.11f,
            ), radius = r * 0.070f, center = pivot)
            drawCircle(Color(0xFFB1B9BC).copy(alpha = 0.48f), radius = r * 0.078f,
                center = pivot, style = Stroke(width = r * 0.004f))
            drawCircle(Color(0xFF1A1E24), radius = r * 0.025f, center = pivot)
            drawCircle(Color(0xFFAFB5B9), radius = r * 0.010f, center = pivot)
            drawLine(Color(0xFF454D55), pivot + Offset(-r * 0.007f, 0f),
                pivot + Offset(r * 0.007f, 0f), strokeWidth = r * 0.003f)
        }
    }
}
