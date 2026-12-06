package com.ljyh.mei.data.repository

import com.ljyh.mei.source.api.AccountRevisionCapability
import com.ljyh.mei.source.api.AccountCapability
import com.ljyh.mei.source.api.SourceCapability
import com.ljyh.mei.source.api.MusicProvider
import com.ljyh.mei.source.api.ProviderAccountId
import com.ljyh.mei.source.api.ProviderInstanceId
import com.ljyh.mei.source.api.SourceAccount
import com.ljyh.mei.source.api.SourceAccountRef
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ListeningOwnerTest {
    @Test fun ownerKeysSeparateProviderInstanceAccountAndAmbiguousComponents() {
        val key = listeningOwnerKey("demo", "instance", "account-a")
        assertTrue(key.matches(Regex("[0-9a-f]{64}")))
        assertFalse(key.contains("account-a"))
        assertEquals(key, listeningOwnerKey("demo", "instance", "account-a"))
        assertNotEquals(key, listeningOwnerKey("demo", "instance", "account-b"))
        assertNotEquals(key, listeningOwnerKey("demo", "replacement", "account-a"))
        assertNotEquals(key, listeningOwnerKey("other", "instance", "account-a"))
        assertNotEquals(listeningOwnerKey("a:b", "c", "d"), listeningOwnerKey("a", "b:c", "d"))
    }

    @Test fun refreshingCredentialsDoesNotLoseHistoryForTheSameVerifiedAccount() = runTest {
        val provider = TestProvider()
        suspend fun resolve() = resolveListeningOwner(capturePlaybackListeningProvider(provider)!!,
            { it.revision == provider.accountRevision.value }, { account(provider, "a") })!!
        val before = resolve()
        provider.accountRevision.value = "renewed"
        provider.currentVersion = "2"
        val after = resolve()
        assertEquals(before.ownerKey, after.ownerKey)
        assertNotEquals(before.accountRevision, after.accountRevision)
        assertNotEquals(before.providerVersion, after.providerVersion)
    }

    @Test fun changingAccountsBeforeTheStartReadCannotAttributeToTheNewAccount() = runTest {
        val provider = TestProvider()
        val capture = capturePlaybackListeningProvider(provider)!!
        provider.accountRevision.value = "account-b"
        var reads = 0
        val result = resolveListeningOwner(capture, { it.revision == provider.accountRevision.value }) {
            reads++
            account(provider, "b")
        }
        assertNull(result)
        assertEquals(0, reads)
    }

    @Test fun accountChangeDuringTheAccountRequestRejectsItsResult() = runTest {
        val provider = TestProvider()
        val capture = capturePlaybackListeningProvider(provider)!!
        val response = CompletableDeferred<SourceAccount?>()
        val owner = async {
            resolveListeningOwner(capture, { it.revision == provider.accountRevision.value }) { response.await() }
        }
        runCurrent()
        provider.accountRevision.value = "account-b"
        response.complete(account(provider, "b"))
        assertNull(owner.await())
    }

    @Test fun completedPlaybackRetainsTheOwnerResolvedAtItsStart() = runTest {
        val provider = TestProvider()
        val capture = capturePlaybackListeningProvider(provider)!!
        val ownerAtStart = resolveListeningOwner(capture, { it.revision == provider.accountRevision.value },
            { account(provider, "a") })!!
        provider.accountRevision.value = "account-b"
        val ownerForNextPlayback = resolveListeningOwner(capturePlaybackListeningProvider(provider)!!,
            { it.revision == provider.accountRevision.value }, { account(provider, "b") })!!
        assertEquals(listeningOwnerKey(provider.id, provider.instanceId.value, "a"), ownerAtStart.ownerKey)
        assertNotEquals(ownerAtStart.ownerKey, ownerForNextPlayback.ownerKey)
    }

    @Test fun signedOutAndForeignInstanceAccountsNeverOwnHistory() = runTest {
        val provider = TestProvider()
        val capture = capturePlaybackListeningProvider(provider)!!
        assertNull(resolveListeningOwner(capture, { true }, { null }))
        assertNull(resolveListeningOwner(capture, { true }) {
            SourceAccount(SourceAccountRef(ProviderInstanceId("other"), ProviderAccountId("a")), "Account")
        })
    }

    @Test fun aProviderWithoutAnImmediateRevisionCannotClaimAPlaybackStart() {
        val provider = object : MusicProvider, AccountRevisionCapability {
            override val id = "demo"
            override val displayName = "Demo"
            override val capabilities = emptySet<com.ljyh.mei.source.api.SourceCapability>()
            override val accountRevision = flowOf("a")
        }
        assertNull(capturePlaybackListeningProvider(provider))
        assertNull(capturePlaybackListeningProvider(null))
    }

    @Test fun anAccountlessScriptCanOwnGuestEvenWhenItImplementsTheAccountInterface() = runTest {
        val provider = object : MusicProvider, AccountRevisionCapability, AccountCapability {
            override val id = "gd"
            override val instanceId = ProviderInstanceId("script:gd:default")
            override val displayName = "GD"
            override val capabilities = setOf(SourceCapability.SEARCH)
            override val accountRevision = MutableStateFlow<String?>("configuration-a")
            override suspend fun account(): SourceAccount? = error("Undeclared account must not be called")
        }
        val capture = capturePlaybackListeningProvider(provider)!!
        val guest = resolveListeningOwner(capture, { it.revision == provider.accountRevision.value }) {
            provider.account()
        }!!
        assertEquals(listeningOwnerKey("gd", provider.instanceId.value, "", namespace = "guest"), guest.ownerKey)
        assertEquals("configuration-a", guest.accountRevision)
        provider.accountRevision.value = "configuration-b"
        assertNull(resolveListeningOwner(capture, { it.revision == provider.accountRevision.value }) { provider.account() })
        val refreshed = resolveListeningOwner(capturePlaybackListeningProvider(provider)!!,
            { it.revision == provider.accountRevision.value }) { provider.account() }!!
        assertEquals(guest.ownerKey, refreshed.ownerKey)
    }

    @Test fun accountlessProvidersMayCaptureANullRevisionAndGuestKeysRemainIsolated() = runTest {
        val provider = object : MusicProvider {
            override val id = "gd"
            override val instanceId = ProviderInstanceId("gd:one")
            override val displayName = "GD"
            override val capabilities = emptySet<SourceCapability>()
        }
        val capture = capturePlaybackListeningProvider(provider)!!
        assertNull(capture.revision)
        val guest = resolveListeningOwner(capture, { true }) { error("Guest must not read an account") }!!
        assertNotEquals(guest.ownerKey, listeningOwnerKey("gd", "gd:two", "", namespace = "guest"))
        assertNotEquals(guest.ownerKey, listeningOwnerKey("gd", "gd:one", "guest"))
        assertNotEquals(guest.ownerKey, listeningOwnerKey("gd", "gd:one", "", namespace = "account"))
        assertNull(resolveListeningOwner(capture, { false }) { error("Stale provider must not be used") })
    }

    @Test fun declaredAccountFailuresNeverFallBackToGuest() = runTest {
        val capture = capturePlaybackListeningProvider(TestProvider())!!
        assertNull(resolveListeningOwner(capture, { true }) { throw IllegalStateException("Offline") })
        assertNull(resolveListeningOwner(capture, { true }) { null })
    }

    private class TestProvider : MusicProvider, AccountRevisionCapability {
        override val id = "demo"
        override val instanceId = ProviderInstanceId("demo:default")
        override val displayName = "Demo"
        var currentVersion = "1"
        override val version get() = currentVersion
        override val capabilities = setOf(SourceCapability.ACCOUNT)
        override val accountRevision = MutableStateFlow<String?>("account-a")
    }

    private fun account(provider: MusicProvider, id: String) =
        SourceAccount(SourceAccountRef(provider.instanceId, ProviderAccountId(id)), "Account")
}
