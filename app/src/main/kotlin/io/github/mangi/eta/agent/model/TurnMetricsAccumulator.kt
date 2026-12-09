package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentTokenUsage
import io.github.mangi.eta.agent.runtime.TokenSpeedMetrics

/** Accumulates completed chat requests within a turn, without pairing one request's tokens with another's time. */
internal class TurnMetricsAccumulator {
    private var stepCount: Int = 0
    private var llmMs: Long = 0L
    private var toolMs: Long = 0L
    private var ttftMs: Long = 0L
    private var ttftSteps: Int = 0
    private var speedMetrics: TokenSpeedMetrics? = null
    private var contextTokens: Int? = null
    private var inputTokens: Int? = null
    private var outputTokens: Int? = null
    private var reasoningTokens: Int? = null
    private var cachedTokens: Int? = null
    private var cacheWriteTokens: Int? = null

    fun reset() {
        stepCount = 0
        llmMs = 0L
        toolMs = 0L
        ttftMs = 0L
        ttftSteps = 0
        speedMetrics = null
        contextTokens = null
        inputTokens = null
        outputTokens = null
        reasoningTokens = null
        cachedTokens = null
        cacheWriteTokens = null
    }

    fun recordStep(
        timing: ModelRequestTiming,
        stepUsage: AgentTokenUsage?,
        stepPromptTokens: Int? = null,
    ): AgentTokenUsage {
        stepCount += 1
        llmMs += timing.elapsedMs
        timing.ttftMs?.let {
            ttftMs += it
            ttftSteps += 1
        }
        // The reasoning count can include hidden tokens even when reasoning deltas or summaries are visible.
        // Without proof that all counted output was streamed, only the whole request is a valid denominator.
        val contentWindowMs = timing.contentWindowMs.takeUnless { (stepUsage?.reasoningTokens ?: 0) > 0 }
        TokenSpeedMetrics.forRequest(stepUsage?.outputTokens, timing.elapsedMs, contentWindowMs)?.let { pair ->
            speedMetrics = speedMetrics?.plus(pair) ?: pair
        }
        stepUsage?.contextTokens?.let { contextTokens = it }
        (stepPromptTokens ?: stepUsage?.inputTokens)?.let { inputTokens = (inputTokens ?: 0) + it }
        stepUsage?.outputTokens?.let { outputTokens = (outputTokens ?: 0) + it }
        stepUsage?.reasoningTokens?.let { reasoningTokens = (reasoningTokens ?: 0) + it }
        stepUsage?.cachedTokens?.let { cachedTokens = (cachedTokens ?: 0) + it }
        stepUsage?.cacheWriteTokens?.let { cacheWriteTokens = (cacheWriteTokens ?: 0) + it }
        return AgentTokenUsage(
            contextTokens = contextTokens,
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            reasoningTokens = reasoningTokens,
            cachedTokens = cachedTokens,
            cacheWriteTokens = cacheWriteTokens,
            requestKind = AgentTokenUsage.REQUEST_KIND_CHAT,
            stepCount = stepCount.takeIf { it > 0 },
            llmMs = llmMs.takeIf { stepCount > 0 },
            toolMs = toolMs.takeIf { it > 0L },
            ttftMs = ttftMs.takeIf { ttftSteps > 0 },
            ttftSteps = ttftSteps.takeIf { it > 0 },
            speedMetrics = speedMetrics,
        )
    }

    fun recordToolMs(elapsedMs: Long) {
        toolMs += elapsedMs.coerceAtLeast(0L)
    }
}
