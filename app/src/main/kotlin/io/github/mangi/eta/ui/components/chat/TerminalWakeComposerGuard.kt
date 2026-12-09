package io.github.mangi.eta.ui.components.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/** The notification entry only asks whether leaving is safe; the editor still owns its local text. */
internal class TerminalWakeComposerGuard {
    private val composers = mutableSetOf<() -> Boolean>()
    private val attachments = mutableSetOf<() -> Boolean>()

    fun register(composer: Boolean, blocked: () -> Boolean): () -> Unit {
        val probes = if (composer) composers else attachments
        probes += blocked
        return { probes -= blocked }
    }

    fun canLeave(): Boolean = composers.size == 1 && composers.none { it() } && attachments.none { it() }
}

internal val LocalTerminalWakeComposerGuard = staticCompositionLocalOf<TerminalWakeComposerGuard?> { null }

@Composable
internal fun GuardTerminalWakeNavigation(composer: Boolean = false, blocked: () -> Boolean) {
    val guard = LocalTerminalWakeComposerGuard.current ?: return
    val latest = rememberUpdatedState(blocked)
    DisposableEffect(guard, composer) {
        val unregister = guard.register(composer) { latest.value() }
        onDispose { unregister() }
    }
}
