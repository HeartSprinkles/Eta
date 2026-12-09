package io.github.mangi.eta.ui.model

import io.github.mangi.eta.agent.runtime.AgentTokenUsage
import io.github.mangi.eta.agent.runtime.TokenSpeedMetrics

/** Streamed uses client-observed content windows; approximate uses paired end-to-end request times. */
internal sealed interface TokenSpeed {
    val tokensPerSecond: Double

    data class Streamed(override val tokensPerSecond: Double) : TokenSpeed
    data class Approximate(override val tokensPerSecond: Double) : TokenSpeed
    data object Unknown : TokenSpeed {
        override val tokensPerSecond: Double get() = 0.0
    }

    companion object {
        fun of(metrics: TokenSpeedMetrics?): TokenSpeed {
            if (metrics == null || metrics.outputTokens <= 0L || metrics.requestMs <= 0L) return Unknown
            val tokens = metrics.afterFirstTokens
            val window = metrics.contentWindowMs
            return if (tokens != null && tokens > 0L && window != null && window > 0L) {
                Streamed(tokens * 1_000.0 / window)
            } else {
                Approximate(metrics.outputTokens * 1_000.0 / metrics.requestMs)
            }
        }
    }
}

internal fun TokenUsageUi.chatSpeedMetrics(): TokenSpeedMetrics? {
    if (requestKind == AgentTokenUsage.REQUEST_KIND_COMPACTION) return null
    if (speedMetrics != null) return speedMetrics
    // Old TTFT/decode fields described time to completion, not first-to-last provider content.
    // Only an explicitly single-request record establishes a legacy end-to-end pair.
    return if (stepCount == 1) TokenSpeedMetrics.forRequest(outputTokens, llmMs, null) else null
}
