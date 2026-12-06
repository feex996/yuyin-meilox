package com.ljyh.mei.ui.screen.main.recommend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecommendFeedPresentationTest {
    @Test
    fun loadedSongsRemainVisibleDuringRefreshAndPaginationFailure() {
        assertEquals(RecommendContentState.Feed, recommendContentState(true, true, true, true, true))
    }

    @Test
    fun missingPlayerHasBoundedConnectingFeedbackAndRecoversWithTheSameSongs() {
        assertEquals(RecommendContentState.Connecting, recommendContentState(true, false, false, false, false))
        assertEquals(RecommendContentState.PlayerUnavailable, recommendContentState(true, false, false, false, true))
        assertEquals(RecommendContentState.Feed, recommendContentState(true, false, false, true, true))
    }

    @Test
    fun anEmptySuccessfulResponseIsDistinctFromLoadingAndFailure() {
        assertEquals(RecommendContentState.Empty, recommendContentState(false, false, false, true, false))
        assertEquals(RecommendContentState.Failed, recommendContentState(false, false, true, true, false))
        assertEquals(RecommendContentState.Loading, recommendContentState(false, true, false, false, false))
    }

    @Test
    fun paginationFeedbackAppearsOnlyAtTheLastLoadedSong() {
        assertEquals(RecommendTailState.Swipe, recommendTailState(2, 5, false, true, false))
        assertEquals(RecommendTailState.Swipe, recommendTailState(0, 0, false, false, true))
        assertEquals(RecommendTailState.Loading, recommendTailState(4, 5, true, true, false))
        assertEquals(RecommendTailState.Retry, recommendTailState(4, 5, false, true, false))
        assertEquals(RecommendTailState.End, recommendTailState(4, 5, false, true, true))
        assertEquals(RecommendTailState.More, recommendTailState(4, 5, false, false, false))
    }

    @Test
    fun unknownDurationsAndOutOfRangePositionsNeverDrawOutsideTheProgressBar() {
        assertEquals(0f, recommendProgressFraction(1_000, -9223372036854775807L), 0f)
        assertEquals(0f, recommendProgressFraction(1_000, 0), 0f)
        assertEquals(0f, recommendProgressFraction(-100, 1_000), 0f)
        assertEquals(0.5f, recommendProgressFraction(500, 1_000), 0f)
        assertEquals(1f, recommendProgressFraction(1_100, 1_000), 0f)
    }

    @Test
    fun newlyLoadedSongsAppendOnlyToTheUnchangedQueueSubmittedByThisBatch() {
        assertEquals(2, recommendQueueAppendStart(listOf("a", "b"), listOf("a", "b"), listOf("a", "b", "c")))
        assertNull(recommendQueueAppendStart(emptyList(), listOf("a"), listOf("a", "b")))
        assertNull(recommendQueueAppendStart(listOf("a"), listOf("external"), listOf("a", "b")))
        assertNull(recommendQueueAppendStart(listOf("a"), listOf("a", "user-added"), listOf("a", "b")))
        assertNull(recommendQueueAppendStart(listOf("a", "b"), listOf("b", "a"), listOf("a", "b", "c")))
        assertNull(recommendQueueAppendStart(listOf("old"), listOf("old"), listOf("new", "c")))
        assertNull(recommendQueueAppendStart(listOf("a", "b"), listOf("a", "b"), listOf("a", "b")))
    }
}
