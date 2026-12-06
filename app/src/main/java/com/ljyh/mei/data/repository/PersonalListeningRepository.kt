package com.ljyh.mei.data.repository

import com.ljyh.mei.data.model.ListeningEvent
import com.ljyh.mei.data.model.ListeningOwner
import com.ljyh.mei.data.model.PersonalListeningSnapshot
import com.ljyh.mei.data.model.room.PersonalHistoryItem
import com.ljyh.mei.data.model.room.Song
import com.ljyh.mei.di.AppDatabase
import com.ljyh.mei.source.api.AccountRevisionCapability
import com.ljyh.mei.source.api.LibraryCapability
import com.ljyh.mei.source.api.LibraryCollection
import com.ljyh.mei.source.api.PageRequest
import com.ljyh.mei.source.api.SourceAlbum
import com.ljyh.mei.source.api.SourceArtist
import com.ljyh.mei.source.api.SourceCapability
import com.ljyh.mei.source.api.SourceItem
import com.ljyh.mei.source.api.Track
import com.ljyh.mei.source.api.TrackRef
import com.ljyh.mei.source.core.SourcePreferences
import com.ljyh.mei.source.core.SourceRouter
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

/** Preferences belong to a verified account, or to an explicit accountless provider guest scope. */
@Singleton
class PersonalListeningRepository @Inject constructor(
    database: AppDatabase,
    private val router: SourceRouter,
    private val preferences: SourcePreferences,
) {
    private val history = database.historyDao()
    private val refreshVersion = MutableStateFlow(0L)

    /** User retry also retries transient account/liked-library failures within the same scope. */
    fun refresh() { refreshVersion.update { it + 1L } }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeSnapshot(): Flow<PersonalListeningSnapshot> {
        val scopes = combine(
            preferences.settings.map { it.preferredBrowseProvider }.distinctUntilChanged(),
            router.registry.revision,
            refreshVersion,
        ) { id, _, _ -> router.registry.provider(id) }.flatMapLatest { provider ->
            val revisions = (provider as? AccountRevisionCapability)?.accountRevision
            if (provider == null || revisions == null && SourceCapability.ACCOUNT in provider.capabilities) flowOf(null)
            else {
                val version = provider.version
                (revisions ?: flowOf(null)).map { revision -> CapturedListeningProvider(provider, version, revision) }
            }
        }
        return personalListeningSnapshots(scopes, ::resolveOwner, ::isCurrent, ::observeEvents, ::observeLikes)
    }

    /** Called at play start, on the playback thread; resolution can never bind a later account. */
    internal fun capturePlaybackOwner(providerId: String?): CapturedListeningProvider? =
        capturePlaybackListeningProvider(providerId?.let(router.registry::provider))

    internal suspend fun resolveOwner(capture: CapturedListeningProvider): ListeningOwner? =
        withTimeoutOrNull(OWNER_TIMEOUT_MS) {
            resolveListeningOwner(capture, ::isCurrent) { router.account(it) }
        }

    internal suspend fun recordStart(song: Song, playedAt: Long, owner: ListeningOwner?): Long =
        history.startListeningHistory(song, playedAt, owner?.ownerKey)

    internal suspend fun recordCompleted(historyId: Long, playedMs: Long, endReason: String) {
        // The row already owns its captured account. Completion only adds actual session statistics.
        history.completeListeningHistory(historyId, playedMs.coerceAtLeast(0L), endReason)
    }

    private suspend fun isCurrent(capture: CapturedListeningProvider): Boolean =
        router.registry.provider(capture.provider.id) === capture.provider &&
            router.registry.instance(capture.provider.instanceId) === capture.provider &&
            capture.provider.version == capture.version &&
            (capture.provider as? AccountRevisionCapability)?.accountRevision?.first() == capture.revision

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeEvents(owner: ListeningOwner): Flow<List<ListeningEvent>> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(WINDOW_REFRESH_MS)
        }
    }.flatMapLatest { now ->
        history.observePersonalHistory(owner.ownerKey, now - RECENT_LISTENING_WINDOW_MS, Long.MAX_VALUE)
    }.map { rows -> personalListeningEvents(rows, owner, System.currentTimeMillis()) }
        .catch { error ->
            if (error is CancellationException) throw error
            emit(emptyList())
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeLikes(capture: CapturedListeningProvider): Flow<ListeningLikes> =
        router.trackLikeRevision.flatMapLatest { loadLikes(capture) }

    private fun loadLikes(capture: CapturedListeningProvider): Flow<ListeningLikes> = flow {
        val library = capture.provider as? LibraryCapability
        if (SourceCapability.LIBRARY !in capture.provider.capabilities ||
            LibraryCollection.LIKED_TRACKS !in library?.collections.orEmpty()) {
            emit(ListeningLikes())
            return@flow
        }
        emit(ListeningLikes(loading = true)) // Do not make the local history wait for the network.
        val tracks = linkedMapOf<TrackRef, Track>()
        var offset = 0
        var cursor: String? = null
        val cursors = mutableSetOf<String>()
        try {
            for (pageNumber in 0 until MAX_LIKED_PAGES) {
                if (!isCurrent(capture)) return@flow
                val page = withTimeoutOrNull(LIKES_PAGE_TIMEOUT_MS) {
                    router.library(capture.provider.id, LibraryCollection.LIKED_TRACKS,
                        PageRequest(offset = offset, limit = LIKES_PAGE_SIZE, cursor = cursor))
                } ?: break
                if (!isCurrent(capture)) return@flow
                page.items.filterIsInstance<SourceItem.TrackItem>().forEach { tracks[it.track.ref] = it.track }
                emit(ListeningLikes(tracks.values.toList(), tracks.keys.toSet(), loading = page.hasMore))
                if (!page.hasMore) return@flow
                if (page.items.isEmpty()) break
                offset += page.items.size
                cursor = page.nextCursor
                if (cursor != null && !cursors.add(checkNotNull(cursor))) break
            }
        } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
        } catch (_: Exception) {
            // Optional remote preferences cannot remove already available local listening events.
        }
        if (isCurrent(capture)) emit(ListeningLikes(tracks.values.toList(), tracks.keys.toSet()))
    }

    private companion object {
        const val OWNER_TIMEOUT_MS = 5_000L
        const val LIKES_PAGE_TIMEOUT_MS = 10_000L
        const val LIKES_PAGE_SIZE = 100
        const val MAX_LIKED_PAGES = 5
        const val WINDOW_REFRESH_MS = 60_000L
    }
}

internal const val RECENT_LISTENING_WINDOW_MS = 30L * 24L * 60L * 60L * 1_000L

internal fun personalListeningEvents(
    rows: List<PersonalHistoryItem>,
    owner: ListeningOwner,
    now: Long,
): List<ListeningEvent> = rows.mapNotNull { row ->
    val played = row.playedDurationMs ?: return@mapNotNull null
    if (row.ownerKey != owner.ownerKey || row.song.providerId != owner.providerId || played < 0L ||
        row.playedAt < now - RECENT_LISTENING_WINDOW_MS || row.playedAt > now) return@mapNotNull null
    val song = row.song
    ListeningEvent(
        track = Track(
            ref = TrackRef(song.providerId, song.providerTrackId.ifEmpty { song.id }),
            title = song.title,
            artists = song.artist.map { SourceArtist(it) },
            album = SourceAlbum(song.album),
            durationMs = song.duration,
            artworkUrl = song.cover,
        ),
        playedAt = row.playedAt,
        playedMs = played,
    )
}
