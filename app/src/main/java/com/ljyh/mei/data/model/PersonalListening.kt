package com.ljyh.mei.data.model

import com.ljyh.mei.source.api.ProviderInstanceId
import com.ljyh.mei.source.api.Track
import com.ljyh.mei.source.api.TrackRef
import java.util.Collections

/** Only the opaque account hash is persisted. Session revisions are transient cancellation guards. */
data class ListeningOwner(
    val providerId: String,
    val providerInstanceId: ProviderInstanceId,
    val providerVersion: String,
    val accountRevision: String?,
    val ownerKey: String,
)

data class ListeningEvent(val track: Track, val playedAt: Long, val playedMs: Long)

/** Defensive copies also freeze Track.artists, which providers may return as mutable lists. */
class PersonalListeningSnapshot(
    val owner: ListeningOwner? = null,
    recentEvents: List<ListeningEvent> = emptyList(),
    likedTracks: List<Track> = emptyList(),
    likedRefs: Set<TrackRef> = emptySet(),
    val isLoading: Boolean = false,
) {
    val recentEvents: List<ListeningEvent> = Collections.unmodifiableList(
        recentEvents.map { it.copy(track = it.track.listeningSnapshotCopy()) },
    )
    val likedTracks: List<Track> = Collections.unmodifiableList(likedTracks.map { it.listeningSnapshotCopy() })
    val likedRefs: Set<TrackRef> = Collections.unmodifiableSet(LinkedHashSet(likedRefs))
}

private fun Track.listeningSnapshotCopy(): Track = copy(artists = Collections.unmodifiableList(artists.toList()))
