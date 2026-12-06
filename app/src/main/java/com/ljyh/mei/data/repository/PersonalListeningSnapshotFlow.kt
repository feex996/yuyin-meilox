package com.ljyh.mei.data.repository

import com.ljyh.mei.data.model.ListeningEvent
import com.ljyh.mei.data.model.ListeningOwner
import com.ljyh.mei.data.model.PersonalListeningSnapshot
import com.ljyh.mei.source.api.Track
import com.ljyh.mei.source.api.TrackRef
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transform

internal const val OWNER_RETRY_DELAY_MS = 2_000L

internal data class ListeningLikes(
    val tracks: List<Track> = emptyList(),
    val refs: Set<TrackRef> = emptySet(),
    val loading: Boolean = false,
)

/** Reset before resolving the next owner, and cancel every old database/network collector. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun <S> personalListeningSnapshots(
    scopes: Flow<S?>,
    resolveOwner: suspend (S) -> ListeningOwner?,
    isCurrent: suspend (S) -> Boolean,
    events: (ListeningOwner) -> Flow<List<ListeningEvent>>,
    likes: (S) -> Flow<ListeningLikes>,
): Flow<PersonalListeningSnapshot> = scopes.flatMapLatest { captured ->
    flow {
        emit(PersonalListeningSnapshot(isLoading = captured != null))
        if (captured == null) return@flow
        var owner = resolveOwner(captured)
        if (owner == null && isCurrent(captured)) {
            emit(PersonalListeningSnapshot())
            // A transient account read must not force cold start until the next source change.
            delay(OWNER_RETRY_DELAY_MS)
            if (isCurrent(captured)) owner = resolveOwner(captured)
        }
        if (owner == null) {
            emit(PersonalListeningSnapshot())
            return@flow
        }
        emitAll(combine(events(owner), likes(captured)) { recent, liked ->
            PersonalListeningSnapshot(owner, recent, liked.tracks, liked.refs, liked.loading)
        }.transform { snapshot ->
            emit(if (isCurrent(captured)) snapshot else PersonalListeningSnapshot())
        })
    }
}
