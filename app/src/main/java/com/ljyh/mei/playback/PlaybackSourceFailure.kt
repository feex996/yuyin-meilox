package com.ljyh.mei.playback

import com.ljyh.mei.source.api.SourceErrorCode
import com.ljyh.mei.source.api.SourceException
import com.ljyh.mei.source.core.PlaybackResolutionException

/** Failure evidence, not the queue item's provider name, selects the user-facing explanation. */
internal enum class PlaybackSourceFailure {
    CANCELLED,
    VERIFICATION_REQUIRED,
    NETWORK,
    AUTHENTICATION,
    SOURCE_ERROR,
    NO_PLAYABLE_RESOURCE,
}

internal fun playbackSourceFailure(cause: Throwable?): PlaybackSourceFailure {
    val chain = generateSequence(cause) { it.cause }.take(16).toList()
    if (chain.any { it is SourceException && it.code == SourceErrorCode.CANCELLED }) return PlaybackSourceFailure.CANCELLED
    val resolution = chain.filterIsInstance<PlaybackResolutionException>().firstOrNull()
    // A wrapper's UNAVAILABLE code must not hide a source's verification/transport failure.
    val errors = resolution?.attempts?.mapNotNull { it.error }?.takeIf { it.isNotEmpty() }
        ?: chain.filterIsInstance<SourceException>().map { it.code }
    return when {
        SourceErrorCode.CANCELLED in errors -> PlaybackSourceFailure.CANCELLED
        SourceErrorCode.VERIFICATION_REQUIRED in errors -> PlaybackSourceFailure.VERIFICATION_REQUIRED
        errors.any { it == SourceErrorCode.NETWORK || it == SourceErrorCode.TIMEOUT } -> PlaybackSourceFailure.NETWORK
        errors.any { it == SourceErrorCode.AUTH_REQUIRED || it == SourceErrorCode.AUTH_EXPIRED } -> PlaybackSourceFailure.AUTHENTICATION
        errors.any { it in setOf(SourceErrorCode.PLUGIN, SourceErrorCode.INVALID_RESPONSE,
            SourceErrorCode.MISSING_PROVIDER, SourceErrorCode.UNSUPPORTED, SourceErrorCode.PERMISSION_DENIED) } -> PlaybackSourceFailure.SOURCE_ERROR
        else -> PlaybackSourceFailure.NO_PLAYABLE_RESOURCE
    }
}
