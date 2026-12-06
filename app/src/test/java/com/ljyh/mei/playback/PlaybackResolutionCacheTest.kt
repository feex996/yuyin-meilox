package com.ljyh.mei.playback

import com.ljyh.mei.source.api.*
import com.ljyh.mei.source.core.PlaybackResolver
import com.ljyh.mei.source.core.ProviderRegistry
import com.ljyh.mei.source.core.SourceSettings
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class PlaybackResolutionCacheTest {
    private val settings = SourceSettings(
        autoFallbackEnabled = true,
        preferOriginalProvider = true,
        fallbackOrder = listOf("original", "a", "b"),
        manualMatches = mapOf("origin|a" to "a:first"),
        allowAlternateVersions = true,
    )
    private val nowMs = 1_000L
    private val key = "origin|exhigh"

    private fun context(settings: SourceSettings = this.settings) = PlaybackResolutionCacheContext(
        stateVersion = 1,
        registryRevision = 2,
        providerGeneration = "original:1:READY,a:1:READY,b:1:READY",
        policy = settings.playbackResolutionPolicy(),
    )

    private fun PlaybackResolutionCache<String>.save(
        source: String,
        expected: PlaybackResolutionCacheContext = context(),
        current: PlaybackResolutionCacheContext = expected,
        key: String = this@PlaybackResolutionCacheTest.key,
        expiresAtMs: Long = nowMs + 10_000,
    ) = store(key, source, expiresAtMs, expected, current, nowMs)

    @Test fun unchangedPolicyReusesAResolvedFallbackUntilExpiry() {
        val cache = PlaybackResolutionCache<String>()
        cache.save("fallback-a")
        assertEquals("fallback-a", cache.get(key, context(), nowMs))
        assertEquals("fallback-a", cache.get(key, context(), nowMs + 9_999))
        assertNull(cache.get(key, context(), nowMs + 10_000))
    }

    @Test fun everyPlaybackPolicyChangeMissesThePreviousResolution() {
        val changes = listOf(
            settings.copy(autoFallbackEnabled = false),
            settings.copy(preferOriginalProvider = false),
            settings.copy(fallbackOrder = listOf("b", "a", "original")),
            settings.copy(disabledTrackFallbacks = setOf("origin")),
            settings.copy(manualMatches = mapOf("origin|a" to "a:replacement")),
            settings.copy(allowAlternateVersions = false),
        )
        changes.forEach { changed ->
            val cache = PlaybackResolutionCache<String>()
            cache.save("fallback-a")
            assertNull("Old fallback survived policy $changed", cache.get(key, context(changed), nowMs))
            cache.save("current-source", context(changed))
            assertEquals("current-source", cache.get(key, context(changed), nowMs))
        }
    }

    @Test fun changingBrowseOrSearchSourcesKeepsThePlaybackCache() {
        val cache = PlaybackResolutionCache<String>()
        cache.save("fallback-a")
        val browsing = settings.copy(preferredBrowseProvider = "b", preferredSearchProvider = "a")
        assertEquals("fallback-a", cache.get(key, context(browsing), nowMs))
    }

    @Test fun policySnapshotsDoNotFollowMutableCallerCollections() {
        val order = mutableListOf("a", "b")
        val disabled = mutableSetOf("other-track")
        val matches = mutableMapOf("origin|a" to "a:first")
        val input = settings.copy(fallbackOrder = order, disabledTrackFallbacks = disabled, manualMatches = matches)
        val captured = context(input)
        val cache = PlaybackResolutionCache<String>()
        cache.save("fallback-a", captured)

        order.reverse()
        disabled += "origin"
        matches["origin|a"] = "a:replacement"

        assertEquals(listOf("a", "b"), captured.policy.fallbackOrder)
        assertEquals(setOf("other-track"), captured.policy.disabledTrackFallbacks)
        assertEquals(mapOf("origin|a" to "a:first"), captured.policy.manualMatches)
        assertNull(cache.get(key, context(input), nowMs))
    }

    @Test fun changedProviderRevisionInvalidatesSameVersionReplacement() {
        val cache = PlaybackResolutionCache<String>()
        val replaced = context().copy(registryRevision = context().registryRevision + 1)
        cache.save("old-provider")
        assertNull(cache.get(key, replaced, nowMs))
        assertThrows(IOException::class.java) { cache.save("late-old-provider", context(), replaced) }
        assertNull(cache.get(key, replaced, nowMs))
    }

    @Test fun changedStateOrProviderStatusInvalidatesTheCache() {
        val changes = listOf(
            context().copy(stateVersion = context().stateVersion + 1),
            context().copy(providerGeneration = "original:1:READY,a:1:DISABLED,b:1:READY"),
        )
        changes.forEach { changed ->
            val cache = PlaybackResolutionCache<String>()
            cache.save("old-source")
            assertNull(cache.get(key, changed, nowMs))
            assertThrows(IOException::class.java) { cache.save("late-old-source", context(), changed) }
        }
    }

    @Test fun obsoleteInFlightPolicyCannotOverwriteOrPublishANewerResolution() {
        val cache = PlaybackResolutionCache<String>()
        val disabled = context(settings.copy(autoFallbackEnabled = false, allowAlternateVersions = false))
        cache.save("original-source", disabled)
        var published: String? = null

        assertThrows(IOException::class.java) {
            published = cache.save("late-alternate-recording", context(), disabled)
        }

        assertNull(published)
        assertEquals("original-source", cache.get(key, disabled, nowMs))
    }

    private class AccountPlaybackProvider(
        override val id: String,
        private val unavailable: Boolean = false,
    ) : MusicProvider, CatalogCapability, PlaybackCapability, AccountRevisionCapability {
        override val displayName = id
        override val capabilities = setOf(SourceCapability.SEARCH, SourceCapability.TRACK, SourceCapability.PLAYBACK)
        override val accountRevision = MutableStateFlow<String?>("$id:account-A")
        val track = Track(TrackRef(id, "recording"), "Song", listOf(SourceArtist("Artist")), SourceAlbum("Album"), 200_000)
        var calls = 0
        var beforeReturn: suspend () -> Unit = {}

        override suspend fun search(query: String, page: PageRequest) = SourcePage(listOf(track))
        override suspend fun getTrack(ref: TrackRef) = track.takeIf { it.ref == ref }
        override suspend fun resolve(ref: TrackRef, requestedQuality: String): AudioResource {
            calls++
            if (unavailable) throw SourceException(SourceErrorCode.UNAVAILABLE)
            val account = accountRevision.value
            beforeReturn()
            return AudioResource("https://audio.example/$id/$account", "standard", contentId = "$id:$account")
        }
    }

    private suspend fun accountContext(registry: ProviderRegistry, origin: TrackRef, settings: SourceSettings): PlaybackResolutionCacheContext {
        val accounts = snapshotPlaybackResolutionAccounts(registry, origin, settings)
        return PlaybackResolutionCacheContext(
            stateVersion = 1,
            registryRevision = registry.revision.value,
            providerGeneration = registry.providers.value.joinToString { "${it.instanceId.value}:${it.version}:${it.status}" },
            policy = settings.playbackResolutionPolicy(),
            accountRevisions = accounts,
        )
    }

    @Test fun switchingOnlyTheFallbackAccountRefreshesTheActualResolvedResource() = runBlocking {
        withTimeout(5_000) {
            val origin = AccountPlaybackProvider("original", unavailable = true)
            val fallback = AccountPlaybackProvider("qqmusic")
            val registry = ProviderRegistry(listOf(origin, fallback))
            val sourceSettings = SourceSettings(autoFallbackEnabled = true, fallbackOrder = listOf(fallback.instanceId.value))
            val resolver = PlaybackResolver(registry, { sourceSettings })
            val cache = PlaybackResolutionCache<PlaybackResolution>()
            val initial = accountContext(registry, origin.track.ref, sourceSettings)
            val resourceA = resolver.resolve(origin.track, "standard", originalResolver = { origin.resolve(origin.track.ref, "standard") })
            cache.store(key, resourceA, nowMs + 10_000, initial, initial, nowMs)

            // This is the production login/logout signal: neither origin nor registry changes.
            fallback.accountRevision.value = "qqmusic:account-B"
            val changed = accountContext(registry, origin.track.ref, sourceSettings)
            assertEquals(initial.stateVersion, changed.stateVersion)
            assertEquals(initial.registryRevision, changed.registryRevision)
            assertEquals(initial.providerGeneration, changed.providerGeneration)
            assertEquals(initial.accountRevisions[origin.instanceId.value], changed.accountRevisions[origin.instanceId.value])
            assertNull(cache.get(key, changed, nowMs))

            val resourceB = resolver.resolve(origin.track, "standard", originalResolver = { origin.resolve(origin.track.ref, "standard") })
            cache.store(key, resourceB, nowMs + 10_000, changed, changed, nowMs)
            assertEquals("qqmusic", resourceA.actualAudioProviderId)
            assertEquals("qqmusic:qqmusic:account-A", resourceA.resource.contentId)
            assertEquals("qqmusic:qqmusic:account-B", cache.get(key, changed, nowMs)?.resource?.contentId)
            assertEquals(2, fallback.calls)
        }
    }

    @Test fun switchingTheFallbackAccountRejectsItsLateInFlightResource() = runBlocking {
        withTimeout(5_000) {
            val origin = AccountPlaybackProvider("original", unavailable = true)
            val fallback = AccountPlaybackProvider("qqmusic")
            val registry = ProviderRegistry(listOf(origin, fallback))
            val sourceSettings = SourceSettings(autoFallbackEnabled = true, fallbackOrder = listOf(fallback.instanceId.value))
            val resolver = PlaybackResolver(registry, { sourceSettings })
            val cache = PlaybackResolutionCache<PlaybackResolution>()
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            fallback.beforeReturn = { entered.complete(Unit); release.await() }
            var published: PlaybackResolution? = null
            val pending = async {
                runCatching {
                    val expected = accountContext(registry, origin.track.ref, sourceSettings)
                    val resource = resolver.resolve(origin.track, "standard", originalResolver = { origin.resolve(origin.track.ref, "standard") })
                    val current = accountContext(registry, origin.track.ref, sourceSettings)
                    published = cache.store(key, resource, nowMs + 10_000, expected, current, nowMs)
                }
            }
            entered.await()
            fallback.accountRevision.value = "qqmusic:account-B"
            release.complete(Unit)

            assertEquals(IOException::class.java, pending.await().exceptionOrNull()?.javaClass)
            assertNull(published)
            assertNull(cache.get(key, accountContext(registry, origin.track.ref, sourceSettings), nowMs))
        }
    }

    @Test fun anAccountOutsideTheAllowedFallbacksDoesNotInvalidatePlayback() = runBlocking {
        val origin = AccountPlaybackProvider("original")
        val fallback = AccountPlaybackProvider("qqmusic")
        val registry = ProviderRegistry(listOf(origin, fallback))
        val sourceSettings = SourceSettings(autoFallbackEnabled = true, fallbackOrder = listOf(fallback.instanceId.value))
        val disabledPolicies = listOf(
            sourceSettings.copy(autoFallbackEnabled = false),
            sourceSettings.copy(disabledTrackFallbacks = setOf(TrackRefCodec.encode(origin.track.ref))),
        )
        disabledPolicies.forEach { disabled ->
            val initial = accountContext(registry, origin.track.ref, disabled)
            fallback.accountRevision.value = "qqmusic:${fallback.accountRevision.value}:changed"
            assertEquals(initial, accountContext(registry, origin.track.ref, disabled))
            assertEquals(setOf(origin.instanceId.value), initial.accountRevisions.keys)
        }
    }

    @Test fun aRejectedResourceIsRemovedEvenWhenPolicyIsUnchanged() {
        val cache = PlaybackResolutionCache<String>()
        cache.save("decoder-rejected")
        assertNull(cache.get(key, context(), nowMs) { it != "decoder-rejected" })
        assertNull(cache.get(key, context(), nowMs))
    }

    @Test fun aShortLivedSourceCanBePublishedWithoutRetainingIt() {
        val cache = PlaybackResolutionCache<String>()
        cache.save("previous-source")
        assertEquals("fresh-source", cache.save("fresh-source", expiresAtMs = nowMs))
        assertNull(cache.get(key, context(), nowMs))
        assertThrows(IOException::class.java) {
            cache.save("obsolete-source", context(), context(settings.copy(allowAlternateVersions = false)), expiresAtMs = nowMs)
        }
    }

    @Test fun capacityEvictsTheEarliestExpiryAndInvalidationPreservesOtherSongs() {
        val cache = PlaybackResolutionCache<String>(maximumEntries = 2)
        cache.save("song-one", key = "1|exhigh", expiresAtMs = nowMs + 30)
        cache.save("song-two", key = "2|exhigh", expiresAtMs = nowMs + 10)
        cache.save("song-ten", key = "10|exhigh", expiresAtMs = nowMs + 20)
        assertNull(cache.get("2|exhigh", context(), nowMs))
        assertEquals("song-one", cache.get("1|exhigh", context(), nowMs))
        assertEquals("song-ten", cache.get("10|exhigh", context(), nowMs))

        cache.invalidate("1|")
        assertNull(cache.get("1|exhigh", context(), nowMs))
        assertEquals("song-ten", cache.get("10|exhigh", context(), nowMs))
        cache.clear()
        assertNull(cache.get("10|exhigh", context(), nowMs))
    }
}
