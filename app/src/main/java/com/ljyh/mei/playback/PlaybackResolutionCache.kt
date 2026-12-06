package com.ljyh.mei.playback

import com.ljyh.mei.source.api.AccountRevisionCapability
import com.ljyh.mei.source.api.PlaybackCapability
import com.ljyh.mei.source.api.ProviderInstanceId
import com.ljyh.mei.source.api.SourceCapability
import com.ljyh.mei.source.api.SourceStatus
import com.ljyh.mei.source.api.TrackRef
import com.ljyh.mei.source.api.TrackRefCodec
import com.ljyh.mei.source.core.ProviderRegistry
import com.ljyh.mei.source.core.SourceSettings
import java.io.IOException
import kotlinx.coroutines.flow.firstOrNull

/** Only playback decisions invalidate resolved audio; browsing preferences do not. */
internal data class PlaybackResolutionPolicy(
    val autoFallbackEnabled: Boolean,
    val preferOriginalProvider: Boolean,
    val fallbackOrder: List<String>,
    val disabledTrackFallbacks: Set<String>,
    val manualMatches: Map<String, String>,
    val allowAlternateVersions: Boolean,
)

internal fun SourceSettings.playbackResolutionPolicy(): PlaybackResolutionPolicy = PlaybackResolutionPolicy(
    autoFallbackEnabled = autoFallbackEnabled,
    preferOriginalProvider = preferOriginalProvider,
    fallbackOrder = fallbackOrder.toList(),
    disabledTrackFallbacks = disabledTrackFallbacks.toSet(),
    manualMatches = manualMatches.toMap(),
    allowAlternateVersions = allowAlternateVersions,
)

/** Account changes need not publish a registry revision, especially on a fallback source. */
internal suspend fun snapshotPlaybackResolutionAccounts(
    registry: ProviderRegistry,
    origin: TrackRef,
    settings: SourceSettings,
): Map<String, String?> {
    val original = registry.provider(origin.providerId)
    val mayFallback = settings.autoFallbackEnabled && TrackRefCodec.encode(origin) !in settings.disabledTrackFallbacks
    val fallbacks = if (mayFallback) settings.fallbackOrder.distinct()
        .mapNotNull { registry.instance(ProviderInstanceId(it)) }
        .filter { it.status == SourceStatus.READY && it is PlaybackCapability && SourceCapability.PLAYBACK in it.capabilities }
        else emptyList()
    return (listOfNotNull(original) + fallbacks).distinctBy { it.instanceId }.associate { provider ->
        provider.instanceId.value to (provider as? AccountRevisionCapability)?.accountRevision?.firstOrNull()
    }
}

internal data class PlaybackResolutionCacheContext(
    val stateVersion: Long,
    val registryRevision: Long,
    val providerGeneration: String,
    val policy: PlaybackResolutionPolicy,
    val accountRevisions: Map<String, String?> = emptyMap(),
) {
    fun ensureCurrent(current: PlaybackResolutionCacheContext) {
        if (this != current) {
            // Media3 can retry the open under the new policy without consuming the old bytes.
            throw IOException("Playback source policy changed while resolving a source")
        }
    }
}

/** A bounded cache whose admission and reads share the same playback-policy validation. */
internal class PlaybackResolutionCache<T>(private val maximumEntries: Int = 256) {
    private data class Entry<T>(val expiresAtMs: Long, val context: PlaybackResolutionCacheContext, val source: T)
    private val entries = linkedMapOf<String, Entry<T>>()

    init { require(maximumEntries > 0) }

    @Synchronized
    fun get(
        key: String,
        context: PlaybackResolutionCacheContext,
        nowMs: Long = System.currentTimeMillis(),
        usable: (T) -> Boolean = { true },
    ): T? {
        val entry = entries[key] ?: return null
        if (entry.expiresAtMs <= nowMs || entry.context != context || !usable(entry.source)) {
            entries.remove(key)
            return null
        }
        return entry.source
    }

    /** Reject an obsolete in-flight result before either caching or publishing its source. */
    @Synchronized
    fun store(
        key: String,
        source: T,
        expiresAtMs: Long,
        expectedContext: PlaybackResolutionCacheContext,
        currentContext: PlaybackResolutionCacheContext,
        nowMs: Long = System.currentTimeMillis(),
    ): T {
        expectedContext.ensureCurrent(currentContext)
        if (expiresAtMs > nowMs) {
            entries[key] = Entry(expiresAtMs, expectedContext, source)
            if (entries.size > maximumEntries) {
                entries.entries.sortedBy { it.value.expiresAtMs }
                    .take(entries.size - maximumEntries)
                    .forEach { entries.remove(it.key) }
            }
        } else {
            entries.remove(key)
        }
        return source
    }

    @Synchronized
    fun invalidate(prefix: String) {
        entries.keys.removeAll { it.startsWith(prefix) }
    }

    @Synchronized
    fun clear() { entries.clear() }
}
