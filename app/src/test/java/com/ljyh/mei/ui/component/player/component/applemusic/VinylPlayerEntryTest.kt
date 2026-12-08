package com.ljyh.mei.ui.component.player.component.applemusic

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wiring regressions: the former square recommendation card must not return. */
class VinylPlayerEntryTest {
    private fun source(relative: String): String {
        val root = listOf(File("src/main/java"), File("app/src/main/java"))
            .firstOrNull { it.isDirectory } ?: error("Main source tree is required")
        return File(root, "com/ljyh/mei/$relative").readText()
    }

    @Test fun recommendationHasVinylAndLyricsWithoutOpeningAnotherPlayer() {
        val screen = source("ui/screen/main/recommend/RecommendFeedScreen.kt")
        val page = screen.substringAfter("private fun RecommendPage(").substringBefore("private fun RoundButton(")
        assertTrue(page.contains("RecommendVinylLyrics("))
        assertFalse(page.contains("AsyncImage("))
        val embedded = source("ui/screen/main/recommend/RecommendVinylLyrics.kt")
        assertTrue(embedded.contains("VinylArtworkContent(painter, rotation, needle, 1f)"))
        assertTrue(embedded.contains("LyricScreen("))
        assertTrue(embedded.contains("respectPlayerSheetVisibility = false"))
        assertTrue(embedded.contains("manager.songId == item.lyricStorageKey()"))
        assertTrue(embedded.contains("lyricManager.loadLyrics(item)"))
        assertTrue(embedded.contains("player.player.currentMediaItem?.metadata?.lyricStorageKey() == lyricKey"))
    }

    @Test fun fullPlayerBeginsAtTheLyricsEndpointInsteadOfFlashingArtwork() {
        val player = source("ui/component/player/component/applemusic/AppleMusicPlayer.kt")
        assertTrue(player.contains("var page by remember { mutableStateOf(AppleMusicPlayerPage.Lyrics) }"))
        assertTrue(player.contains("val lyricAnimFraction = remember { Animatable(1f) }"))
        assertTrue(player.contains("val vinylFraction = 1f - lyricAnimFraction.value * queueHeaderFraction.value"))
        assertTrue(player.contains("val lyricViewportTop = headerTop + lyricDiscSize"))
    }

    @Test fun renderingNeverMultipliesTheAngularPhaseByAVisualFraction() {
        val vinyl = source("ui/component/player/component/applemusic/VinylDisc.kt")
        assertTrue(vinyl.contains("rotationZ = rotation.value"))
        assertFalse(vinyl.contains("rotation.value *"))
        assertTrue(vinyl.contains("val discSize = 136.dp"))
    }
}
