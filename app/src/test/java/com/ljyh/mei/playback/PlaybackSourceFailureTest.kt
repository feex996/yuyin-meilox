package com.ljyh.mei.playback

import com.ljyh.mei.source.api.ProviderInstanceId
import com.ljyh.mei.source.api.ResolutionAttempt
import com.ljyh.mei.source.api.SourceErrorCode
import com.ljyh.mei.source.api.SourceException
import com.ljyh.mei.source.api.TrackRef
import com.ljyh.mei.source.core.PlaybackResolutionException
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackSourceFailureTest {
    private val qq = TrackRef("qqmusic", "004YVhTx4b1rFK")
    private fun failure(vararg errors: SourceErrorCode): Throwable = IllegalStateException(
        PlaybackResolutionException(errors.mapIndexed { index, code ->
            ResolutionAttempt(ProviderInstanceId("fixture-$index"), qq.takeIf { index == 0 }, code)
        }))

    @Test
    fun qqOriginWithUnavailableResourcesDoesNotEstablishALoginRequirement() {
        assertEquals(PlaybackSourceFailure.NO_PLAYABLE_RESOURCE,
            playbackSourceFailure(failure(SourceErrorCode.UNAVAILABLE, SourceErrorCode.NOT_FOUND)))
    }

    @Test
    fun verificationEvidenceSurvivesUnavailableNetworkAndAuthenticationWrappers() {
        for (code in listOf(SourceErrorCode.UNAVAILABLE, SourceErrorCode.AUTH_REQUIRED, SourceErrorCode.NETWORK)) {
            for (errors in listOf(arrayOf(code, SourceErrorCode.VERIFICATION_REQUIRED),
                arrayOf(SourceErrorCode.VERIFICATION_REQUIRED, code))) {
                assertEquals(PlaybackSourceFailure.VERIFICATION_REQUIRED, playbackSourceFailure(failure(*errors)))
            }
        }
    }

    @Test
    fun mixedFailuresDescribeNetworkProblemsInsteadOfMissingSongsOrAssumedLogin() {
        for (code in listOf(SourceErrorCode.NETWORK, SourceErrorCode.TIMEOUT)) {
            assertEquals(PlaybackSourceFailure.NETWORK,
                playbackSourceFailure(failure(SourceErrorCode.AUTH_REQUIRED, code, SourceErrorCode.NOT_FOUND)))
        }
    }

    @Test
    fun authenticationExplanationRequiresActualAuthenticationEvidence() {
        for (code in listOf(SourceErrorCode.AUTH_REQUIRED, SourceErrorCode.AUTH_EXPIRED)) {
            assertEquals(PlaybackSourceFailure.AUTHENTICATION,
                playbackSourceFailure(failure(code, SourceErrorCode.UNAVAILABLE)))
        }
    }

    @Test
    fun protocolPermissionAndMissingProviderErrorsAreNotEmptyCatalogs() {
        for (code in listOf(SourceErrorCode.PLUGIN, SourceErrorCode.INVALID_RESPONSE,
            SourceErrorCode.PERMISSION_DENIED, SourceErrorCode.MISSING_PROVIDER, SourceErrorCode.UNSUPPORTED)) {
            assertEquals(PlaybackSourceFailure.SOURCE_ERROR,
                playbackSourceFailure(failure(code, SourceErrorCode.NOT_FOUND)))
        }
    }

    @Test
    fun earlyFailureBeforeAnAttemptIsRecordedKeepsItsCause() {
        for ((code, expected) in listOf(
            SourceErrorCode.VERIFICATION_REQUIRED to PlaybackSourceFailure.VERIFICATION_REQUIRED,
            SourceErrorCode.TIMEOUT to PlaybackSourceFailure.NETWORK,
            SourceErrorCode.AUTH_EXPIRED to PlaybackSourceFailure.AUTHENTICATION,
        )) {
            val cause = PlaybackResolutionException(emptyList(), SourceException(code))
            assertEquals(expected, playbackSourceFailure(IllegalStateException(cause)))
        }
        assertEquals(PlaybackSourceFailure.NO_PLAYABLE_RESOURCE, playbackSourceFailure(null))
    }
}
