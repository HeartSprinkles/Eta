package io.github.mangi.eta.ui.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.model.AgentFileReferencePromptCodec
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.UserMessageUi
import io.github.mangi.eta.ui.state.AgentAppState
import kotlinx.coroutines.CancellationException
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun TerminalWakeConversationLink(jobId: String, onView: () -> Unit, onDismiss: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(top = 64.dp, start = 12.dp, end = 12.dp)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(stringResource(R.string.execution_bg_cmd_wake_stay, jobId), style = MiuixTheme.textStyles.body2)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(text = stringResource(R.string.action_close), onClick = onDismiss)
                TextButton(text = stringResource(R.string.execution_bg_cmd_wake_view), onClick = onView)
            }
        }
    }
}

/** Non-destructive fallback: show saved text from the original chat without changing its selection or composer. */
@Composable
internal fun TerminalWakeConversationPreview(state: AgentAppState, conversationId: String?, onClose: () -> Unit) {
    if (conversationId == null) return
    var messages by remember(conversationId) { mutableStateOf<List<Pair<Boolean, String>>?>(null) }
    var unavailable by remember(conversationId) { mutableStateOf(false) }
    LaunchedEffect(conversationId) {
        try {
            messages = state.terminalJobWakePreview(conversationId)?.mapNotNull { message ->
                when (message) {
                    is UserMessageUi -> true to AgentFileReferencePromptCodec.parse(message.content).request
                    is AgentMessageUi -> false to message.content
                    else -> null
                }?.takeIf { it.second.isNotBlank() }
            }?.asReversed()
            unavailable = messages == null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            unavailable = true
        }
    }
    GlassDialog(
        show = true,
        backdrop = currentGlassOverlayBackdrop(),
        title = stringResource(R.string.execution_bg_cmd_wake_view),
        summary = stringResource(R.string.execution_bg_cmd_wake_preview),
        onDismissRequest = onClose,
    ) {
        val rows = messages
        when {
            unavailable -> Text(stringResource(R.string.conversation_load_failed))
            rows == null -> Text(stringResource(R.string.conversation_loading))
            rows.isEmpty() -> Text(stringResource(R.string.execution_bg_cmd_wake_preview_empty))
            else -> LazyColumn(Modifier.heightIn(max = 320.dp), reverseLayout = true) {
                items(rows) { (user, text) ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(stringResource(if (user) R.string.conversation_export_user else R.string.conversation_export_assistant),
                            style = MiuixTheme.textStyles.footnote1)
                        Text(text, style = MiuixTheme.textStyles.body2)
                    }
                }
            }
        }
        TextButton(text = stringResource(R.string.action_close), onClick = onClose, modifier = Modifier.fillMaxWidth())
    }
}
