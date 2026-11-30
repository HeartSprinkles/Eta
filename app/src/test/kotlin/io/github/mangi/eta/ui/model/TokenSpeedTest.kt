package io.github.mangi.eta.ui.model

import io.github.mangi.eta.agent.runtime.TokenSpeedMetrics
import io.github.mangi.eta.ui.components.chat.tokenSpeedText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TokenSpeedTest {
    @Test
    fun singleBlockWithLateCompletionUsesOnlyEndToEndTime() {
        val speed = TokenSpeed.of(TokenSpeedMetrics.forRequest(100, 1_500L, 0L))
        assertEquals(TokenSpeed.Approximate(100.0 * 1_000 / 1_500), speed)
        assertEquals("≈67 tok/s", tokenSpeedText(speed))
    }

    @Test
    fun streamWindowsCombineWithOneTokenSubtractedPerRequest() {
        val first = requireNotNull(TokenSpeedMetrics.forRequest(100, 25_000L, 500L))
        val second = requireNotNull(TokenSpeedMetrics.forRequest(21, 1_100L, 100L))
        val speed = TokenSpeed.of(first + second)
        assertEquals(TokenSpeed.Streamed(119.0 * 1_000 / 600), speed)
    }

    @Test
    fun mixtureUsesPairedEndToEndTimeForEveryMeasuredRequest() {
        val streamed = requireNotNull(TokenSpeedMetrics.forRequest(101, 2_000L, 1_000L))
        for (window in listOf(null, 0L, 99L, 1_501L)) {
            val approximate = requireNotNull(TokenSpeedMetrics.forRequest(100, 1_500L, window))
            assertEquals(TokenSpeed.Approximate(201.0 * 1_000 / 3_500), TokenSpeed.of(streamed + approximate))
            assertEquals(streamed + approximate, approximate + streamed)
        }
    }

    @Test
    fun missingStatsCannotBorrowTimeOrTokensFromAnotherRequest() {
        assertNull(TokenSpeedMetrics.forRequest(null, 5_000L, 900L))
        assertNull(TokenSpeedMetrics.forRequest(20, null, 900L))
        assertNull(TokenSpeedMetrics.forRequest(0, 5_000L, 900L))
        assertNull(TokenSpeedMetrics.forRequest(20, 0L, 900L))
        assertEquals(TokenSpeed.Unknown, TokenSpeed.of(null))
        assertNull(tokenSpeedText(TokenSpeed.Unknown))
        assertEquals(TokenSpeed.Approximate(0.2), TokenSpeed.of(TokenSpeedMetrics.forRequest(1, 5_000L, 900L)))
    }

    @Test
    fun legacyDecodeFieldsDoNotProveAStreamOrAnyMultiRequestPair() {
        val legacy = TokenUsageUi(
            outputTokens = 100, stepCount = 1, llmMs = 1_500L, ttftMs = 1_000L,
            decodeMs = 500L, decodeTokens = 100,
        )
        assertEquals("≈67 tok/s", tokenSpeedText(TokenSpeed.of(legacy.chatSpeedMetrics())))
        assertNull(legacy.copy(stepCount = 2).chatSpeedMetrics())
        assertNull(legacy.copy(stepCount = null).chatSpeedMetrics())
        assertNull(legacy.copy(outputTokens = null).chatSpeedMetrics())
        assertNull(legacy.copy(llmMs = null).chatSpeedMetrics())
    }
}
