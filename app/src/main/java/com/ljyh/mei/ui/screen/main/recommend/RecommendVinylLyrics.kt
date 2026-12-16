package com.ljyh.mei.ui.screen.main.recommend

import androidx.annotation.OptIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import coil3.compose.rememberAsyncImagePainter
import com.ljyh.mei.data.model.MediaMetadata
import com.ljyh.mei.data.model.metadata
import com.ljyh.mei.playback.PlayerConnection
import com.ljyh.mei.ui.component.player.component.LyricScreen
import com.ljyh.mei.ui.component.player.component.applemusic.VinylArtworkContent
import com.ljyh.mei.ui.component.player.component.applemusic.VinylDimensions
import com.ljyh.mei.ui.component.player.component.applemusic.rememberVinylNeedleAngle
import com.ljyh.mei.ui.component.player.component.applemusic.rememberVinylRotation
import com.ljyh.mei.utils.lyric.lyricStorageKey

/** The recommendation page is itself a player: no cover-tap gate before lyrics. */
@OptIn(UnstableApi::class)
@Composable
internal fun RecommendVinylLyrics(
    item: MediaMetadata,
    player: PlayerConnection?,
    playing: Boolean,
    active: Boolean,
    onOpenPlayer: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val painter = rememberAsyncImagePainter(item.coverUrl)
    val rotation = rememberVinylRotation(playing && active)
    val needle = rememberVinylNeedleAngle(playing)
    val lyricKey = item.lyricStorageKey()
    val lyricManager = player?.service?.lyricManager
    LaunchedEffect(player, lyricManager, lyricKey, active) {
        if (active && player != null && lyricManager != null &&
            player.player.currentMediaItem?.metadata?.lyricStorageKey() == lyricKey
        ) {
            // Works even if the full-player host has not been composed yet.
            lyricManager.loadLyrics(item)
        }
    }
    Column(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val side = minOf(VinylDimensions.discSize, maxWidth * 0.34f)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(side).clickable(onClick = onOpenPlayer)) {
                    VinylArtworkContent(painter, rotation, needle, 1f)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.title, color = Color.White, fontSize = 20.sp, lineHeight = 26.sp,
                        fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val artists = remember(item) { item.artists.joinToString(" / ") { it.name } }
                    if (artists.isNotBlank()) Text(artists, color = Color.White.copy(alpha = 0.66f),
                        fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            if (player != null) {
                val manager = player.service.lyricManager
                val lyrics by manager.lyricData.collectAsStateWithLifecycle()
                // The singleton manager is owned by playback, not by adjacent pager cards.
                if (manager.songId == item.lyricStorageKey()) {
                    LyricScreen(
                        lyricData = lyrics,
                        playerConnection = player,
                        modifier = Modifier.fillMaxSize(),
                        active = active,
                        onClick = {}, onLongClick = {},
                        controlsVisible = true, onToggleControls = {},
                        controlsAutoHideBlocked = true,
                        showSourceBadge = false,
                        respectPlayerSheetVisibility = false,
                        synchronizeEntryWithParent = true,
                        rendererVerticalPadding = 0.dp,
                        topFadeHeight = 20.dp, bottomFadeHeight = 28.dp,
                        lyricOffset = 16.dp,
                    )
                } else {
                    Text("歌词加载中", Modifier.align(Alignment.Center), color = Color.White.copy(alpha = 0.65f))
                }
            } else {
                Text("播放后显示歌词", Modifier.align(Alignment.Center).clickable(onClick = onPlay),
                    color = Color.White.copy(alpha = 0.65f))
            }
        }
    }
}
