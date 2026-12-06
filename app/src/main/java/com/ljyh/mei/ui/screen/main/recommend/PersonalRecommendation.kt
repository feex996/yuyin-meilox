package com.ljyh.mei.ui.screen.main.recommend

import com.ljyh.mei.source.api.Track
import com.ljyh.mei.source.api.TrackRef
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

/** Pure inputs: ownership and actual listening time are captured by the playback repository. */
internal data class PersonalRecommendationListen(
    val track: Track,
    val playedAt: Long,
    val playedMs: Long,
)

internal data class PersonalRecommendationProfile(
    val providerId: String,
    val recentFavorites: List<Track> = emptyList(),
    val recentTracks: List<Track> = emptyList(),
    val artistSeeds: List<String> = emptyList(),
    val artistWeights: Map<String, Double> = emptyMap(),
    val recentArtists: Set<String> = emptySet(),
    val artistNames: Map<String, String> = emptyMap(),
    val trackWeights: Map<TrackRef, Double> = emptyMap(),
    val lastPlayedAt: Map<TrackRef, Long> = emptyMap(),
    val likedRefs: Set<TrackRef> = emptySet(),
) {
    val personalized: Boolean get() = trackWeights.isNotEmpty() || likedRefs.isNotEmpty()
    val profileTrackCount: Int get() = trackWeights.size
}

internal enum class PersonalRecommendationOrigin { RECENT, LIKED, ARTIST, DAILY, DISCOVERY }

internal data class PersonalRecommendationCandidate(
    val track: Track,
    val origin: PersonalRecommendationOrigin,
)

internal data class PersonalRecommendationResult(val track: Track, val reason: String)

/** A bounded, explainable recent-listening heuristic; no network, Android clock, or account state. */
internal object PersonalRecommendation {
    const val DAY_MS = 86_400_000L
    const val WINDOW_MS = 30 * DAY_MS
    private const val HALF_LIFE_MS = 7 * DAY_MS
    private const val DAILY_REPEAT_LIMIT = 3
    private const val FAVORITES_LIMIT = 12
    private val separators = Regex("[\\p{P}\\p{Z}\\s]+")
    private val unknownArtists = setOf("未知歌手", "未知艺术家", "unknown", "unknownartist", "variousartists", "群星")

    fun profile(
        providerId: String,
        events: List<PersonalRecommendationListen>,
        likedTracks: List<Track>,
        likedRefs: Set<TrackRef> = emptySet(),
        nowMs: Long,
    ): PersonalRecommendationProfile {
        val trackWeights = linkedMapOf<TrackRef, Double>()
        val artists = linkedMapOf<String, Double>()
        val recentArtists = linkedSetOf<String>()
        val displayNames = linkedMapOf<String, String>()
        val lastPlayedAt = linkedMapOf<TrackRef, Long>()
        val songs = linkedMapOf<TrackRef, Track>()
        val repeats = mutableMapOf<Pair<TrackRef, Long>, Int>()
        events.asSequence()
            .filter { it.track.ref.providerId == providerId && it.track.title.isNotBlank() }
            .filter { it.playedAt > 0 && it.playedAt <= nowMs && nowMs - it.playedAt <= WINDOW_MS }
            .filter { isQualified(it.playedMs, it.track.durationMs) }
            .sortedWith(compareByDescending<PersonalRecommendationListen> { it.playedAt }.thenBy { it.track.ref.trackId })
            .forEach { event ->
                val day = event.track.ref to event.playedAt / DAY_MS
                val count = repeats.getOrDefault(day, 0)
                if (count >= DAILY_REPEAT_LIMIT) return@forEach
                repeats[day] = count + 1
                val completion = if (event.track.durationMs > 0) {
                    (event.playedMs.toDouble() / event.track.durationMs).coerceIn(0.0, 1.0)
                } else 0.0
                val weight = 0.5.pow((nowMs - event.playedAt).toDouble() / HALF_LIFE_MS) * (1.0 + completion * 0.5)
                val ref = event.track.ref
                trackWeights[ref] = trackWeights.getOrDefault(ref, 0.0) + weight
                lastPlayedAt.putIfAbsent(ref, event.playedAt)
                songs.putIfAbsent(ref, event.track)
                val names = artistNames(event.track)
                names.forEach { (key, name) ->
                    artists[key] = artists.getOrDefault(key, 0.0) + weight / sqrt(names.size.toDouble())
                    recentArtists += key
                    displayNames.putIfAbsent(key, name)
                }
            }
        val likes = likedTracks.filter { it.ref.providerId == providerId && it.title.isNotBlank() }.distinctBy { it.ref }
        likes.take(100).forEach { track ->
            val names = artistNames(track)
            names.forEach { (key, name) ->
                artists[key] = artists.getOrDefault(key, 0.0) + 0.75 / sqrt(names.size.toDouble())
                displayNames.putIfAbsent(key, name)
            }
        }
        val favorites = trackWeights.entries.sortedWith(
            compareByDescending<Map.Entry<TrackRef, Double>> { it.value }
                .thenByDescending { lastPlayedAt[it.key] ?: 0L }.thenBy { it.key.trackId },
        ).mapNotNull { songs[it.key] }.take(FAVORITES_LIMIT)
        return PersonalRecommendationProfile(
            providerId = providerId,
            recentFavorites = favorites,
            recentTracks = songs.values.toList(),
            artistSeeds = artists.entries.sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
                .mapNotNull { displayNames[it.key] }.take(6),
            artistWeights = artists.toMap(),
            recentArtists = recentArtists.toSet(),
            artistNames = displayNames.toMap(),
            trackWeights = trackWeights.toMap(),
            lastPlayedAt = lastPlayedAt.toMap(),
            likedRefs = (likedRefs.filter { it.providerId == providerId } + likes.map { it.ref }).toSet(),
        )
    }

    fun isQualified(playedMs: Long, durationMs: Long): Boolean {
        val threshold = if (durationMs > 0) minOf(30_000L, (durationMs / 2).coerceAtLeast(1L)) else 30_000L
        return playedMs >= threshold
    }

    fun artistMatches(track: Track, artist: String): Boolean = normalized(artist) in artistNames(track)

    fun hasUnseenCandidates(
        profile: PersonalRecommendationProfile,
        candidates: List<PersonalRecommendationCandidate>,
        previous: List<Track>,
    ): Boolean = candidates.any { eligible(it.track, profile.providerId, previous) }

    fun rank(
        profile: PersonalRecommendationProfile,
        candidates: List<PersonalRecommendationCandidate>,
        previous: List<Track> = emptyList(),
        nowMs: Long,
        seed: Int = 0,
        limit: Int = 60,
    ): List<PersonalRecommendationResult> {
        if (limit <= 0) return emptyList()
        val random = Random(seed)
        val strongestArtist = profile.artistWeights.values.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
        val strongestTrack = profile.trackWeights.values.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
        data class Scored(val candidate: PersonalRecommendationCandidate, val score: Double)
        val deduplicated = mutableListOf<Scored>()
        val recentByTitle = profile.recentTracks.groupBy { normalized(it.title) }
        candidates.forEach { candidate ->
            val track = candidate.track
            if (!eligible(track, profile.providerId, previous)) return@forEach
            val affinity = artistNames(track).keys.maxOfOrNull { profile.artistWeights[it] ?: 0.0 } ?: 0.0
            val lastPlayed = recentByTitle[normalized(track.title)].orEmpty().asSequence()
                .filter { sameRecording(it, track) }.mapNotNull { profile.lastPlayedAt[it.ref] }.maxOrNull()
                ?: profile.lastPlayedAt[track.ref]
            val cooldown = when {
                lastPlayed == null -> 0.0
                nowMs - lastPlayed < DAY_MS / 4 -> 5.0
                nowMs - lastPlayed < DAY_MS -> 2.0
                else -> 0.0
            }
            val score = when (candidate.origin) {
                PersonalRecommendationOrigin.ARTIST -> 1.4
                PersonalRecommendationOrigin.DAILY -> 1.2
                PersonalRecommendationOrigin.DISCOVERY -> 1.0
                PersonalRecommendationOrigin.LIKED -> 0.8
                PersonalRecommendationOrigin.RECENT -> 0.3
            } + affinity / strongestArtist * 4.0 +
                (profile.trackWeights[track.ref] ?: 0.0) / strongestTrack * 1.2 +
                (if (track.ref in profile.likedRefs) 1.8 else 0.0) - cooldown + random.nextDouble() * 0.6
            val existing = deduplicated.indexOfFirst { sameRecording(it.candidate.track, track) }
            val scored = Scored(candidate, score)
            if (existing < 0) deduplicated += scored
            else if (score > deduplicated[existing].score) deduplicated[existing] = scored
        }
        val result = mutableListOf<PersonalRecommendationResult>()
        val artistCounts = mutableMapOf<String, Int>()
        var lastArtist = previous.lastOrNull()?.let(::primaryArtist)
        while (result.size < limit && deduplicated.isNotEmpty()) {
            // Keep familiar artists apart, and prefer an underrepresented artist while one remains.
            val underLimit = deduplicated.filter { (primaryArtist(it.candidate.track)?.let { key -> artistCounts[key] } ?: 0) < 3 }
            val pool = underLimit.ifEmpty { deduplicated }
            val selected = pool.maxBy { scored ->
                val artist = primaryArtist(scored.candidate.track)
                scored.score - (artist?.let { artistCounts[it] } ?: 0) * 1.8 - (if (artist != null && artist == lastArtist) 4.0 else 0.0)
            }
            deduplicated.remove(selected)
            val track = selected.candidate.track
            val artist = primaryArtist(track)
            if (artist != null) artistCounts[artist] = (artistCounts[artist] ?: 0) + 1
            lastArtist = artist
            result += PersonalRecommendationResult(track, reason(profile, selected.candidate))
        }
        return result
    }

    /** Conservative metadata deduplication keeps live/remix versions and different performances separate. */
    fun sameRecording(left: Track, right: Track): Boolean {
        if (left.ref == right.ref) return true
        if (left.ref.providerId != right.ref.providerId || normalized(left.title) != normalized(right.title)) return false
        val leftArtists = artistNames(left).keys
        if (leftArtists.isEmpty() || leftArtists != artistNames(right).keys) return false
        if (normalized(left.version.orEmpty()) != normalized(right.version.orEmpty()) || left.explicit != right.explicit) return false
        return left.durationMs <= 0 || right.durationMs <= 0 || abs(left.durationMs - right.durationMs) <= 2_000L
    }

    private fun reason(profile: PersonalRecommendationProfile, candidate: PersonalRecommendationCandidate): String {
        if (candidate.track.ref in profile.likedRefs) return "来自你喜欢的音乐"
        val artist = artistNames(candidate.track).keys.filter { it in profile.artistWeights }
            .maxByOrNull { profile.artistWeights[it] ?: 0.0 }
        if (artist != null) {
            val name = profile.artistNames[artist].orEmpty()
            return if (artist in profile.recentArtists) "最近常听 $name" else "你喜欢的歌手 $name"
        }
        if (candidate.track.ref in profile.trackWeights) return "根据你的近期收听"
        return if (candidate.origin == PersonalRecommendationOrigin.DAILY) "音源每日推荐" else "发现新音乐"
    }

    private fun eligible(track: Track, providerId: String, previous: List<Track>): Boolean =
        track.ref.providerId == providerId && track.title.isNotBlank() && previous.none { sameRecording(it, track) }

    private fun primaryArtist(track: Track): String? = artistNames(track).keys.firstOrNull()

    private fun artistNames(track: Track): Map<String, String> = buildMap {
        track.artists.forEach { artist ->
            val key = normalized(artist.name)
            if (key.isNotEmpty() && key !in unknownArtists) putIfAbsent(key, artist.name.trim())
        }
    }

    private fun normalized(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(separators, "")
}
