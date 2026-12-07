package com.ljyh.mei.ui.screen.main.findmusic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.kyant.capsule.ContinuousRoundedRectangle
import com.ljyh.mei.R
import com.ljyh.mei.source.api.ContentRef
import com.ljyh.mei.source.api.SourcePlaylist
import com.ljyh.mei.ui.component.home.homeArtworkBorder
import com.ljyh.mei.ui.component.shimmer.ShimmerHost
import com.ljyh.mei.utils.playlistCoverWithoutOverlays
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.icons.SfIcon

internal fun LazyListScope.officialPlaylistItems(
    playlists: List<SourcePlaylist>, columns: Int, onOpen: (ContentRef) -> Unit,
) {
    item("official-playlist-source") {
        val colors = LocalGlassColors.current
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text(stringResource(R.string.official_playlist_source), style = IosTypography.headline,
                color = colors.accent, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.official_playlist_description), style = IosTypography.subheadline,
                color = colors.secondaryContent, modifier = Modifier.padding(top = 5.dp))
        }
    }
    val rowSize = columns.coerceIn(1, 6)
    items(playlists.chunked(rowSize), key = { "official-playlist-row:${it.first().ref.playlistId}" }) { row ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            row.forEach { playlist ->
                OfficialPlaylistCard(playlist, Modifier.weight(1f)) { onOpen(playlist.ref) }
            }
            repeat(rowSize - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun OfficialPlaylistCard(playlist: SourcePlaylist, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalGlassColors.current
    val shape = ContinuousRoundedRectangle(16.dp)
    Column(modifier.clip(ContinuousRoundedRectangle(18.dp))
        .testTag("OfficialPlaylist:${playlist.ref.playlistId}")
        .clickable(role = Role.Button, onClickLabel = stringResource(R.string.official_playlist_open), onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(shape).background(colors.groupedBackground).homeArtworkBorder(shape)) {
            SfIcon("music.note.list", null, modifier = Modifier.align(Alignment.Center),
                tint = colors.secondaryContent, size = 32.dp)
            AsyncImage(playlistCoverWithoutOverlays(playlist.artworkUrl), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            playlist.playCount?.takeIf { it >= 0 }?.let { count ->
                Row(Modifier.align(Alignment.TopEnd).padding(7.dp)
                    .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .48f), ContinuousRoundedRectangle(50))
                    .padding(horizontal = 7.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    SfIcon("play.fill", null, tint = androidx.compose.ui.graphics.Color.White, size = 10.dp)
                    Spacer(Modifier.width(4.dp))
                    Text(officialPlaylistPlayCount(count), style = IosTypography.caption,
                        color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Medium)
                }
            }
        }
        Text(playlist.title, style = IosTypography.subheadline, color = colors.content,
            fontWeight = FontWeight.SemiBold, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp))
        val subtitle = playlist.subtitle?.takeIf(String::isNotBlank) ?: playlist.creatorName
        if (subtitle.isNotBlank()) Text(subtitle, style = IosTypography.caption,
            color = colors.secondaryContent, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 3.dp))
    }
}

@Composable
internal fun OfficialPlaylistSkeleton(columns: Int = 2) {
    val colors = LocalGlassColors.current
    ShimmerHost(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        repeat(2) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(columns.coerceIn(1, 6)) {
                    Column(Modifier.weight(1f)) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(ContinuousRoundedRectangle(16.dp)).background(colors.content))
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.fillMaxWidth(.85f).height(13.dp).clip(ContinuousRoundedRectangle(4.dp)).background(colors.content))
                        Spacer(Modifier.height(6.dp))
                        Box(Modifier.fillMaxWidth(.6f).height(11.dp).clip(ContinuousRoundedRectangle(4.dp)).background(colors.content))
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
