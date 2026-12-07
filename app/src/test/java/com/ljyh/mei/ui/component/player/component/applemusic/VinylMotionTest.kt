package com.ljyh.mei.ui.component.player.component.applemusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VinylMotionTest {
    @Test fun vinylFractionIsFullOnTheDiscFrameAndZeroOnTheQueueHeader() {
        assertEquals(1f, VinylMotion.vinylFraction(550f, 550f))
        assertEquals(0f, VinylMotion.vinylFraction(187f, 550f))
        assertEquals(0f, VinylMotion.vinylFraction(0f, 0f))
        assertEquals(0f, VinylMotion.vinylFraction(-10f, 550f))
    }

    @Test fun vinylFractionFadesContinuouslyBetweenTheEndpoints() {
        val start = VinylMotion.VINYL_FADE_START
        val mid = VinylMotion.vinylFraction((start + 0.29f) * 550f, 550f)
        assertTrue(mid in 0f..1f)
        assertTrue(mid > 0.05f && mid < 0.95f)
        assertEquals(1f, VinylMotion.vinylFraction(2f * 550f, 550f))
    }

    @Test fun rotationAccumulatesAtSixSecondsPerRevolutionAndWraps() {
        assertEquals(216f, VinylMotion.advanceRotation(0f, 3_600_000_000L), 0.01f)
        assertEquals(0f, VinylMotion.advanceRotation(0f, 6_000_000_000L), 0.01f)
        assertEquals(10f, VinylMotion.advanceRotation(358f, 200_000_000L), 0.01f)
        assertEquals(12f, VinylMotion.advanceRotation(12f, 0L), 0f)
    }
}
