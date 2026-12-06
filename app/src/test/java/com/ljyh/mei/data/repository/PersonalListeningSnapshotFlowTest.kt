package com.ljyh.mei.data.repository

import com.ljyh.mei.data.model.ListeningEvent
import com.ljyh.mei.data.model.ListeningOwner
import com.ljyh.mei.data.model.PersonalListeningSnapshot
import com.ljyh.mei.source.api.ProviderInstanceId
import com.ljyh.mei.source.api.SourceArtist
import com.ljyh.mei.source.api.Track
import com.ljyh.mei.source.api.TrackRef
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PersonalListeningSnapshotFlowTest {
    @Test fun slowRemoteLikesDoNotDelayTheCapturedOwnerAndLocalEvents() = runTest {
        val scopes = MutableStateFlow<String?>("a")
        val remote = CompletableDeferred<Track>()
        val snapshots = mutableListOf<PersonalListeningSnapshot>()
        backgroundScope.launch {
            personalListeningSnapshots(scopes, { owner(it) }, { it == scopes.value },
                { flowOf(listOf(event("local"))) }, {
                    flow {
                        emit(ListeningLikes(loading = true))
                        val liked = remote.await()
                        emit(ListeningLikes(listOf(liked), setOf(liked.ref)))
                    }
                }).collect { snapshots += it }
        }
        runCurrent()
        val local = snapshots.last()
        assertEquals("a", local.owner?.ownerKey)
        assertEquals("local", local.recentEvents.single().track.ref.trackId)
        assertTrue(local.isLoading)
        assertTrue(local.likedTracks.isEmpty())
        remote.complete(track("liked"))
        runCurrent()
        assertEquals(setOf(TrackRef("demo", "liked")), snapshots.last().likedRefs)
        assertFalse(snapshots.last().isLoading)
    }

    @Test fun accountAndSourceSwitchesResetAndCancelOldCollectors() = runTest {
        val scopes = MutableStateFlow<String?>("a")
        val cancelled = mutableSetOf<String>()
        val snapshots = mutableListOf<PersonalListeningSnapshot>()
        backgroundScope.launch {
            personalListeningSnapshots(scopes, { owner(it) }, { it == scopes.value },
                { flowOf(listOf(event(it.ownerKey))) }, { captured ->
                    flow {
                        try {
                            emit(ListeningLikes(listOf(track(captured)), setOf(track(captured).ref)))
                            awaitCancellation()
                        } finally { cancelled += captured }
                    }
                }).collect { snapshots += it }
        }
        runCurrent()
        assertEquals("a", snapshots.last().owner?.ownerKey)
        val switchIndex = snapshots.size
        scopes.value = "b"
        runCurrent()
        assertTrue("a" in cancelled)
        assertNull(snapshots[switchIndex].owner)
        assertTrue(snapshots[switchIndex].recentEvents.isEmpty())
        assertEquals("b", snapshots.last().recentEvents.single().track.ref.trackId)
        assertTrue(snapshots.drop(switchIndex).none { snapshot -> snapshot.owner?.ownerKey == "a" })
        scopes.value = null
        runCurrent()
        assertTrue("b" in cancelled)
        assertNull(snapshots.last().owner)
        assertTrue(snapshots.last().likedRefs.isEmpty())
        assertTrue(snapshots.last().recentEvents.isEmpty())
    }

    @Test fun lateOwnerResolutionCannotPublishAfterTheScopeWasReplaced() = runTest {
        val scopes = MutableStateFlow<String?>("a")
        val oldAccount = CompletableDeferred<ListeningOwner?>()
        val snapshots = mutableListOf<PersonalListeningSnapshot>()
        backgroundScope.launch {
            personalListeningSnapshots(scopes, { if (it == "a") oldAccount.await() else owner(it) },
                { it == scopes.value }, { flowOf(listOf(event(it.ownerKey))) }, { flowOf(ListeningLikes()) })
                .collect { snapshots += it }
        }
        runCurrent()
        scopes.value = "b"
        runCurrent()
        oldAccount.complete(owner("a"))
        runCurrent()
        assertEquals("b", snapshots.last().owner?.ownerKey)
        assertTrue(snapshots.none { it.owner?.ownerKey == "a" })
    }

    @Test fun validationRejectsAStaleEmissionBeforeItsScopeNotificationArrives() = runTest {
        val events = MutableStateFlow(listOf(event("first")))
        var current = true
        val snapshots = mutableListOf<PersonalListeningSnapshot>()
        backgroundScope.launch {
            personalListeningSnapshots(flowOf("a"), { owner(it) }, { current }, { events },
                { flowOf(ListeningLikes()) }).collect { snapshots += it }
        }
        runCurrent()
        assertEquals("a", snapshots.last().owner?.ownerKey)
        current = false
        events.value = listOf(event("late"))
        runCurrent()
        assertNull(snapshots.last().owner)
        assertTrue(snapshots.last().recentEvents.isEmpty())
    }

    @Test fun aTransientAccountFailureCanRecoverWithoutChangingTheAccountOrSource() = runTest {
        var attempts = 0
        val snapshots = mutableListOf<PersonalListeningSnapshot>()
        backgroundScope.launch {
            personalListeningSnapshots(flowOf("a"), {
                attempts++
                if (attempts == 1) null else owner(it)
            }, { true }, { flowOf(listOf(event("restored"))) }, { flowOf(ListeningLikes()) })
                .collect { snapshots += it }
        }
        runCurrent()
        assertNull(snapshots.last().owner)
        advanceTimeBy(OWNER_RETRY_DELAY_MS)
        runCurrent()
        assertEquals(2, attempts)
        assertEquals("a", snapshots.last().owner?.ownerKey)
        assertEquals("restored", snapshots.last().recentEvents.single().track.ref.trackId)
    }

    @Test fun snapshotsDefensivelyFreezeProvidersMutableMetadataAndCollections() {
        val artists = mutableListOf(SourceArtist("Original"))
        val original = track("one").copy(artists = artists)
        val events = mutableListOf(ListeningEvent(original, 10, 100))
        val liked = mutableListOf(original)
        val refs = mutableSetOf(original.ref)
        val snapshot = PersonalListeningSnapshot(owner("a"), events, liked, refs)
        artists.clear()
        events.clear()
        liked.clear()
        refs.clear()
        assertEquals("Original", snapshot.recentEvents.single().track.artists.single().name)
        assertEquals("Original", snapshot.likedTracks.single().artists.single().name)
        assertEquals(setOf(original.ref), snapshot.likedRefs)
        assertThrows(UnsupportedOperationException::class.java) {
            (snapshot.recentEvents as MutableList<ListeningEvent>).clear()
        }
        assertThrows(UnsupportedOperationException::class.java) {
            (snapshot.likedTracks.single().artists as MutableList<SourceArtist>).clear()
        }
    }

    private fun owner(key: String) = ListeningOwner("demo", ProviderInstanceId("demo:default"), "1", key, key)
    private fun track(id: String) = Track(TrackRef("demo", id), id, listOf(SourceArtist("Artist")))
    private fun event(id: String) = ListeningEvent(track(id), 100L, 20_000L)
}
