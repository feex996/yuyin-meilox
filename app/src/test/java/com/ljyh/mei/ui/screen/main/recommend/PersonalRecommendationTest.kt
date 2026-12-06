package com.ljyh.mei.ui.screen.main.recommend

import com.ljyh.mei.source.api.SourceAlbum
import com.ljyh.mei.source.api.SourceArtist
import com.ljyh.mei.source.api.Track
import com.ljyh.mei.source.api.TrackRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalRecommendationTest {
    private val now = 1_800_000_000_000L
    private val day = PersonalRecommendation.DAY_MS

    @Test
    fun profileRejectsSkipsExpiredFutureAndOtherSourceEvents() {
        val valid = track("valid")
        val profile = profile(listOf(
            listen(valid, now - day, 60_000),
            listen(track("skip"), now - day, 2_000),
            listen(track("expired"), now - PersonalRecommendation.WINDOW_MS - 1),
            listen(track("future"), now + 1),
            listen(track("other", provider = "other"), now - day),
        ))

        assertEquals(listOf(valid), profile.recentFavorites)
        assertEquals(1, profile.profileTrackCount)
        assertTrue(profile.personalized)
    }

    @Test
    fun qualifiedListeningUsesActualTimeAndSupportsShortTracks() {
        assertFalse(PersonalRecommendation.isQualified(29_999, 200_000))
        assertTrue(PersonalRecommendation.isQualified(30_000, 200_000))
        assertFalse(PersonalRecommendation.isQualified(9_999, 20_000))
        assertTrue(PersonalRecommendation.isQualified(10_000, 20_000))
        assertFalse(PersonalRecommendation.isQualified(0, 200_000))
        assertFalse(PersonalRecommendation.isQualified(-1, 0))
        assertFalse(PersonalRecommendation.isQualified(29_999, 0))
        assertTrue(PersonalRecommendation.isQualified(30_000, 0))
    }

    @Test
    fun recentListeningHasSevenDayHalfLife() {
        val recent = track("recent", "Current")
        val old = track("old", "Past")
        val profile = profile(listOf(listen(recent, now - day), listen(old, now - 8 * day)))

        assertEquals(profile.trackWeights[old.ref]!! * 2.0, profile.trackWeights[recent.ref]!!, 0.000001)
        assertEquals("Current", profile.artistSeeds.first())
        assertEquals(recent, profile.recentFavorites.first())
    }

    @Test
    fun oneDayRepeatContributionIsBoundedButOtherDaysStillCount() {
        val song = track("loop")
        val three = profile(List(3) { listen(song, now - 1_000) })
        val hundred = profile(List(100) { listen(song, now - 1_000) })
        val anotherDay = profile(List(100) { listen(song, now - 1_000) } + listen(song, now - day))

        assertEquals(three.trackWeights, hundred.trackWeights)
        assertTrue(anotherDay.trackWeights[song.ref]!! > hundred.trackWeights[song.ref]!!)
    }

    @Test
    fun likedOnlyProfileHasPersonalSeedsWithoutInventingRecentFavorites() {
        val liked = track("liked", "Liked Artist")
        val profile = PersonalRecommendation.profile("source", emptyList(), listOf(liked), nowMs = now)
        val result = PersonalRecommendation.rank(profile, listOf(candidate(liked)), nowMs = now)

        assertTrue(profile.personalized)
        assertEquals(0, profile.profileTrackCount)
        assertTrue(profile.recentFavorites.isEmpty())
        assertEquals(listOf("Liked Artist"), profile.artistSeeds)
        assertEquals("来自你喜欢的音乐", result.single().reason)
    }

    @Test
    fun coldStartKeepsSourceReasonsAndRejectsForeignCandidates() {
        val profile = profile(emptyList())
        val daily = track("daily")
        val result = PersonalRecommendation.rank(profile, listOf(
            candidate(daily, PersonalRecommendationOrigin.DAILY),
            candidate(track("explore", "Another")),
            candidate(track("foreign", provider = "other")),
        ), nowMs = now)

        assertFalse(profile.personalized)
        assertEquals(2, result.size)
        assertEquals("音源每日推荐", result.single { it.track.ref == daily.ref }.reason)
        assertTrue(result.any { it.reason == "发现新音乐" })
    }

    @Test
    fun metadataDedupKeepsLiveVersionsAndDifferentDurations() {
        val song = track("one", "Artist", "Some Song")
        val alias = song.copy(ref = TrackRef("source", "alias"), title = " SOME　SONG ", artists = listOf(SourceArtist("artist")))
        val live = song.copy(ref = TrackRef("source", "live"), version = "Live")
        val performance = song.copy(ref = TrackRef("source", "performance"), durationMs = song.durationMs + 15_000)
        val result = PersonalRecommendation.rank(profile(emptyList()), listOf(song, alias, live, performance).map { candidate(it) }, nowMs = now)

        assertTrue(PersonalRecommendation.sameRecording(song, alias))
        assertFalse(PersonalRecommendation.sameRecording(song, live))
        assertFalse(PersonalRecommendation.sameRecording(song, performance))
        assertEquals(3, result.size)
    }

    @Test
    fun appendExcludesPreviouslyShownSongsIncludingMetadataAliases() {
        val shown = track("shown", title = "Same Song")
        val alias = shown.copy(ref = TrackRef("source", "alias"))
        val unseen = track("new", "Another")
        val result = PersonalRecommendation.rank(profile(emptyList()), listOf(candidate(alias), candidate(shown), candidate(unseen)),
            previous = listOf(shown), nowMs = now)

        assertEquals(listOf(unseen), result.map { it.track })
    }

    @Test
    fun duplicateOnlyPageDoesNotCountAsAvailableWhileANewPageDoes() {
        val shown = track("shown", title = "Same Song")
        val alias = shown.copy(ref = TrackRef("source", "alias"))
        val profile = profile(emptyList())
        val repeatedPage = listOf(candidate(shown), candidate(alias), candidate(track("foreign", provider = "other")))
        val newPage = repeatedPage + candidate(track("new", "Another"))

        assertFalse(PersonalRecommendation.hasUnseenCandidates(profile, repeatedPage, listOf(shown)))
        assertTrue(PersonalRecommendation.rank(profile, repeatedPage, listOf(shown), nowMs = now).isEmpty())
        assertTrue(PersonalRecommendation.hasUnseenCandidates(profile, newPage, listOf(shown)))
        assertEquals("new", PersonalRecommendation.rank(profile, newPage, listOf(shown), nowMs = now).single().track.ref.trackId)
    }

    @Test
    fun alternateIdsForTheSameRecordingCannotBypassRecentListeningCooldown() {
        val played = track("played", "Favorite Artist", "Same Song")
        val alias = played.copy(ref = TrackRef("source", "alias"))
        val fresh = track("fresh", "Favorite Artist")
        val profile = profile(listOf(listen(played, now - 60_000))).copy(likedRefs = setOf(alias.ref))
        val result = PersonalRecommendation.rank(profile, listOf(candidate(alias), candidate(fresh)), nowMs = now)

        assertEquals(fresh, result.first().track)
    }

    @Test
    fun freshSongsByARecentArtistOutrankImmediateReplays() {
        val played = track("played", "Favorite Artist")
        val fresh = track("fresh", "Favorite Artist")
        val profile = profile(listOf(listen(played, now - 60_000)))
        val result = PersonalRecommendation.rank(profile, listOf(candidate(played), candidate(fresh)), nowMs = now)

        assertEquals(fresh, result.first().track)
        assertEquals("最近常听 Favorite Artist", result.first().reason)
    }

    @Test
    fun artistDiversityStopsOneFavoriteFromOccupyingTheFirstPages() {
        val seed = track("seed", "Favorite")
        val profile = profile(List(3) { listen(seed, now - day) })
        val candidates = (1..10).map { candidate(track("fav$it", "Favorite")) } +
            listOf("Second", "Third", "Fourth").map { candidate(track(it, it)) }
        val result = PersonalRecommendation.rank(profile, candidates, nowMs = now)

        assertTrue(result.take(4).map { it.track.artists.first().name }.distinct().size >= 3)
        assertTrue(result.take(6).count { it.track.artists.first().name == "Favorite" } <= 3)
        assertEquals(13, result.size)
    }

    @Test
    fun identicalInputsAndSeedProduceStableOrder() {
        val candidates = (1..20).map { candidate(track("$it", "Artist $it")) }
        val profile = profile(emptyList())
        val first = PersonalRecommendation.rank(profile, candidates, nowMs = now, seed = 20)
        val second = PersonalRecommendation.rank(profile, candidates, nowMs = now, seed = 20)
        val shuffled = PersonalRecommendation.rank(profile, candidates, nowMs = now, seed = 21)

        assertEquals(first, second)
        assertFalse(first.map { it.track.ref } == shuffled.map { it.track.ref })
    }

    @Test
    fun unknownArtistsDoNotBecomeSearchSeedsOrFalseExplanations() {
        val unknown = track("unknown", "未知歌手")
        val profile = profile(listOf(listen(unknown, now - day)))
        val result = PersonalRecommendation.rank(profile, listOf(candidate(unknown)), nowMs = now)

        assertTrue(profile.artistSeeds.isEmpty())
        assertEquals("根据你的近期收听", result.single().reason)
        assertFalse(PersonalRecommendation.artistMatches(unknown, "未知歌手"))
    }

    private fun profile(events: List<PersonalRecommendationListen>) = PersonalRecommendation.profile("source", events, emptyList(), nowMs = now)
    private fun listen(track: Track, at: Long, playedMs: Long = 60_000) = PersonalRecommendationListen(track, at, playedMs)
    private fun candidate(track: Track, origin: PersonalRecommendationOrigin = PersonalRecommendationOrigin.DISCOVERY) = PersonalRecommendationCandidate(track, origin)
    private fun track(id: String, artist: String = "Artist", title: String = id, provider: String = "source") = Track(
        ref = TrackRef(provider, id), title = title, artists = listOf(SourceArtist(artist)),
        album = SourceAlbum("Album"), durationMs = 200_000,
    )
}
