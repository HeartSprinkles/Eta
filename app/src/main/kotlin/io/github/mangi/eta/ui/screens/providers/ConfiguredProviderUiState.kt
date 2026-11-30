package io.github.mangi.eta.ui.screens.providers

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.mangi.eta.agent.auth.ProviderAccountSummary
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.data.repository.ProviderCredentialRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

@Composable
internal fun rememberConfiguredOAuthProviderIds(providers: List<ProviderSetting>): Set<String> {
    val lookupKeys = remember(providers) { providers.oauthProviderLookupKeys() }
    if (lookupKeys.isEmpty()) return emptySet()

    var configuredIds by remember(lookupKeys) { mutableStateOf(emptySet<String>()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, lookupKeys) {
        // On each ON_RESUME, StateFlow replays the current revision even if it did not change.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            collectConfiguredOAuthProviderIds(
                lookupKeys,
                ProviderCredentialRepository.credentialRevision,
                ProviderCredentialRepository::account,
            ) { configuredIds = it }
        }
    }
    return configuredIds
}

internal data class OAuthProviderLookupKey(val id: String, val authMode: String)

internal fun List<ProviderSetting>.oauthProviderLookupKeys(): Set<OAuthProviderLookupKey> = asSequence()
    .filter { ProviderAuthModes.isOAuth(it.authMode) }
    .map { OAuthProviderLookupKey(it.id, it.authMode) }
    .toSet()

/** Re-read local account summaries off the UI thread and publish only configured provider IDs. */
internal suspend fun collectConfiguredOAuthProviderIds(
    lookupKeys: Set<OAuthProviderLookupKey>,
    credentialRevision: StateFlow<Long>,
    readAccount: suspend (String, String) -> ProviderAccountSummary?,
    onConfiguredIds: (Set<String>) -> Unit,
) {
    credentialRevision.collectLatest { revision ->
        val configuredIds = withContext(Dispatchers.IO) {
            val ids = mutableSetOf<String>()
            for ((id, authMode) in lookupKeys) {
                currentCoroutineContext().ensureActive()
                val usable = try {
                    readAccount(id, authMode)?.isUsableCredential() == true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // An unreadable local credential is unconfigured; this is not a network check.
                    false
                }
                if (usable) ids.add(id)
            }
            ids
        }
        currentCoroutineContext().ensureActive()
        // The revision may advance before collectLatest handles it and cancels this lookup.
        if (credentialRevision.value == revision) onConfiguredIds(configuredIds)
    }
}
