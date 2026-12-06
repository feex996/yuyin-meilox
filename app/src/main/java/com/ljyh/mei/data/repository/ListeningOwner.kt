package com.ljyh.mei.data.repository

import com.ljyh.mei.data.model.ListeningOwner
import com.ljyh.mei.source.api.AccountRevisionCapability
import com.ljyh.mei.source.api.MusicProvider
import com.ljyh.mei.source.api.SourceAccount
import com.ljyh.mei.source.api.SourceCapability
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow

/** Captured synchronously on the playback thread, before starting any persistence work. */
internal data class CapturedListeningProvider(
    val provider: MusicProvider,
    val version: String,
    val revision: String?,
)

internal fun capturePlaybackListeningProvider(provider: MusicProvider?): CapturedListeningProvider? {
    provider ?: return null
    val revision = if (provider is AccountRevisionCapability) {
        // Without an immediate revision we cannot prove which session was active at play start.
        val revisions = provider.accountRevision as? StateFlow<String?> ?: return null
        revisions.value
    } else {
        if (SourceCapability.ACCOUNT in provider.capabilities) return null
        null // A provider which declares no account capability has an explicit guest scope.
    }
    return CapturedListeningProvider(provider, provider.version, revision)
}

/** Length-prefixed components avoid ambiguous identities; neither raw account IDs nor cookies are saved. */
internal fun listeningOwnerKey(
    providerId: String,
    instanceId: String,
    accountId: String,
    namespace: String = "account",
): String {
    val digest = MessageDigest.getInstance("SHA-256")
    listOf("personal-listening-v1", namespace, providerId, instanceId, accountId).forEach { component ->
        val bytes = component.toByteArray(Charsets.UTF_8)
        digest.update(byteArrayOf((bytes.size ushr 24).toByte(), (bytes.size ushr 16).toByte(),
            (bytes.size ushr 8).toByte(), bytes.size.toByte()))
        digest.update(bytes)
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

internal suspend fun resolveListeningOwner(
    capture: CapturedListeningProvider,
    isCurrent: suspend (CapturedListeningProvider) -> Boolean,
    account: suspend (String) -> SourceAccount?,
): ListeningOwner? {
    if (!isCurrent(capture)) return null
    if (SourceCapability.ACCOUNT !in capture.provider.capabilities) {
        // Script providers implement AccountCapability even when the manifest does not declare it.
        return ListeningOwner(
            providerId = capture.provider.id,
            providerInstanceId = capture.provider.instanceId,
            providerVersion = capture.version,
            accountRevision = capture.revision,
            ownerKey = listeningOwnerKey(capture.provider.id, capture.provider.instanceId.value, "", namespace = "guest"),
        )
    }
    val sourceAccount = try { account(capture.provider.id) }
    catch (cancelled: CancellationException) {
        currentCoroutineContext().ensureActive()
        return null // A router owner rejection is different from cancelling the caller.
    }
    catch (_: Exception) { return null }
    if (sourceAccount == null || !isCurrent(capture) || sourceAccount.ref.instanceId != capture.provider.instanceId) return null
    return ListeningOwner(
        providerId = capture.provider.id,
        providerInstanceId = capture.provider.instanceId,
        providerVersion = capture.version,
        accountRevision = capture.revision,
        ownerKey = listeningOwnerKey(capture.provider.id, capture.provider.instanceId.value, sourceAccount.ref.accountId.value),
    )
}
