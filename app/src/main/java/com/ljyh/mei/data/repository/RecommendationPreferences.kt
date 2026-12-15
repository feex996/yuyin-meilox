package com.ljyh.mei.data.repository

import android.content.Context
import com.ljyh.mei.source.api.Track
import com.ljyh.mei.source.api.TrackRefCodec
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Local recommendation feedback. It never changes likes, playlists, or playback history. */
@Singleton
class RecommendationPreferences @Inject constructor(@ApplicationContext context: Context) {
    private val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
    private val mutableHiddenTrackRefs = MutableStateFlow(readHiddenTrackRefs())
    val hiddenTrackRefs = mutableHiddenTrackRefs.asStateFlow()

    fun isHidden(track: Track): Boolean = RecommendationTastePolicy.key(track) in hiddenTrackRefs.value

    @Synchronized
    fun hide(track: Track) {
        val key = RecommendationTastePolicy.key(track)
        val updated = LinkedHashSet(hiddenTrackRefs.value).apply {
            remove(key)
            add(key)
            while (size > MAX_HIDDEN_TRACKS) remove(first())
        }
        persist(updated)
    }

    @Synchronized
    fun reset() {
        if (hiddenTrackRefs.value.isEmpty()) return
        preferences.edit().remove(KEY_HIDDEN_TRACKS).apply()
        mutableHiddenTrackRefs.value = emptySet()
    }

    private fun readHiddenTrackRefs(): Set<String> =
        preferences.getStringSet(KEY_HIDDEN_TRACKS, emptySet()).orEmpty().toSet()

    private fun persist(values: Set<String>) {
        preferences.edit().putStringSet(KEY_HIDDEN_TRACKS, values).apply()
        mutableHiddenTrackRefs.value = values.toSet()
    }

    private companion object {
        const val FILE_NAME = "recommendation_preferences"
        const val KEY_HIDDEN_TRACKS = "hidden_track_refs"
        const val MAX_HIDDEN_TRACKS = 500
    }
}

internal object RecommendationTastePolicy {
    fun key(track: Track): String = TrackRefCodec.encode(track.ref)

    fun visibleTracks(tracks: List<Track>, hiddenTrackRefs: Set<String>): List<Track> =
        if (hiddenTrackRefs.isEmpty()) tracks else tracks.filterNot { key(it) in hiddenTrackRefs }
}
