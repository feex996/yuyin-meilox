package com.ljyh.mei.ui.component.player.component.applemusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VinylMotionTest {
    @Test fun vinylFractionIsFullOnTheDiscFrameAndZeroOnTheQueueHeader() {
        assertEquals(1f, VinylMotion.vinylFraction(550f, 550f), 0f)
        assertEquals(0f, VinylMotion.vinylFraction(187f, 550f), 0f)
        assertEquals(0f, VinylMotion.vinylFraction(0f, 0f), 0f)
        assertEquals(0f, VinylMotion.vinylFraction(-10f, 550f), 0f)
    }

    @Test fun vinylFractionFadesContinuouslyBetweenTheEndpoints() {
        val start = VinylMotion.VINYL_FADE_START
        val mid = VinylMotion.vinylFraction((start + 0.29f) * 550f, 550f)
        assertTrue(mid in 0f..1f)
        assertTrue(mid > 0.05f && mid < 0.95f)
        assertEquals(1f, VinylMotion.vinylFraction(2f * 550f, 550f), 0f)
    }

    @Test fun invalidGeometryNeverLeaksNanIntoTheLayer() {
        assertEquals(0f, VinylMotion.vinylFraction(Float.NaN, 500f), 0f)
        assertEquals(0f, VinylMotion.vinylFraction(500f, Float.POSITIVE_INFINITY), 0f)
        assertEquals(0f, VinylMotion.vinylFraction(500f, -1f), 0f)
        val midpoint = VinylMotion.VINYL_FADE_START + (1f - VinylMotion.VINYL_FADE_START) / 2f
        assertEquals(0.5f, VinylMotion.vinylFraction(midpoint * 500f, 500f), 0.0001f)
    }

    @Test fun pauseAndResumeRetainTheCurrentPhase() {
        assertEquals(127f, VinylMotion.advanceRotation(127f, 90_000_000_000L, false), 0f)
        assertEquals(128f, VinylMotion.advanceRotation(127f, 16_666_667L), 0.001f)
        assertEquals(127f, VinylMotion.advanceRotation(127f, -50L), 0f)
    }

    @Test fun fullRevolutionSeamAlwaysMovesForwardByTheSameSmallStep() {
        var phase = 357f
        repeat(1800) {
            val next = VinylMotion.advanceRotation(phase, 16_666_667L)
            val clockwiseStep = (next - phase + 360f) % 360f
            assertEquals(1f, clockwiseStep, 0.002f)
            assertTrue(next >= 0f && next < 360f)
            phase = next
        }
    }

    @Test fun labelOrientationMatchesAfterAnEntireRevolutionAtAnyStartingAngle() {
        listOf(0f, 12.5f, 127f, 359f).forEach { phase ->
            assertEquals(phase, VinylMotion.advanceRotation(phase, 6_000_000_000L), 0.001f)
            assertEquals(phase, VinylMotion.advanceRotation(phase, 600_000_000_000L), 0.001f)
        }
    }

    @Test fun rotationAccumulatesAtSixSecondsPerRevolutionAndWraps() {
        assertEquals(216f, VinylMotion.advanceRotation(0f, 3_600_000_000L), 0.01f)
        assertEquals(0f, VinylMotion.advanceRotation(0f, 6_000_000_000L), 0.01f)
        assertEquals(10f, VinylMotion.advanceRotation(358f, 200_000_000L), 0.01f)
        assertEquals(12f, VinylMotion.advanceRotation(12f, 0L), 0f)
    }
}
