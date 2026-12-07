package com.ljyh.mei.ui.component.player.component.applemusic

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.util.lerp

/** Sizing for the vinyl presentation inside the shared artwork frame. */
internal object VinylDimensions {
    /** Medium disc anchored to the top start of the artwork page. */
    val discSize = 200.dp

    /** Gap between the disc's right edge and the song info row. */
    val infoSideGap = 16.dp

    /** Extra breathing room between the drag handle area and the disc top. */
    val discTopGap = 14.dp
}

/** Pure motion math for the vinyl rendering; unit-tested without Compose. */
internal object VinylMotion {
    /** Relaxed pace: one revolution every six seconds. */
    const val DEGREES_PER_NANO: Float = 360f / 6_000_000_000f

    /** Album art share of the disc, matching the reference player's label ratio. */
    const val ART_FRACTION: Float = 0.58f

    /** Below this share of the full frame the vinyl look yields to the plain cover. */
    const val VINYL_FADE_START: Float = 0.42f

    /** 1f while the frame is the full disc, fading out as it shrinks to the queue header. */
    fun vinylFraction(frameWidth: Float, normalSize: Float): Float =
        ((frameWidth / normalSize.coerceAtLeast(1f)) - VINYL_FADE_START).coerceIn(0f, 1f)

    /** Accumulate playback-driven rotation and wrap at a full revolution. */
    fun advanceRotation(rotation: Float, elapsedNanos: Long): Float =
        (rotation + elapsedNanos * DEGREES_PER_NANO) % 360f
}

/** Drives the disc rotation from the playback state; the angle freezes while paused. */
@Composable
internal fun rememberVinylRotation(isPlaying: Boolean): State<Float> {
    val rotation = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var lastFrame = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastFrame != 0L) {
                    rotation.floatValue = VinylMotion.advanceRotation(rotation.floatValue, now - lastFrame)
                }
                lastFrame = now
            }
        }
    }
    return rotation
}

/** The tonearm rests beside the rim when paused and settles onto the disc while playing. */
@Composable
internal fun rememberVinylNeedleAngle(isPlaying: Boolean): State<Float> =
    animateFloatAsState(
        targetValue = if (isPlaying) 0f else -32f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 60f),
        label = "VinylNeedle",
    )

/**
 * NetEase-style vinyl rendering for the shared artwork host: a rotating disc with the
 * cover as its label, a static sheen, and a pivoting tonearm. As the host frame shrinks
 * toward the queue header, the disc fades back into the plain square cover.
 */
@Composable
internal fun VinylArtworkContent(
    painter: Painter?,
    rotation: State<Float>,
    needleAngle: State<Float>,
    vinylFraction: Float,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = vinylFraction }) {
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0xFF2E2E33), Color(0xFF17171B), Color(0xFF0C0C0F)),
                    center = center, radius = radius,
                ),
                radius = radius, center = center,
            )
            var groove = radius * 0.70f
            while (groove < radius * 0.96f) {
                drawCircle(Color.White.copy(alpha = 0.05f), radius = groove, center = center,
                    style = Stroke(width = 1.dp.toPx()))
                groove += radius * 0.05f
            }
            drawCircle(Color.White.copy(alpha = 0.08f), radius = radius * 0.985f, center = center,
                style = Stroke(width = 1.5f.dp.toPx()))
        }
        if (painter != null) {
            Image(
                painter = painter,
                contentDescription = "Cover",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxSize(lerp(1f, VinylMotion.ART_FRACTION, vinylFraction))
                    .graphicsLayer {
                        rotationZ = rotation.value * vinylFraction
                        alpha = 1f
                    }
                    .then(if (vinylFraction > 0.01f) Modifier.clip(CircleShape) else Modifier),
            )
        } else {
            Canvas(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxSize(VinylMotion.ART_FRACTION)
                    .graphicsLayer {
                        alpha = vinylFraction
                        rotationZ = rotation.value * vinylFraction
                    },
            ) {
                drawCircle(Color(0xFF3A3A40))
                drawCircle(Color(0xFF2C2C31), radius = size.minDimension * 0.38f)
            }
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = vinylFraction }) {
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            drawArc(
                Color.White.copy(alpha = 0.05f), startAngle = 200f, sweepAngle = 26f, useCenter = true,
                topLeft = Offset(center.x - radius, center.y - radius), size = Size(radius * 2f, radius * 2f),
            )
            drawArc(
                Color.White.copy(alpha = 0.04f), startAngle = 24f, sweepAngle = 16f, useCenter = true,
                topLeft = Offset(center.x - radius, center.y - radius), size = Size(radius * 2f, radius * 2f),
            )
            drawCircle(Color(0xFF0A0A0C), radius = radius * 0.022f, center = center)
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = vinylFraction }) {
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val pivot = Offset(center.x + radius * 0.66f, center.y - radius * 0.66f)
            rotate(needleAngle.value, pivot) {
                val elbow = Offset(pivot.x - radius * 0.18f, pivot.y + radius * 0.34f)
                val armEnd = Offset(center.x + radius * 0.10f, center.y - radius * 0.42f)
                drawLine(Color(0xFF3C3C42), pivot, elbow, strokeWidth = radius * 0.05f, cap = StrokeCap.Round)
                drawLine(Color(0xFF3C3C42), elbow, armEnd, strokeWidth = radius * 0.075f, cap = StrokeCap.Round)
                drawCircle(Color(0xFF585862), radius = radius * 0.075f, center = pivot)
                drawCircle(Color(0xFF101014), radius = radius * 0.028f, center = pivot)
            }
        }
    }
}
