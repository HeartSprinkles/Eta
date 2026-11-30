package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.model.provider.AssistantBlockKind
import io.github.mangi.eta.agent.model.provider.ProviderEvent
import io.github.mangi.eta.agent.runtime.AgentTokenUsage
import io.github.mangi.eta.agent.runtime.TokenSpeedMetrics
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelRequestTimingTest {
    @Test
    fun oneBodyReadDoesNotTurnIntoTwoSamplesWhenCallbacksAreSlow() {
        var clock = 0L
        val timer = ModelRequestTimer { nanos(clock) }
        timer.startAttempt()
        timer.observe(ProviderEvent.RequestStarted)
        clock = 1_000L
        timer.observe(ProviderEvent.BlockDelta(AssistantBlockKind.THINKING, 0, "思考", nanos(1_000L)))
        clock = 1_400L
        timer.observe(ProviderEvent.BlockDelta(AssistantBlockKind.TEXT, 1, "整个答案", nanos(1_000L)))
        clock = 1_500L
        timer.observe(ProviderEvent.Usage(AgentTokenUsage(outputTokens = 100)))
        timer.observe(ProviderEvent.Completed("stop"))

        val timing = timer.finish()
        assertEquals(ModelRequestTiming(1_500L, 1_000L, 0L), timing)
        assertEquals(TokenSpeedMetrics(100L, 1_500L), TokenSpeedMetrics.forRequest(100, timing.elapsedMs, timing.contentWindowMs))
    }

    @Test
    fun contentWindowExcludesTrailingUsageDoneAndEmptyDeltas() {
        var clock = 10L
        val timer = ModelRequestTimer { nanos(clock) }
        timer.startAttempt()
        timer.observe(ProviderEvent.RequestStarted)
        timer.observe(text("first", 310L))
        timer.observe(text("last", 710L, index = 1))
        clock = 20_000L
        timer.observe(text("", clock, index = 1))
        timer.observe(ProviderEvent.BlockEnd(AssistantBlockKind.TEXT, 1, content = "last"))
        timer.observe(ProviderEvent.Usage(AgentTokenUsage(outputTokens = 100)))
        timer.observe(ProviderEvent.Completed("stop"))

        assertEquals(ModelRequestTiming(19_990L, 300L, 400L), timer.finish())
    }

    @Test
    fun missingRequestStartOrTerminalOnlyContentDoesNotEstablishAContentWindow() {
        var clock = 0L
        val timer = ModelRequestTimer { nanos(clock) }
        timer.startAttempt()
        timer.observe(text("first", 500L))
        timer.observe(text("last", 800L))
        clock = 1_500L
        assertEquals(ModelRequestTiming(1_500L, null, null), timer.finish())

        clock = 0L
        timer.startAttempt()
        timer.observe(ProviderEvent.RequestStarted)
        timer.observe(text("first", 500L))
        timer.observe(text("last", 800L))
        clock = 1_500L
        timer.observe(text("added by terminal reconciliation", null))
        assertEquals(ModelRequestTiming(1_500L, 500L, null), timer.finish())
    }

    @Test
    fun newHttpRequestStartDiscardsPreviousAttemptSamples() {
        var clock = 100L
        val timer = ModelRequestTimer { nanos(clock) }
        timer.startAttempt()
        timer.observe(ProviderEvent.RequestStarted)
        timer.observe(text("discarded", 500L))
        clock = 20_000L
        timer.observe(ProviderEvent.RequestStarted)
        timer.observe(text("accepted", 20_300L))
        timer.observe(text("last", 20_500L))
        clock = 21_000L

        assertEquals(ModelRequestTiming(1_000L, 300L, 200L), timer.finish())
    }

    private fun text(value: String, atMs: Long?, index: Int = 0) =
        ProviderEvent.BlockDelta(AssistantBlockKind.TEXT, index, value, atMs?.let(::nanos))

    private fun nanos(ms: Long): Long = ms * 1_000_000L
}
