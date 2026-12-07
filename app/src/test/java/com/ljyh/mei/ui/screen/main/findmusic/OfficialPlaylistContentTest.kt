package com.ljyh.mei.ui.screen.main.findmusic

import com.google.gson.JsonObject
import com.ljyh.mei.source.api.AlbumRef
import com.ljyh.mei.source.api.PlaylistRef
import com.ljyh.mei.source.api.SourceFeedCard
import com.ljyh.mei.source.api.SourceFeedLayout
import com.ljyh.mei.source.api.SourceFeedSection
import com.ljyh.mei.source.api.SourceFeedTarget
import com.ljyh.mei.source.api.SourceItem
import com.ljyh.mei.source.api.SourcePlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfficialPlaylistContentTest {
    private fun playlist(id: String, provider: String = "netease", title: String = "歌单 $id") =
        SourcePlaylist(PlaylistRef(provider, id), title, creatorName = "歌单作者", playCount = 12000)
    private fun section(id: String, values: List<SourcePlaylist>, cards: List<SourceFeedCard> = emptyList()) =
        SourceFeedSection(id, "推荐", SourceFeedLayout.PLAYLISTS, values.map { SourceItem.PlaylistItem(it) }, cards)

    @Test fun retainsEveryPlaylistInsteadOfTheOldFirstThreeAndLastThree() {
        val values = (1..40).map { playlist(it.toString()) }
        assertEquals(values, officialPlaylistEntries(listOf(section("recommended", values))))
    }

    @Test fun deduplicatesAcrossPagesAndPreservesTheOriginalMetadataAndOrder() {
        val first = playlist("9223372036854775806")
        val sections = listOf(section("first", listOf(first, playlist("2"))),
            section("next", listOf(first.copy(title = "duplicate"), playlist("3"))))
        val result = officialPlaylistEntries(sections)
        assertEquals(listOf("9223372036854775806", "2", "3"), result.map { it.ref.playlistId })
        assertEquals(first, result.first())
    }

    @Test fun rejectsOtherSourcesBlankIdentifiersAndUntitledRows() {
        val result = officialPlaylistEntries(listOf(section("mixed", listOf(
            playlist("ok"), playlist("foreign", "gd"), playlist(" "), playlist("blank", title = " "),
        ))))
        assertEquals(listOf("ok"), result.map { it.ref.playlistId })
    }

    @Test fun onlyContentCardsPointingToNeteasePlaylistsCanEnterTheGrid() {
        val cards = listOf(
            SourceFeedCard("valid", "Card playlist", "cover", "reason", target = SourceFeedTarget.Content(PlaylistRef("netease", "3"))),
            SourceFeedCard("duplicate", "Duplicate", "cover", target = SourceFeedTarget.Content(PlaylistRef("netease", "1"))),
            SourceFeedCard("album", "Album", "cover", target = SourceFeedTarget.Content(AlbumRef("netease", "4"))),
            SourceFeedCard("queue", "Play now", "cover", target = SourceFeedTarget.Queue("discovery", "play", JsonObject())),
            SourceFeedCard("foreign", "Foreign", "cover", target = SourceFeedTarget.Content(PlaylistRef("qq", "5"))),
        )
        val result = officialPlaylistEntries(listOf(section("cards", listOf(playlist("1")), cards)))
        assertEquals(listOf("1", "3"), result.map { it.ref.playlistId })
        assertEquals("reason", result.last().subtitle)
        assertEquals("歌单作者", result.first().creatorName)
    }

    @Test fun emptyFeedIsEmptyRatherThanAFabricatedRecommendation() {
        assertTrue(officialPlaylistEntries(emptyList()).isEmpty())
    }

    @Test fun playCountsAreReadableAndDeterministicAtUnitBoundaries() {
        val cases = mapOf(-1L to "0", 0L to "0", 9999L to "9999", 10000L to "1万",
            15500L to "1.5万", 99999999L to "9999.9万", 100000000L to "1亿", 123456789L to "1.2亿")
        cases.forEach { (count, expected) -> assertEquals(expected, officialPlaylistPlayCount(count)) }
    }
}
