package com.ljyh.mei.data.repository

import com.ljyh.mei.data.model.ListeningOwner
import com.ljyh.mei.data.model.room.PersonalHistoryItem
import com.ljyh.mei.data.model.room.Song
import com.ljyh.mei.source.api.ProviderInstanceId
import com.ljyh.mei.source.api.TrackRef
import org.junit.Assert.*
import org.junit.Test

class PersonalListeningHistoryTest {
    private val now = 1_800_000_000_000L
    private val owner = ListeningOwner("demo", ProviderInstanceId("demo:default"), "1", "revision", "owner-a")
    private val song = Song("demo-storage", "Title", listOf("Artist"), "Album", "", 200_000,
        providerId = "demo", providerTrackId = "remote:42")

    @Test fun legacyOtherAccountOtherSourceAndOutOfWindowHistoryDoNotBecomePreferences() {
        val rows = listOf(
            row(ownerKey = null),
            row(ownerKey = "owner-b"),
            row(song = song.copy(providerId = "other")),
            row(playedAt = now - RECENT_LISTENING_WINDOW_MS - 1),
            row(playedAt = now + 1),
            row(playedDurationMs = null),
            row(playedDurationMs = -1),
        )
        assertTrue(personalListeningEvents(rows, owner, now).isEmpty())
    }

    @Test fun truePlayedTimeAndZeroLengthSkipsKeepTheirStartTimestampAndRemoteRef() {
        val events = personalListeningEvents(listOf(
            row(playedAt = now - 5_000, playedDurationMs = 1_250),
            row(playedAt = now - RECENT_LISTENING_WINDOW_MS, playedDurationMs = 0),
        ), owner, now)
        assertEquals(2, events.size)
        assertEquals(1_250L, events[0].playedMs)
        assertEquals(200_000L, events[0].track.durationMs)
        assertEquals(now - 5_000L, events[0].playedAt)
        assertEquals(TrackRef("demo", "remote:42"), events[0].track.ref)
        assertEquals(0L, events[1].playedMs)
    }

    private fun row(
        song: Song = this.song,
        ownerKey: String? = owner.ownerKey,
        playedAt: Long = now,
        playedDurationMs: Long? = 5_000,
    ) = PersonalHistoryItem(song, 1, playedAt, ownerKey, playedDurationMs, "ui")
}
