package com.ljyh.mei.ui.screen.main.recommend

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljyh.mei.data.model.PersonalListeningSnapshot
import com.ljyh.mei.data.repository.PersonalListeningRepository
import com.ljyh.mei.source.api.AccountRevisionCapability
import com.ljyh.mei.source.api.ContentType
import com.ljyh.mei.source.api.FeedKind
import com.ljyh.mei.source.api.MusicProvider
import com.ljyh.mei.source.api.PageRequest
import com.ljyh.mei.source.api.PlaylistRef
import com.ljyh.mei.source.api.SourceCapability
import com.ljyh.mei.source.api.SourceErrorCode
import com.ljyh.mei.source.api.SourceException
import com.ljyh.mei.source.api.SourceFeatureCapability
import com.ljyh.mei.source.api.SourceItem
import com.ljyh.mei.source.api.Track
import com.ljyh.mei.source.api.TrackRef
import com.ljyh.mei.source.core.ProviderRegistry
import com.ljyh.mei.source.core.SourceHomeCacheOwner
import com.ljyh.mei.source.core.SourceHomeFeedCache
import com.ljyh.mei.source.core.SourcePreferences
import com.ljyh.mei.source.core.SourceRouter
import com.ljyh.mei.source.shared.SharedOnlineRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Reasons and recent favorites belong to the same source/account as tracks. */
data class RecommendFeedState(
    val providerId: String = "",
    val tracks: List<Track> = emptyList(),
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val exhausted: Boolean = false,
    val failed: Boolean = false,
    val batch: Int = 0,
    val forcePlay: Boolean = false,
    val reasons: Map<TrackRef, String> = emptyMap(),
    val personalized: Boolean = false,
    val profileTrackCount: Int = 0,
    val recentFavorites: List<Track> = emptyList(),
)

/** Recent listening supplies personal artist searches; source discovery supplies exploration and cold starts. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class RecommendFeedViewModel @Inject constructor(
    private val router: SourceRouter,
    private val preferences: SourcePreferences,
    private val registry: ProviderRegistry,
    private val homeCache: SourceHomeFeedCache,
    private val onlineRepository: SharedOnlineRepository,
    private val listeningRepository: PersonalListeningRepository,
) : ViewModel() {
    private data class FeedOwner(
        val providerId: String,
        val provider: MusicProvider?,
        val version: String?,
        val accountRevision: String?,
    )

    private sealed interface Stage {
        data object Daily : Stage
        data object Feed : Stage
        data class Search(val artist: String, val offset: Int = 0) : Stage
        data class Playlist(val ref: PlaylistRef, val offset: Int = 0, val cursor: String? = null) : Stage
    }

    private data class StageResult(
        val candidates: List<PersonalRecommendationCandidate> = emptyList(),
        val next: List<Stage> = emptyList(),
    )

    private val mutableState = MutableStateFlow(RecommendFeedState())
    val state: StateFlow<RecommendFeedState> = mutableState.asStateFlow()
    private var owner: FeedOwner? = null
    private var latestSnapshot: PersonalListeningSnapshot? = null
    private var snapshotProvider: MusicProvider? = null
    private var profile = PersonalRecommendationProfile("")
    private val stages = ArrayDeque<Stage>()
    private val seededArtists = hashSetOf<String>()
    private var loadJob: Job? = null
    private var generation = 0L
    private var firstBatch = true

    init {
        viewModelScope.launch {
            registry.awaitInitialized()
            combine(
                preferences.settings.map { it.preferredBrowseProvider }.distinctUntilChanged(),
                registry.revision,
            ) { id, _ ->
                val provider = registry.provider(id)
                FeedOwner(id, provider, provider?.version, null)
            }.distinctUntilChanged().flatMapLatest { selected ->
                val revisions = (selected.provider as? AccountRevisionCapability)?.accountRevision ?: flowOf(null)
                revisions.map { selected.copy(accountRevision = it) }
            }.distinctUntilChanged().collect { reset(it) }
        }
        viewModelScope.launch {
            listeningRepository.observeSnapshot().collect { snapshot ->
                latestSnapshot = snapshot
                snapshotProvider = snapshot.owner?.let { registry.provider(it.providerId) }
                val current = owner ?: return@collect
                refreshProfile(current)
                addArtistStages()
                if (stages.isNotEmpty()) mutableState.update { it.copy(exhausted = false) }
                if (state.value.tracks.isEmpty() && !state.value.loading && loadJob?.isActive != true &&
                    (stages.isNotEmpty() || profile.recentFavorites.isNotEmpty() || matchingSnapshot(current)?.likedTracks?.isNotEmpty() == true)
                ) {
                    firstBatch = true
                    mutableState.update { it.copy(loading = true, failed = false) }
                    load(generation, current)
                }
            }
        }
    }

    fun retry() = regenerate(forcePlay = false)
    fun shuffleNew() = regenerate(forcePlay = true)

    private fun regenerate(forcePlay: Boolean) {
        listeningRepository.refresh()
        owner?.let { reset(it, forcePlay) }
    }

    /** Append or retry in place, keeping the current recommendation and playback queue intact. */
    fun loadMore() {
        val current = state.value
        val captured = owner ?: return
        if (current.exhausted || current.tracks.isEmpty() || loadJob?.isActive == true) return
        mutableState.update { it.copy(loadingMore = true, failed = false) }
        load(generation, captured)
    }

    private fun reset(captured: FeedOwner, forcePlay: Boolean = false) {
        generation++
        loadJob?.cancel()
        owner = captured
        stages.clear()
        seededArtists.clear()
        firstBatch = true
        mutableState.value = RecommendFeedState(
            providerId = captured.providerId,
            batch = state.value.batch + 1,
            forcePlay = forcePlay,
            loading = captured.provider != null,
            failed = captured.provider == null,
            exhausted = captured.provider == null,
        )
        refreshProfile(captured)
        if (captured.provider == null) return
        stages += Stage.Daily
        stages += Stage.Feed
        addArtistStages()
        load(generation, captured)
    }

    private fun matchingSnapshot(captured: FeedOwner): PersonalListeningSnapshot? {
        val snapshot = latestSnapshot ?: return null
        val account = snapshot.owner ?: return null
        return snapshot.takeIf {
            snapshotProvider === captured.provider && account.providerId == captured.providerId &&
                account.providerInstanceId == captured.provider?.instanceId && account.providerVersion == captured.version &&
                account.accountRevision == captured.accountRevision
        }
    }

    private fun refreshProfile(captured: FeedOwner) {
        val snapshot = matchingSnapshot(captured)
        profile = PersonalRecommendation.profile(
            providerId = captured.providerId,
            events = snapshot?.recentEvents.orEmpty().map { PersonalRecommendationListen(it.track, it.playedAt, it.playedMs) },
            likedTracks = snapshot?.likedTracks.orEmpty(),
            likedRefs = snapshot?.likedRefs.orEmpty(),
            nowMs = System.currentTimeMillis(),
        )
        mutableState.update {
            it.copy(personalized = profile.personalized, profileTrackCount = profile.profileTrackCount, recentFavorites = profile.recentFavorites)
        }
    }

    private fun addArtistStages() {
        val current = owner ?: return
        if (ContentType.TRACK !in router.searchTypes(current.providerId)) return
        profile.artistSeeds.forEach { artist ->
            if (seededArtists.add(artist.lowercase(Locale.ROOT).trim())) {
                // A new batch explores another page of this user's artists, rather than unrelated hot keywords.
                stages += Stage.Search(artist, if (state.value.batch % 2 == 0) SEARCH_PAGE else 0)
            }
        }
    }

    private fun load(token: Long, captured: FeedOwner) {
        loadJob = viewModelScope.launch {
            try {
                ensureCurrent(token, captured)
                val initial = firstBatch
                firstBatch = false
                val candidates = mutableListOf<PersonalRecommendationCandidate>()
                if (initial) {
                    candidates += profile.recentFavorites.take(6).map { PersonalRecommendationCandidate(it, PersonalRecommendationOrigin.RECENT) }
                    candidates += matchingSnapshot(captured)?.likedTracks.orEmpty().take(6)
                        .map { PersonalRecommendationCandidate(it, PersonalRecommendationOrigin.LIKED) }
                }
                val retryStages = mutableListOf<Stage>()
                var rounds = 0
                var personalRequested = false
                var hadFailure = false
                do {
                    val requestLimit = if (initial && rounds == 0) FIRST_REQUESTS else MORE_REQUESTS
                    val round = buildList<Stage> {
                        // An available profile contributes a fresh artist result on the first screen.
                        if (initial && !personalRequested) stages.firstOrNull { it is Stage.Search }?.let { personal ->
                            stages.remove(personal)
                            add(personal)
                        }
                        repeat(requestLimit - size) { stages.removeFirstOrNull()?.let(::add) }
                    }
                    if (round.isEmpty()) break
                    if (round.any { it is Stage.Search }) personalRequested = true
                    val results = coroutineScope {
                        round.map { stage -> async { stage to runCatching { loadStage(token, captured, stage) } } }.awaitAll()
                    }
                    ensureCurrent(token, captured)
                    results.forEach { (stage, result) ->
                        result.onSuccess {
                            candidates += it.candidates
                            stages.addAll(it.next)
                        }.onFailure { error ->
                            if (error is CancellationException) throw error
                            hadFailure = true
                            val code = (error as? SourceException)?.code
                            // Keep transport failures retryable without repeatedly spending requests in this load.
                            if (code == null || code in TRANSPORT_FAILURES) retryStages += stage
                        }
                    }
                    rounds++
                } while (rounds < 2 && stages.isNotEmpty() &&
                    (!PersonalRecommendation.hasUnseenCandidates(profile, candidates, state.value.tracks) ||
                        initial && !personalRequested && stages.any { it is Stage.Search }))
                ensureCurrent(token, captured)
                stages.addAll(retryStages)
                val added = PersonalRecommendation.rank(
                    profile, candidates, previous = state.value.tracks,
                    nowMs = System.currentTimeMillis(), seed = state.value.batch * 31 + state.value.tracks.size,
                )
                ensureCurrent(token, captured)
                mutableState.update {
                    it.copy(
                        tracks = it.tracks + added.map { row -> row.track },
                        reasons = it.reasons + added.associate { row -> row.track.ref to row.reason },
                        loading = false,
                        loadingMore = false,
                        exhausted = stages.isEmpty(),
                        failed = added.isEmpty() && hadFailure,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (token == generation) mutableState.update { it.copy(loading = false, loadingMore = false, failed = true) }
            }
        }
    }

    private suspend fun loadStage(token: Long, captured: FeedOwner, stage: Stage): StageResult {
        ensureCurrent(token, captured)
        val provider = captured.provider ?: throw SourceException(SourceErrorCode.MISSING_PROVIDER)
        val result = when (stage) {
            Stage.Daily -> {
                val discovery = (provider as? SourceFeatureCapability)?.features?.get("discovery").orEmpty()
                if (SourceCapability.FEATURES !in provider.capabilities || "dailySongs" !in discovery) StageResult()
                else StageResult(onlineRepository.screen("recommend-feed", captured.providerId).dailyRecommendations().tracks
                    .map { PersonalRecommendationCandidate(it, PersonalRecommendationOrigin.DAILY) })
            }
            Stage.Feed -> feedTracks(token, captured, provider)
            is Stage.Search -> {
                if (ContentType.TRACK !in router.searchTypes(captured.providerId)) return StageResult()
                val page = router.search(captured.providerId, stage.artist, ContentType.TRACK, PageRequest(offset = stage.offset, limit = SEARCH_PAGE))
                val tracks = page.items.mapNotNull { (it as? SourceItem.TrackItem)?.track }
                val next = stage.copy(offset = stage.offset + SEARCH_PAGE)
                StageResult(
                    tracks.filter { PersonalRecommendation.artistMatches(it, stage.artist) }
                        .map { PersonalRecommendationCandidate(it, PersonalRecommendationOrigin.ARTIST) },
                    listOfNotNull(next.takeIf { page.hasMore && tracks.isNotEmpty() && it.offset < MAX_SEARCH_OFFSET }),
                )
            }
            is Stage.Playlist -> {
                val page = router.playlistTracks(stage.ref, PageRequest(stage.offset, SEARCH_PAGE, stage.cursor))
                val next = stage.copy(offset = stage.offset + SEARCH_PAGE, cursor = page.nextCursor)
                StageResult(
                    page.items.map { PersonalRecommendationCandidate(it, PersonalRecommendationOrigin.DISCOVERY) },
                    listOfNotNull(next.takeIf { page.hasMore && page.items.isNotEmpty() && it.offset < MAX_SEARCH_OFFSET }),
                )
            }
        }
        ensureCurrent(token, captured)
        return result
    }

    private suspend fun feedTracks(token: Long, captured: FeedOwner, provider: MusicProvider): StageResult {
        if (SourceCapability.FEED !in provider.capabilities) return StageResult()
        val cacheOwner = SourceHomeCacheOwner(captured.providerId, provider.instanceId, captured.version.orEmpty(), captured.accountRevision)
        val guard: suspend () -> Unit = { ensureCurrent(token, captured) }
        val page = homeCache.read(cacheOwner, provider, ensureCurrent = guard)
            ?: router.getFeed(captured.providerId, FeedKind.HOME).also { fresh ->
                ensureCurrent(token, captured)
                if (!fresh.hasMore) homeCache.write(cacheOwner, fresh, ensureCurrent = guard)
            }
        ensureCurrent(token, captured)
        val items = page.sections.flatMap { it.items }
        val tracks = items.mapNotNull { (it as? SourceItem.TrackItem)?.track }
        // Some sources only return playlists on Home. Follow a few source-owned picks for a useful cold start.
        val playlists = if (tracks.size < SEARCH_PAGE && SourceCapability.PLAYLIST in provider.capabilities) {
            items.mapNotNull { (it as? SourceItem.PlaylistItem)?.playlist?.ref }.distinct().take(3).map { Stage.Playlist(it) }
        } else emptyList()
        return StageResult(tracks.map { PersonalRecommendationCandidate(it, PersonalRecommendationOrigin.DISCOVERY) }, playlists)
    }

    /** Guard every asynchronous boundary, including cache publication; registry IDs alone are insufficient. */
    private suspend fun ensureCurrent(token: Long, captured: FeedOwner) {
        currentCoroutineContext().ensureActive()
        if (token != generation || owner != captured || captured.provider == null ||
            registry.provider(captured.providerId) !== captured.provider || captured.provider.version != captured.version ||
            preferences.settings.first().preferredBrowseProvider != captured.providerId ||
            (captured.provider as? AccountRevisionCapability)?.accountRevision?.first() != captured.accountRevision
        ) throw CancellationException("Recommendation owner changed")
    }

    private companion object {
        const val SEARCH_PAGE = 20
        const val MAX_SEARCH_OFFSET = 80
        const val FIRST_REQUESTS = 4
        const val MORE_REQUESTS = 2
        val TRANSPORT_FAILURES = setOf(SourceErrorCode.NETWORK, SourceErrorCode.TIMEOUT, SourceErrorCode.UNAVAILABLE)
    }
}
