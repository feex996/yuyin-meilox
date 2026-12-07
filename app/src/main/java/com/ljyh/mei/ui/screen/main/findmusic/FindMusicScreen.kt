package com.ljyh.mei.ui.screen.main.findmusic

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ljyh.mei.R
import com.ljyh.mei.source.api.FeedKind
import com.ljyh.mei.source.api.ProviderIds
import com.ljyh.mei.ui.screen.source.SourceFeedScreen

/** The discovery tab has a stable official source, independent of playback/search preferences. */
@Composable
fun FindMusicScreen(
    modifier: Modifier = Modifier,
    initialCategory: String? = null,
    titleOverride: String? = null,
    isNavigationTab: Boolean = false,
    providerId: String? = null,
) {
    val selectedProviderId = providerId ?: ProviderIds.NETEASE
    val officialPlaylists = selectedProviderId == ProviderIds.NETEASE
    val title = titleOverride ?: stringResource(
        if (officialPlaylists) R.string.official_playlist_recommendations else R.string.app_tab_explore,
    )
    Box(modifier) {
        SourceFeedScreen(
            title = title,
            kind = FeedKind.DISCOVER,
            initialCategory = initialCategory,
            isNavigationTab = isNavigationTab,
            providerId = selectedProviderId,
            officialPlaylists = officialPlaylists,
        )
    }
}
