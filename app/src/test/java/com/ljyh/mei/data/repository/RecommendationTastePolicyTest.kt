package com.ljyh.mei.data.repository

import com.ljyh.mei.source.api.Track
import com.ljyh.mei.source.api.TrackRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class RecommendationTastePolicyTest {
    @Test
    fun hidingATrackOnlyAffectsTheSameSourceIdentity() {
        val hidden = track("netease", "42", "Song")
        val sameTrack = track("netease", "42", "Renamed song")
        val otherSource = track("qq", "42", "Song")
        val otherTrack = track("netease", "43", "Song")
        val hiddenRefs = setOf(RecommendationTastePolicy.key(hidden))

        assertEquals(
            listOf(otherSource, otherTrack),
            RecommendationTastePolicy.visibleTracks(listOf(sameTrack, otherSource, otherTrack), hiddenRefs),
        )
    }

    @Test
    fun filteringPreservesRecommendationOrder() {
        val tracks = listOf(
            track("netease", "1", "First"),
            track("netease", "2", "Second"),
            track("netease", "3", "Third"),
        )
        val hiddenRefs = setOf(RecommendationTastePolicy.key(tracks[1]))

        assertEquals(
            listOf("First", "Third"),
            RecommendationTastePolicy.visibleTracks(tracks, hiddenRefs).map { it.title },
        )
    }

    @Test
    fun sourceAndTrackAreBothPartOfTheFeedbackKey() {
        assertNotEquals(
            RecommendationTastePolicy.key(track("netease", "42", "Song")),
            RecommendationTastePolicy.key(track("qq", "42", "Song")),
        )
        assertNotEquals(
            RecommendationTastePolicy.key(track("netease", "42", "Song")),
            RecommendationTastePolicy.key(track("netease", "43", "Song")),
        )
    }

    private fun track(providerId: String, trackId: String, title: String) = Track(
        ref = TrackRef(providerId, trackId),
        title = title,
        artists = emptyList(),
    )
}
