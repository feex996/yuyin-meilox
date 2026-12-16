package com.ljyh.mei.ui.screen.main.findmusic

import com.ljyh.mei.source.api.PlaylistRef
import com.ljyh.mei.source.api.ProviderIds
import com.ljyh.mei.source.api.SourceFeedSection
import com.ljyh.mei.source.api.SourceFeedTarget
import com.ljyh.mei.source.api.SourceItem
import com.ljyh.mei.source.api.SourcePlaylist

/** Never turn a song/album/action into a playlist or truncate a server page to six cards. */
internal fun officialPlaylistEntries(sections: List<SourceFeedSection>): List<SourcePlaylist> = buildList {
    sections.forEach { section ->
        section.items.filterIsInstance<SourceItem.PlaylistItem>().forEach { add(it.playlist) }
        section.cards.forEach { card ->
            val ref = (card.target as? SourceFeedTarget.Content)?.ref as? PlaylistRef
            if (ref != null) add(SourcePlaylist(ref, card.title, card.artworkUrl, subtitle = card.subtitle))
        }
    }
}.filter { it.ref.providerId == ProviderIds.NETEASE && it.ref.playlistId.isNotBlank() && it.title.isNotBlank() }
    .distinctBy { it.ref }

internal fun officialPlaylistPlayCount(value: Long): String {
    val count = value.coerceAtLeast(0)
    fun abbreviated(unit: Long, suffix: String): String {
        val whole = count / unit
        val decimal = count % unit / (unit / 10)
        return if (decimal == 0L) "$whole$suffix" else "$whole.$decimal$suffix"
    }
    return when {
        count >= 100_000_000L -> abbreviated(100_000_000L, "亿")
        count >= 10_000L -> abbreviated(10_000L, "万")
        else -> count.toString()
    }
}
