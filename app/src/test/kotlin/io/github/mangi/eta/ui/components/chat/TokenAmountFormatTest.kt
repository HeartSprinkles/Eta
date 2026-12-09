package io.github.mangi.eta.ui.components.chat

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class TokenAmountFormatTest {
    @Test
    fun smallValuesStayExact() {
        assertEquals("0", formatTokenAmount(0L, Locale.US))
        assertEquals("847", formatTokenAmount(847L, Locale.US))
        assertEquals("999", formatTokenAmount(999L, Locale.US))
    }

    @Test
    fun thousandsUseAtMostOneDecimal() {
        assertEquals("1K", formatTokenAmount(1_000L))
        assertEquals("1K", formatTokenAmount(1_049L))
        assertEquals("1.1K", formatTokenAmount(1_050L))
        assertEquals("12.3K", formatTokenAmount(12_345L))
        assertEquals("999.9K", formatTokenAmount(999_949L))
    }

    @Test
    fun roundedThousandsCarryToMillions() {
        assertEquals("1M", formatTokenAmount(999_950L))
        assertEquals("1M", formatTokenAmount(1_000_000L))
        assertEquals("1.2M", formatTokenAmount(1_234_567L))
    }

    @Test
    fun roundedMillionsCarryToBillionsWithoutOverflow() {
        assertEquals("999.9M", formatTokenAmount(999_949_999L))
        assertEquals("1B", formatTokenAmount(999_950_000L))
        assertEquals("1B", formatTokenAmount(1_000_000_000L))
        assertEquals("2.1B", formatTokenAmount(Int.MAX_VALUE.toLong()))
    }

    @Test
    fun negativesAreClamped() {
        assertEquals("0", formatTokenAmount(-1L))
        assertEquals("0", formatTokenAmount(Int.MIN_VALUE.toLong()))
    }

    @Test
    fun smallValuesUseTheirLocaleAndDetailsStayExact() {
        assertEquals("999", formatTokenAmount(999L, Locale.US))
        assertEquals("999", formatTokenAmount(999L, Locale.SIMPLIFIED_CHINESE))
        assertEquals("12,345", formatExactTokenCount(12_345, Locale.US))
        assertEquals("12.3K", formatTokenAmount(12_345L, Locale.US))
    }
}
