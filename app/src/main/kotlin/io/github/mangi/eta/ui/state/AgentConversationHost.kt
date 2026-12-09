package io.github.mangi.eta.ui.state

import android.content.Context
import io.github.mangi.eta.agent.runtime.AgentExecutionService
import io.github.mangi.eta.agent.terminal.DetachedTask
import io.github.mangi.eta.agent.terminal.TerminalJobWakePrompt
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** One conversation state per app process; background dispatch never opens an Activity. */
internal object AgentConversationHost {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var sharedState: AgentAppState? = null

    // Both callers (ViewModel and the coroutine below) access this from Main.
    fun state(
        context: Context,
        initialSelection: AgentConversationStore.InitialSelection = AgentConversationStore.InitialSelection.Persisted,
    ): AgentAppState =
        sharedState ?: AgentAppState(
            context = context.applicationContext,
            scope = scope,
            initialConversations = AgentConversationStore.load(
                context = context.applicationContext,
                initialSelection = initialSelection,
            ),
        ).also { sharedState = it }

    fun onTerminalJobCompleted(context: Context, task: DetachedTask) {
        val request = TerminalJobWakePrompt.automaticRequest(task) ?: return
        val lease = "terminal-auto-wake:${task.id}:${task.startedAt}"
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val outcome = state(context).submitTerminalJobWake(request)
                AndroidAgentLogger.info("Terminal automatic continuation: outcome=$outcome")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AndroidAgentLogger.warn("Terminal automatic continuation failed: type=${failure.safeLogType()}")
            }
        }
        // Acquire while the completed command still owns its execution lease.
        if (!AgentExecutionService.acquire(context, lease, onStop = { job.cancel() })) {
            job.cancel()
            return
        }
        job.invokeOnCompletion { AgentExecutionService.release(lease) }
        job.start()
    }
}
