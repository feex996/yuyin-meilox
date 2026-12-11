package com.ljyh.mei.source.core

import com.ljyh.mei.source.api.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

fun audioResourceIdentity(instanceId: ProviderInstanceId, ref: TrackRef, resource: AudioResource): String {
    val fields = listOf(instanceId.value, ref.providerId, ref.trackId, resource.quality, resource.contentId ?: resource.uri, resource.contentLength?.toString().orEmpty())
    val encoded = fields.joinToString("") { "${it.length}:$it" }
    return MessageDigest.getInstance("SHA-256").digest(encoded.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
fun audioResourceIdentity(resolution: PlaybackResolution): String = audioResourceIdentity(resolution.instanceId, resolution.resolvedTrackRef, resolution.resource)

data class PendingSourceMatch(val origin: TrackRef, val instanceId: ProviderInstanceId, val candidates: List<MatchCandidate>, val originTitle: String = "")
class PlaybackResolutionException(
    val attempts: List<ResolutionAttempt>,
    cause: SourceException? = null,
) : SourceException(attempts.lastOrNull()?.error ?: SourceErrorCode.UNAVAILABLE,
    outcomeUnknown = cause?.outcomeUnknown ?: false) {
    init { if (cause != null) initCause(cause) }
}

@Singleton
class PlaybackResolver(
    private val registry: ProviderRegistry,
    private val settingsProvider: suspend () -> SourceSettings,
    private val attemptTimeoutMs: Long = 8_000,
    private val hedgeDelayMs: Long = 2_500,
) {
    private companion object {
        /**
         * 插件内部自带多段回退链的源，单源超时放宽。
         * QQ 音乐 0.3.5 未登录时在插件内走「歌曲详情 → JOOX 搜索 → 直链」三段请求（跨境每段 0.3~3 秒），同样放宽。
         * 网易云播放请求每段限时 4 秒，给现代接口到 legacy 接口的回退链共 12 秒尝试预算。
         */
        val LONG_CHAIN_PROVIDERS = setOf("xyz.gdstudio.music", "qqmusic", "netease")
        const val LONG_CHAIN_TIMEOUT_MS = 12_000L
        /**
         * 余音：一次解析（原始源 + 全部回退源 + 替代版本）的总预算。单源超时 8~12 秒、错峰 2.5 秒，
         * 正常最坏约 17 秒；再长就直接报「暂无可用音源」让播放器跳下一首，不再无限转圈。
         */
        const val TOTAL_BUDGET_MS = 20_000L
    }

    @Inject constructor(registry: ProviderRegistry, preferences: SourcePreferences) : this(registry, { preferences.snapshot() })

    private val matcher = TrackMatcher()
    private val gates = Array(64) { Mutex() }
    private val stateVersion = AtomicLong()
    private val publicationLock = Any()
    private val concurrency = Semaphore(3)
    private data class Mapping(val expires: Long, val track: Track?)
    private data class CachedResolution(val expires: Long, val resolution: PlaybackResolution)
    private val mappings = ConcurrentHashMap<String, Mapping>()
    private val resolved = ConcurrentHashMap<String, CachedResolution>()
    private val mutablePending = MutableStateFlow<PendingSourceMatch?>(null)
    val pendingMatch: StateFlow<PendingSourceMatch?> = mutablePending
    private val mutableLastResolution = MutableStateFlow<PlaybackResolution?>(null)
    val lastResolution: StateFlow<PlaybackResolution?> = mutableLastResolution
    private val mutableAttempts = MutableStateFlow<List<ResolutionAttempt>>(emptyList())
    val lastAttempts: StateFlow<List<ResolutionAttempt>> = mutableAttempts

    fun invalidate() = synchronized(publicationLock) {
        stateVersion.incrementAndGet()
        mappings.clear()
        resolved.clear()
        mutablePending.value = null
        mutableLastResolution.value = null
        mutableAttempts.value = emptyList()
    }
    fun dismissPendingMatch() { mutablePending.value = null }

    suspend fun resolve(
        track: Track,
        quality: String,
        excludedResources: Set<String> = emptySet(),
        allowAlternateVersion: Boolean = true,
        originalResolver: (suspend () -> AudioResource)? = null,
    ): PlaybackResolution {
        registry.awaitInitialized()
        val version = stateVersion.get()
        val settings = settingsProvider().let { if (allowAlternateVersion) it else it.copy(allowAlternateVersions = false) }
        val generation = registry.providers.value.joinToString { "${it.instanceId.value}:${it.version}:${it.status}" }
        val requestKey = listOf(version.toString(), TrackRefCodec.encode(track.ref), quality, settings.toString(), generation, excludedResources.sorted().joinToString()).joinToString("|")
        val key = MessageDigest.getInstance("SHA-256").digest(requestKey.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        return gates[key.take(2).toInt(16) % gates.size].withLock {
            ensureCurrent(version)
            if (originalResolver == null) resolved[key]?.takeIf { it.expires > System.currentTimeMillis() }?.resolution?.let { return@withLock it }
            val resolution = try { concurrency.withPermit { perform(track, quality, settings, excludedResources, originalResolver, version) } }
                catch (error: PlaybackResolutionException) {
                    synchronized(publicationLock) { ensureCurrent(version); mutableAttempts.value = error.attempts }
                    throw error
                }
            currentCoroutineContext().ensureActive()
            synchronized(publicationLock) {
                ensureCurrent(version)
                val expires = minOf(System.currentTimeMillis() + 2_000, resolution.resource.expiresAtMs ?: Long.MAX_VALUE)
                resolved[key] = CachedResolution(expires, resolution)
                if (resolved.size > 128) resolved.entries.sortedBy { it.value.expires }.take(resolved.size - 128).forEach { resolved.remove(it.key, it.value) }
                mutableLastResolution.value = resolution
                mutableAttempts.value = resolution.attempts
            }
            resolution
        }
    }

    /** 余音：单个音源一次尝试的结果（并行竞速用）。 */
    private sealed class AttemptOutcome {
        class Success(val resolution: PlaybackResolution) : AttemptOutcome()
        class Failure(val failure: SourceException, val originalUnavailable: Boolean) : AttemptOutcome()
        class Abort(val error: Throwable) : AttemptOutcome()
        /** 错峰计时到点：第 [launchedAt] 个源发出后还没结果。 */
        class Hedge(val launchedAt: Int) : AttemptOutcome()
    }

    /**
     * 余音：单源超时。原来每个源 12 秒、串行排队，原始源（网易云）+ GD + QQ + 替代版本最坏要等 40~60 秒才报错。
     * 现在普通源 8 秒；GD、QQ、网易云插件内部含多段请求或接口回退，单源总尝试给 12 秒。
     */
    private fun timeoutFor(provider: MusicProvider): Long =
        if (provider.id in LONG_CHAIN_PROVIDERS) maxOf(attemptTimeoutMs, LONG_CHAIN_TIMEOUT_MS) else attemptTimeoutMs

    private suspend fun perform(track: Track, quality: String, settings: SourceSettings, excluded: Set<String>, originalResolver: (suspend () -> AudioResource)?, version: Long): PlaybackResolution {
        val attempts = java.util.Collections.synchronizedList(mutableListOf<ResolutionAttempt>())
        var lastFailure: SourceException? = null
        val original = registry.provider(track.ref.providerId)
        val mayFallback = settings.autoFallbackEnabled && TrackRefCodec.encode(track.ref) !in settings.disabledTrackFallbacks
        val fallbacks = if (mayFallback) settings.fallbackOrder.distinct().mapNotNull { registry.instance(ProviderInstanceId(it)) }
            .filter { it.status == SourceStatus.READY && it is PlaybackCapability && SourceCapability.PLAYBACK in it.capabilities && it.instanceId != original?.instanceId } else emptyList()
        val providers = if (settings.preferOriginalProvider) listOfNotNull(original) + fallbacks else fallbacks + listOfNotNull(original)
        val originalProviders = providers.distinctBy { it.instanceId }
        val alternateProviders = originalProviders.filter {
            settings.allowAlternateVersions && TrackRefCodec.encode(track.ref) !in settings.disabledTrackFallbacks &&
                it is CatalogCapability && it is PlaybackCapability && it.status == SourceStatus.READY &&
                SourceCapability.SEARCH in it.capabilities
        }
        var originalUnavailable = false
        if (original == null) attempts += ResolutionAttempt(ProviderInstanceId(track.ref.providerId), track.ref, SourceErrorCode.MISSING_PROVIDER)

        suspend fun attempt(provider: MusicProvider, alternate: Boolean): AttemptOutcome {
            ensureCurrent(version)
            var candidate: Track? = null
            return try {
                withTimeout(timeoutFor(provider)) {
                    val manualKey = TrackRefCodec.encode(track.ref) + "|" + provider.id
                    val needsMetadata = track.title.isBlank() || track.durationMs <= 0 || track.artists.isEmpty()
                    var originMetadataFailure: SourceException? = null
                    val matchOrigin = if (needsMetadata && (alternate || provider !== original && manualKey !in settings.manualMatches)) {
                        (original as? CatalogCapability)?.let { catalog ->
                            bestEffortTrackMetadata(catalog, track.ref) { originMetadataFailure = it }
                        } ?: track
                    } else track
                    candidate = when {
                        alternate -> matchAlternate(matchOrigin, provider as CatalogCapability, provider.id)
                        provider === original -> track
                        else -> match(matchOrigin, provider, settings, version, originMetadataFailure)
                    }
                    val target = candidate ?: throw (originMetadataFailure ?: SourceException(SourceErrorCode.NOT_FOUND))
                    if (target.ref.providerId != provider.id) throw SourceException(SourceErrorCode.INVALID_RESPONSE)
                    val resource = if (!alternate && provider === original && originalResolver != null) originalResolver()
                    else (provider as? PlaybackCapability ?: throw SourceException(SourceErrorCode.UNSUPPORTED)).resolve(target.ref, quality)
                    validateResource(provider, resource)
                    if (audioResourceIdentity(provider.instanceId, target.ref, resource) in excluded) throw SourceException(SourceErrorCode.UNAVAILABLE)
                    ensureCurrent(version)
                    attempts += ResolutionAttempt(provider.instanceId, target.ref)
                    // An opted-in alternate recording must not become an offline hit for the
                    // original recording after the setting is turned off.
                    val resolvedResource = if (alternate) resource.copy(cachePolicy = CachePolicy.NO_STORE) else resource
                    AttemptOutcome.Success(PlaybackResolution(track.ref, target.ref, provider.id, provider.instanceId, resolvedResource,
                        synchronized(attempts) { attempts.toList() }, alternateVersion = alternate))
                }
            } catch (_: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                ensureCurrent(version)
                val failure = SourceException(SourceErrorCode.TIMEOUT)
                attempts += ResolutionAttempt(provider.instanceId, candidate?.ref, SourceErrorCode.TIMEOUT)
                logResolutionFailure(provider, candidate?.ref ?: track.ref, quality, failure)
                AttemptOutcome.Failure(failure, originalUnavailable = false)
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                ensureCurrent(version)
                val failure = error as? SourceException ?: SourceException(SourceErrorCode.NETWORK)
                attempts += ResolutionAttempt(provider.instanceId, candidate?.ref, failure.code)
                logResolutionFailure(provider, candidate?.ref ?: track.ref, quality, failure)
                if (failure is SourceRuntimeUnavailableException || failure.code == SourceErrorCode.CANCELLED) AttemptOutcome.Abort(failure)
                else AttemptOutcome.Failure(failure, originalUnavailable = !alternate && provider === original &&
                    (failure.code == SourceErrorCode.UNAVAILABLE || failure.code == SourceErrorCode.NOT_FOUND))
            }
        }

        /**
         * 余音：错峰并行竞速。按回退顺序先请求第一个源；它 [hedgeDelayMs] 内没出结果（跨境网络慢、源卡住）
         * 就同时请求下一个，失败则立刻请求下一个；谁先拿到可播直链就用谁，其余取消。
         * 顺序不变（原始源/默认源永远第一个发出），网络正常时和原来一样只请求原始源。
         */
        suspend fun race(entries: List<Pair<MusicProvider, Boolean>>): PlaybackResolution? {
            if (entries.isEmpty()) return null
            val parentContext = currentCoroutineContext()
            val raceJob = SupervisorJob()
            val raceScope = CoroutineScope(parentContext.minusKey(Job).minusKey(ContinuationInterceptor) + Dispatchers.IO + raceJob)
            val outcomes = Channel<AttemptOutcome>(Channel.UNLIMITED)
            var launched = 0
            var finished = 0
            fun launchNext() {
                val (provider, alternate) = entries[launched++]
                val launchedAt = launched
                raceScope.launch {
                    val outcome = try { attempt(provider, alternate) }
                    catch (cancelled: CancellationException) {
                        if (!isActive) return@launch
                        AttemptOutcome.Abort(cancelled)
                    } catch (error: Throwable) { AttemptOutcome.Abort(error) }
                    // 取消或运行时不可用会立即终止整轮竞速；同时撤掉尚未到期的对冲计时，
                    // 避免慢调度下下一个源在对冲窗口里被抢先启动。
                    if (outcome is AttemptOutcome.Abort) raceJob.cancel()
                    outcomes.trySend(outcome)
                }
                if (launched < entries.size) raceScope.launch {
                    delay(hedgeDelayMs)
                    outcomes.trySend(AttemptOutcome.Hedge(launchedAt))
                }
            }
            try {
                launchNext()
                while (finished < launched) {
                    val outcome = outcomes.receive()
                    if (outcome is AttemptOutcome.Hedge) {
                        if (outcome.launchedAt == launched && launched < entries.size) launchNext()
                        continue
                    }
                    finished++
                    when (outcome) {
                        is AttemptOutcome.Success -> return outcome.resolution
                        is AttemptOutcome.Abort -> {
                            val error = outcome.error
                            if (error is SourceRuntimeUnavailableException) throw PlaybackResolutionException(synchronized(attempts) { attempts.toList() }, error)
                            throw error
                        }
                        is AttemptOutcome.Failure -> {
                            lastFailure = outcome.failure
                            if (outcome.originalUnavailable) originalUnavailable = true
                            if (finished == launched && launched < entries.size) launchNext()
                        }
                        is AttemptOutcome.Hedge -> Unit
                    }
                }
                return null
            } finally {
                raceJob.cancel()
                outcomes.close()
            }
        }

        val deadline = System.currentTimeMillis() + TOTAL_BUDGET_MS
        suspend fun budgeted(entries: List<Pair<MusicProvider, Boolean>>): PlaybackResolution? {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) return null
            return withTimeoutOrNull(left) { race(entries) }.also { if (it == null && System.currentTimeMillis() >= deadline && lastFailure == null) lastFailure = SourceException(SourceErrorCode.TIMEOUT) }
        }
        budgeted(originalProviders.map { it to false })?.let { return it }
        if (originalUnavailable) budgeted(alternateProviders.map { it to true })?.let { return it }
        throw PlaybackResolutionException(synchronized(attempts) { attempts.toList() }, lastFailure)
    }

    private suspend fun matchAlternate(origin: Track, catalog: CatalogCapability, providerId: String): Track? {
        val title = matcher.alternateTitle(origin.title)
        val artists = origin.artists.joinToString(" ") { it.name }.trim()
        if (title.isBlank() || artists.isEmpty()) return null
        val candidates = catalog.search("$title $artists", PageRequest(limit = 20)).items
        return matcher.alternate(origin, candidates.filter { it.ref.providerId == providerId })
    }

    private fun logResolutionFailure(provider: MusicProvider, ref: TrackRef, quality: String, error: SourceException) {
        Timber.tag("PlaybackResolver").w(
            "Playback resolution failed provider=%s instance=%s track=%s quality=%s code=%s exceptionType=%s",
            provider.id, provider.instanceId.value, TrackRefCodec.encode(ref).take(512), quality, error.code,
            error.javaClass.simpleName,
        )
    }

    private suspend fun match(
        origin: Track,
        provider: MusicProvider,
        settings: SourceSettings,
        version: Long,
        originMetadataFailure: SourceException? = null,
    ): Track? {
        val catalog = provider as? CatalogCapability ?: throw SourceException(SourceErrorCode.UNSUPPORTED)
        val manualKey = TrackRefCodec.encode(origin.ref) + "|" + provider.id
        settings.manualMatches[manualKey]?.let { encoded ->
            TrackRefCodec.decode(encoded)?.takeIf { it.providerId == provider.id }?.let { target ->
                return catalog.getTrack(target)?.also { if (it.ref != target) throw SourceException(SourceErrorCode.INVALID_RESPONSE) }
            }
        }
        val key = listOf(version.toString(), TrackRefCodec.encode(origin.ref), origin.title, origin.artists.toString(), origin.album.toString(), origin.durationMs.toString(), origin.isrc.orEmpty(), origin.version.orEmpty(), origin.explicit.toString(), provider.instanceId.value, provider.version)
            .joinToString("") { "${it.length}:$it" }
        val now = System.currentTimeMillis()
        mappings[key]?.takeIf { it.expires > now }?.let { return it.track }
        val candidates = catalog.search(origin.title + " " + origin.artists.joinToString(" ") { it.name }, PageRequest(limit = 20)).items
            .filter { it.ref.providerId == provider.id }.distinctBy { it.ref }.toMutableList()
        var ranked = matcher.rank(origin, candidates)
        var match = matcher.automatic(ranked)?.track
        if (match == null) {
            val metadataFailures = mutableListOf<SourceException>().apply { originMetadataFailure?.let(::add) }
            val incomplete = candidates.withIndex().filter { matcher.needsMatchMetadata(origin, it.value) }.take(3)
            for ((index, summary) in incomplete) {
                // Bounded optional reads must stop once resolution state moved on.
                ensureCurrent(version)
                bestEffortTrackMetadata(catalog, summary.ref, metadataFailures::add)?.let { candidates[index] = it }
                ranked = matcher.rank(origin, candidates)
                match = matcher.automatic(ranked)?.track
                // Just as with complete search rows above, a strict match needs no more optional reads.
                if (match != null) break
            }
            if (match == null) {
                // Optional evidence may fail without discarding other candidates, but a blocked
                // lookup is not evidence that the recording is missing (and must not cache a miss).
                metadataFailures.minByOrNull { failure -> when (failure.code) {
                    SourceErrorCode.VERIFICATION_REQUIRED -> 0
                    SourceErrorCode.NETWORK, SourceErrorCode.TIMEOUT -> 1
                    SourceErrorCode.AUTH_REQUIRED, SourceErrorCode.AUTH_EXPIRED -> 2
                    else -> 3
                } }?.let { throw it }
            }
        }
        synchronized(publicationLock) {
            ensureCurrent(version)
            if (match == null && ranked.isNotEmpty()) mutablePending.value = PendingSourceMatch(origin.ref, provider.instanceId, ranked.take(5), origin.title)
            mappings[key] = Mapping(now + if (match == null) 120_000 else 3_600_000, match)
            if (mappings.size > 256) mappings.entries.sortedBy { it.value.expires }.take(mappings.size - 256).forEach { mappings.remove(it.key, it.value) }
        }
        return match
    }

    /** Metadata reads are optional evidence, never a reason to discard a different complete candidate. */
    private suspend fun bestEffortTrackMetadata(
        catalog: CatalogCapability,
        ref: TrackRef,
        onFailure: (SourceException) -> Unit = {},
    ): Track? = try {
        val detail = catalog.getTrack(ref)
        currentCoroutineContext().ensureActive()
        detail?.takeIf { it.ref == ref }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: SourceRuntimeUnavailableException) {
        throw error
    } catch (error: Exception) {
        currentCoroutineContext().ensureActive()
        if (error is SourceException && error.code == SourceErrorCode.CANCELLED) throw error
        onFailure(error as? SourceException ?: SourceException(SourceErrorCode.NETWORK))
        null
    }

    private fun ensureCurrent(version: Long) {
        if (stateVersion.get() != version) throw CancellationException("Source resolution state changed")
    }

    private fun validateResource(provider: MusicProvider, resource: AudioResource) {
        val uri = runCatching { URI(resource.uri) }.getOrNull() ?: throw SourceException(SourceErrorCode.INVALID_RESPONSE)
        val mediated = provider is ResourceValidationCapability && provider.acceptsResource(resource)
        val allowed = if (provider.isBuiltIn) setOf("https", "http", "file", "content") else setOf("https")
        if ((!mediated && uri.scheme !in allowed) || resource.quality.isBlank() ||
            resource.expiresAtMs?.let { it <= System.currentTimeMillis() } == true ||
            resource.contentLength?.let { it <= 0 } == true ||
            resource.headers.any { (key, value) -> key.contains('\n') || key.contains('\r') || value.contains('\n') || value.contains('\r') }
        ) throw SourceException(SourceErrorCode.INVALID_RESPONSE)
    }
}
