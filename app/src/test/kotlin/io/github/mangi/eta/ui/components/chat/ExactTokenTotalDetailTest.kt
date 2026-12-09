package io.github.mangi.eta.ui.components.chat

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExactTokenTotalDetailTest {
    @Test
    fun sameCompactHeadlineCanHaveDifferentExactTotals() {
        assertEquals("109.2K", formatTokenAmount(109_200L, Locale.US))
        assertEquals("109.2K", formatTokenAmount(109_245L, Locale.US))
        assertEquals("109,200", formatExactTokenTotalDetail(109_200, Locale.US))
        assertEquals("109,245", formatExactTokenTotalDetail(109_245, Locale.US))
    }

    @Test
    fun exactDetailOnlyAppearsWhenHeadlineIsCompact() {
        assertNull(formatExactTokenTotalDetail(null, Locale.US))
        assertNull(formatExactTokenTotalDetail(0, Locale.US))
        assertEquals("999", formatTokenAmount(999L, Locale.US))
        assertNull(formatExactTokenTotalDetail(999, Locale.US))
        assertEquals("1K", formatTokenAmount(1_000L, Locale.US))
        assertEquals("1,000", formatExactTokenTotalDetail(1_000, Locale.US))
    }

    @Test
    fun exactDetailUsesLocaleGroupingWhileCompactHeadlineIsUnchanged() {
        assertEquals("109.2K", formatTokenAmount(109_245L, Locale.GERMANY))
        assertEquals("109.245", formatExactTokenTotalDetail(109_245, Locale.GERMANY))
    }
}
