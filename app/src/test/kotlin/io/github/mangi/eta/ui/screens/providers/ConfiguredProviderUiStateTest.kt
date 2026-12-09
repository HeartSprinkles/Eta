package io.github.mangi.eta.ui.screens.providers

import io.github.mangi.eta.agent.auth.OAuthProvider
import io.github.mangi.eta.agent.auth.ProviderAccountSummary
import io.github.mangi.eta.agent.auth.ProviderAuthException
import io.github.mangi.eta.agent.auth.ProviderCredential
import io.github.mangi.eta.agent.auth.ProviderCredentialSessions
import io.github.mangi.eta.agent.auth.ProviderCredentialStorage
import io.github.mangi.eta.agent.auth.ProviderLoginPrompt
import io.github.mangi.eta.agent.auth.ProviderOAuthClient
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.data.model.OpenAiCompatibleProviderSetting
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderSetting
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfiguredProviderUiStateTest {
    @Test
    fun lookupKeysIgnoreApiKeyProvidersAndUnrelatedRoomChanges() {
        val api = provider("api", apiKey = "fixture-key")
        val openAi = provider("openai", authMode = ProviderAuthModes.OPENAI_CHATGPT)
        val xai = provider("xai", authMode = ProviderAuthModes.XAI_GROK)
        val keys = setOf(
            OAuthProviderLookupKey(openAi.id, openAi.authMode),
            OAuthProviderLookupKey(xai.id, xai.authMode),
        )
        assertEquals(keys, listOf(api, openAi, xai).oauthProviderLookupKeys())
        assertEquals(
            keys,
            listOf(xai, openAi.copy(name = "renamed"), api.copy(apiKey = "other-fixture-key")).oauthProviderLookupKeys(),
        )
        assertEquals(
            setOf(OAuthProviderLookupKey(openAi.id, ProviderAuthModes.XAI_GROK)),
            listOf(api, openAi.copy(authMode = ProviderAuthModes.XAI_GROK)).oauthProviderLookupKeys(),
        )
    }

    @Test
    fun nonSelectedOAuthExpirationAndLoginReorderAnAlreadyCollectingList() = runBlocking {
        val oauth = provider("oauth", authMode = ProviderAuthModes.XAI_GROK)
        val providers = listOf(
            provider("blank-a"), oauth, provider("api-a", apiKey = "fixture-a"), provider("selected"),
            provider("blank-b"), provider("api-b", apiKey = "fixture-b"),
        )
        val credential = ProviderCredential(
            authMode = oauth.authMode,
            clientId = "fixture-client",
            subject = "fixture-subject",
            accessToken = "fixture-access",
            refreshToken = "fixture-refresh",
            scopes = setOf("grok-cli:access"),
        )
        val storage = object : ProviderCredentialStorage {
            private var stored = credential
            override fun read(providerId: String): ProviderCredential = stored
            override fun write(providerId: String, credential: ProviderCredential) {
                stored = credential
            }
            override fun delete(providerId: String): Boolean = error("Unexpected delete")
        }
        val oauthClient = object : ProviderOAuthClient {
            override fun login(
                provider: OAuthProvider,
                controller: AgentRunController,
                onPrompt: (ProviderLoginPrompt) -> Unit,
            ): ProviderCredential = credential.copy(accessToken = "new-access")
            override fun refresh(credential: ProviderCredential, controller: AgentRunController): ProviderCredential =
                throw ProviderAuthException("oauth_session_expired", "fixture refresh rejection")
            override fun revoke(credential: ProviderCredential, controller: AgentRunController): Boolean =
                error("Unexpected revocation")
        }
        val sessions = ProviderCredentialSessions(storage, oauthClient) { 1_000L }
        val orders = Channel<List<String>>(Channel.UNLIMITED)
        val collector = launch {
            collectConfiguredOAuthProviderIds(
                providers.oauthProviderLookupKeys(),
                sessions.credentialRevision,
                sessions::account,
            ) { ids ->
                orders.trySend(providers.sortedForDisplay("selected", ids).map(ProviderSetting::id)).getOrThrow()
            }
        }
        val signedInOrder = listOf("selected", "oauth", "api-a", "api-b", "blank-a", "blank-b")
        try {
            withTimeout(5_000) {
                assertEquals(signedInOrder, orders.receive())
                assertEquals("oauth_session_expired", assertThrows(ProviderAuthException::class.java) {
                    sessions.accessToken(oauth.id, oauth.authMode, AgentRunController())
                }.code)
                assertEquals(listOf("selected", "api-a", "api-b", "blank-a", "oauth", "blank-b"), orders.receive())
                sessions.login(oauth.id, oauth.authMode, AgentRunController()) {}
                assertEquals(signedInOrder, orders.receive())
            }
        } finally {
            collector.cancelAndJoin()
        }
    }

    @Test
    fun revisionCancelsOldSnapshotAndDiscardsItsLateResult() = runBlocking {
        val revision = MutableStateFlow(0L)
        val oldReadStarted = CompletableDeferred<Unit>()
        val oldReadCancelled = CompletableDeferred<Unit>()
        val oldResult = CompletableDeferred<ProviderAccountSummary>()
        val usableAccount = ProviderAccountSummary(null, null, needsReauthentication = false, planEnabled = true)
        val readCount = AtomicInteger()
        val updates = Channel<Set<String>>(Channel.UNLIMITED)
        val collector = launch {
            collectConfiguredOAuthProviderIds(
                setOf(OAuthProviderLookupKey("oauth", ProviderAuthModes.OPENAI_CHATGPT)),
                revision,
                readAccount = { _, _ ->
                    if (readCount.incrementAndGet() == 1) {
                        oldReadStarted.complete(Unit)
                        try {
                            oldResult.await()
                        } catch (_: CancellationException) {
                            oldReadCancelled.complete(Unit)
                            // Simulate a storage read that can only return after cancellation.
                            withContext(NonCancellable) { oldResult.await() }
                        }
                    } else null
                },
            ) { updates.trySend(it).getOrThrow() }
        }
        try {
            withTimeout(5_000) {
                oldReadStarted.await()
                revision.value = 1L
                oldReadCancelled.await()
                oldResult.complete(usableAccount)

                assertEquals(emptySet<String>(), updates.receive())
                assertEquals(2, readCount.get())
                assertTrue(updates.tryReceive().isFailure)
            }
        } finally {
            oldResult.complete(usableAccount)
            collector.cancelAndJoin()
        }
    }

    private fun provider(id: String, apiKey: String = "", authMode: String = ProviderAuthModes.API_KEY) =
        OpenAiCompatibleProviderSetting(id = id, name = id, baseUrl = "https://example.invalid", apiKey = apiKey, authMode = authMode)
}
