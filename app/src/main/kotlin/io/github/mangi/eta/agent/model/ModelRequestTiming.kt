package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.model.provider.AssistantBlockKind
import io.github.mangi.eta.agent.model.provider.ProviderEvent

/** Timing for one successful request, in the same monotonic clock domain as the SSE reader. */
internal data class ModelRequestTiming(
    val elapsedMs: Long,
    val ttftMs: Long?,
    val contentWindowMs: Long?,
)

internal class ModelRequestTimer(private val nowNanos: () -> Long = System::nanoTime) {
    private var attemptStartedAt = 0L
    private var requestStartedAt: Long? = null
    private var firstContentAt: Long? = null
    private var lastContentAt: Long? = null
    private var uncertainOutput = false
    private val toolArgumentChars = mutableMapOf<Int, Long>()

    fun startAttempt() {
        attemptStartedAt = nowNanos()
        requestStartedAt = null
        resetContent()
    }

    fun observe(event: ProviderEvent) {
        when (event) {
            ProviderEvent.RequestStarted -> {
                requestStartedAt = nowNanos()
                resetContent()
            }
            is ProviderEvent.BlockDelta -> if (event.delta.isNotEmpty()) {
                val receivedAt = event.receivedAtNanos
                if (receivedAt == null) {
                    // An unmarked delta may be from terminal reconciliation, not generated at this time.
                    uncertainOutput = true
                } else {
                    if (firstContentAt == null) firstContentAt = receivedAt
                    lastContentAt = receivedAt
                    if (event.kind == AssistantBlockKind.TOOL_CALL) {
                        toolArgumentChars[event.index] = (toolArgumentChars[event.index] ?: 0L) + event.delta.length
                    }
                }
            }
            is ProviderEvent.BlockEnd -> {
                val hasUnobservedArguments = event.kind == AssistantBlockKind.TOOL_CALL &&
                    event.content.length > (toolArgumentChars.remove(event.index) ?: 0L)
                if (event.replaceContent || hasUnobservedArguments) uncertainOutput = true
            }
            // Hosted work can pause a stream without ending the HTTP request.
            is ProviderEvent.HostedToolStarted -> uncertainOutput = true
            else -> Unit
        }
    }

    fun finish(): ModelRequestTiming {
        val start = requestStartedAt
        val elapsed = (nowNanos() - (start ?: attemptStartedAt)).coerceAtLeast(0L)
        val first = if (start != null) firstContentAt?.let { it - start }?.takeIf { it in 0L..elapsed } else null
        val last = if (start != null) lastContentAt?.let { it - start } else null
        val window = if (!uncertainOutput && first != null && last != null && last in first..elapsed) last - first else null
        return ModelRequestTiming(elapsed / NANOS_PER_MS, first?.div(NANOS_PER_MS), window?.div(NANOS_PER_MS))
    }

    private fun resetContent() {
        firstContentAt = null
        lastContentAt = null
        uncertainOutput = false
        toolArgumentChars.clear()
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
    }
}
