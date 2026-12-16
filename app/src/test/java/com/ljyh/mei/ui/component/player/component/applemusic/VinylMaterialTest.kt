package com.ljyh.mei.ui.component.player.component.applemusic

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Resource and wiring contracts only: these are not screenshot/rendering tests. */
class VinylMaterialTest {
    private val main = listOf(File("src/main"), File("app/src/main"))
        .firstOrNull { it.isDirectory } ?: error("Main source tree is required")
    private val component = File(main, "java/com/ljyh/mei/ui/component/player/component/applemusic")
    private fun vinyl() = File(component, "VinylDisc.kt").readText()

    @Test fun originalMaterialsAreCompactLosslessNodpiAssets() {
        listOf("surface", "reflection").forEach { layer ->
            val file = File(main, "res/drawable-nodpi/player_vinyl_$layer.webp")
            assertTrue("Missing material $layer", file.isFile)
            val bytes = file.readBytes()
            assertTrue("Unexpected resource bloat", bytes.size in 1024..100_000)
            assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
            assertEquals("WEBP", String(bytes, 8, 4, Charsets.US_ASCII))
            assertEquals("VP8L", String(bytes, 12, 4, Charsets.US_ASCII))
            assertEquals(0x2f, bytes[20].toInt() and 0xff)
            var bits = 0L
            repeat(4) { i -> bits = bits or ((bytes[21 + i].toLong() and 0xffL) shl (8 * i)) }
            assertEquals(768, ((bits and 0x3fffL) + 1).toInt())
            assertEquals(768, (((bits shr 14) and 0x3fffL) + 1).toInt())
        }
    }

    @Test fun onlyThePaperLabelOwnsTheAngularLayer() {
        val text = vinyl()
        assertEquals(1, Regex("rotationZ\\s*=").findAll(text).count())
        val label = text.substringAfter("fillMaxSize(VinylMotion.ART_FRACTION)")
            .substringBefore("Image(reflection")
        assertTrue(label.contains("rotationZ = rotation.value"))
        assertFalse(label.contains("Image(surface"))
        assertFalse(label.contains("Image(reflection"))
        assertTrue(text.contains("painterResource(R.drawable.player_vinyl_surface)"))
        assertTrue(text.contains("painterResource(R.drawable.player_vinyl_reflection)"))
    }

    @Test fun materialCrossfadeUsesOneIsolatedCompositeInsteadOfPerPrimitiveAlpha() {
        val text = vinyl()
        assertTrue(text.contains("compositingStrategy = CompositingStrategy.Offscreen"))
        assertEquals(1, Regex("alpha = amount").findAll(text).count())
        assertFalse(text.contains("drawArc("))
        assertFalse(text.contains("Bitmap.createBitmap"))
        assertFalse(text.contains("decodeResource("))
        // Image(Painter, ...) does not accept the bitmap-only filterQuality parameter.
        assertFalse(text.contains("filterQuality ="))
    }

    @Test fun darkArtworkHostDoesNotExposeThePreviousPaleSurfaceVariantHalo() {
        val player = File(component, "AppleMusicPlayer.kt").readText()
        val host = player.substringAfter("// The material owns its edge;").substringBefore("VinylArtworkContent(")
        assertTrue(host.contains(".background(Color(0xFF0A0C0F))"))
        assertFalse(host.contains(".background(MaterialTheme.colorScheme.surfaceVariant)"))
    }
}
