package com.ljyh.mei.source.core

import com.ljyh.mei.source.api.Track
import java.text.Normalizer
import java.util.Locale

data class MatchCandidate(val track: Track, val confidence: Double, val reasons: List<String>)

/** Conservative recording matching. Missing evidence never counts as agreement. */
class TrackMatcher {
    fun rank(origin: Track, candidates: List<Track>): List<MatchCandidate> = candidates
        .distinctBy { it.ref }
        .mapNotNull { candidate -> score(origin, candidate) }
        .sortedByDescending { it.confidence }

    fun automatic(candidates: List<MatchCandidate>): MatchCandidate? {
        val best = candidates.firstOrNull() ?: return null
        if (best.confidence < ACCEPT_THRESHOLD) return null
        if (candidates.size == 1 || best.confidence - candidates[1].confidence >= AMBIGUITY_MARGIN) return best
        // 余音：同一录音被多张专辑/合辑重复收录（歌名、歌手、版本一致，时长相差 ≤2 秒）不算歧义，
        // 取得分最高（专辑一致/时长最接近）的那条。原来这种情况一律判「有歧义」→ 自动换源匹配失败。
        val rivals = candidates.drop(1).filter { best.confidence - it.confidence < AMBIGUITY_MARGIN }
        return best.takeIf { rivals.all { sameRecording(best.track, it.track) } }
    }

    private fun sameRecording(a: Track, b: Track): Boolean =
        baseTitle(a.title) == baseTitle(b.title) && artistNames(a) == artistNames(b) && versions(a) == versions(b) &&
            a.durationMs > 0 && b.durationMs > 0 && kotlin.math.abs(a.durationMs - b.durationMs) <= 2_000

    /** Search summaries may omit duration; hints only decide whether a bounded detail read is useful. */
    internal fun needsMatchMetadata(origin: Track, candidate: Track): Boolean {
        if (origin.durationMs <= 0 || candidate.durationMs > 0 ||
            origin.explicit != candidate.explicit || versions(origin) != versions(candidate)) return false
        val originIsrc = validIsrc(origin.isrc)
        val candidateIsrc = validIsrc(candidate.isrc)
        if (originIsrc != null && candidateIsrc != null && originIsrc != candidateIsrc) return false
        val title = baseTitle(origin.title)
        if (title.isBlank() || title != baseTitle(candidate.title)) return false
        val artists = artistNames(origin)
        val others = artistNames(candidate)
        return artists.isNotEmpty() && others.isNotEmpty() &&
            (artists.containsAll(others) || others.containsAll(artists))
    }

    internal fun alternate(origin: Track, candidates: List<Track>): Track? {
        val title = alternateTitle(origin.title)
        val artists = artistNames(origin)
        val version = versions(origin)
        if (title.isBlank() || artists.isEmpty() || origin.durationMs <= 0 ||
            version.any { it !in SAFE_ALTERNATE_VERSIONS }) return null
        val matches = candidates.distinctBy(Track::ref).filter { candidate ->
            val candidateVersion = versions(candidate)
            candidate.ref != origin.ref && origin.explicit == candidate.explicit &&
                candidateVersion != version && candidateVersion.all { it in SAFE_ALTERNATE_VERSIONS } &&
                alternateTitle(candidate.title) == title && artistNames(candidate) == artists &&
                candidate.durationMs > 0 &&
                kotlin.math.abs(origin.durationMs - candidate.durationMs) <= minOf(45_000.0, origin.durationMs * 0.2)
        }
        return matches.singleOrNull()
    }

    internal fun alternateTitle(title: String): String = normalize(
        title.replace(VERSION_SUFFIX) { suffix ->
            val markers = versionMarkers(suffix.value)
            if (markers.isNotEmpty() && markers.all { it in SAFE_ALTERNATE_VERSIONS }) "" else suffix.value
        },
    )

    private fun score(origin: Track, candidate: Track): MatchCandidate? {
        if (origin.explicit != candidate.explicit || versions(origin) != versions(candidate)) return null
        val originIsrc = validIsrc(origin.isrc)
        val candidateIsrc = validIsrc(candidate.isrc)
        if (!originIsrc.isNullOrBlank() && !candidateIsrc.isNullOrBlank()) {
            if (origin.durationMs > 0 && candidate.durationMs > 0 && !durationsAgree(origin.durationMs, candidate.durationMs)) return null
            return if (originIsrc == candidateIsrc) MatchCandidate(candidate, 1.0, listOf("isrc", "version")) else null
        }
        // 余音：跨平台时歌名常带不同的括号副标题（「(feat. xx)」「(电视剧《xx》主题曲)」「(恋爱的条件)」），
        // 版本标记（Live/伴奏/Remix…）已经在上面要求一致，这里允许去掉括号/后缀后的主歌名相同，置信度略降。
        val exactTitle = normalize(origin.title) == normalize(candidate.title)
        if (!exactTitle && (baseTitle(origin.title).isBlank() || baseTitle(origin.title) != baseTitle(candidate.title))) return null
        val artists = artistNames(origin)
        val others = artistNames(candidate)
        if (artists.isEmpty() || others.isEmpty()) return null
        // 歌手须一致；只差合作/feat. 歌手（一方是另一方的子集）也接受，置信度略降
        val exactArtists = artists == others
        if (!exactArtists && !(artists.containsAll(others) || others.containsAll(artists))) return null
        if (origin.durationMs <= 0 || candidate.durationMs <= 0) return null
        val difference = kotlin.math.abs(origin.durationMs - candidate.durationMs)
        if (!durationsAgree(origin.durationMs, candidate.durationMs)) return null
        val albumMatches = normalize(origin.album.title).isNotBlank() && normalize(origin.album.title) == normalize(candidate.album.title)
        val confidence = 0.93 + (if (albumMatches) 0.05 else 0.0) - difference.toDouble() / 100_000 -
            (if (exactTitle) 0.0 else RELAXED_PENALTY) - (if (exactArtists) 0.0 else RELAXED_PENALTY)
        return MatchCandidate(candidate, confidence, listOf("title", "artists", "duration", "version") + if (albumMatches) listOf("album") else emptyList())
    }

    private fun versions(track: Track): Set<String> =
        versionMarkers(track.title + " " + track.version.orEmpty() + " " + track.album.title)

    private fun versionMarkers(value: String): Set<String> {
        val text = normalize(value)
        return VERSION_MARKERS.filter { (_, marker) -> marker.containsMatchIn(text) }.keys
    }
    /** 主歌名：去掉所有括号段、「 - 副标题」后缀和 feat. 部分后归一化。 */
    private fun baseTitle(value: String): String = normalize(
        value.replace(BRACKETS, " ").replace(DASH_SUFFIX, "").replace(FEAT_SUFFIX, ""),
    )

    private fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(Regex("[\\p{P}\\p{Z}\\s]+"), " ").trim()

    private fun artistNames(track: Track): Set<String> =
        track.artists.map { normalize(it.name) }.filter(String::isNotBlank).toSet()

    private fun validIsrc(value: String?): String? = value?.filter(Char::isLetterOrDigit)?.uppercase(Locale.ROOT)
        ?.takeIf { Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}").matches(it) }

    private fun durationsAgree(origin: Long, candidate: Long): Boolean {
        val difference = kotlin.math.abs(origin - candidate)
        return difference <= 3_000 && difference <= origin * 0.02
    }

    companion object {
        const val ACCEPT_THRESHOLD = 0.91
        const val AMBIGUITY_MARGIN = 0.04
        /** 主歌名相同但括号副标题不同、或只差合作歌手时的扣分；两项都放宽时须专辑一致才过 0.91。 */
        private const val RELAXED_PENALTY = 0.01
        private val BRACKETS = Regex("""\([^()]*\)|（[^（）]*）|\[[^\[\]]*\]|【[^【】]*】""")
        private val DASH_SUFFIX = Regex("""\s+[-–—]\s+.+$""")
        private val FEAT_SUFFIX = Regex("""(?i)\s+(?:feat|ft)\.?\s.*$""")
        private val VERSION_MARKERS = listOf("live", "remix", "cover", "instrumental", "acoustic", "karaoke", "伴奏", "翻唱", "现场", "現場", "纯音乐", "純音樂", "重制", "重製", "remaster", "remastered", "sped", "slowed")
            .associateWith { Regex("(^|[^a-z])${Regex.escape(it)}([^a-z]|$)") }
        private val SAFE_ALTERNATE_VERSIONS = setOf("live", "acoustic", "现场", "現場", "重制", "重製", "remaster", "remastered")
        private val VERSION_SUFFIX = Regex("""(?:\([^()]++\)|（[^（）]++）|\[[^\[\]]++\]|\s+[-–—]\s+.+)\s*$""")
    }
}
