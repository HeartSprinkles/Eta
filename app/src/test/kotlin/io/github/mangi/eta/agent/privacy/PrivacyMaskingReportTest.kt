package io.github.mangi.eta.agent.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 断言脱敏报告只含类别与计数，绝不含任何命中原文。
 */
class PrivacyMaskingReportTest {

    private fun options() = PrivacyMaskingOptions(
        credentialsEnabled = true,
        personalDataEnabled = true,
    )

    @Test
    fun countsByCategoryAggregatesMultipleHits() {
        val session = PrivacyMaskingSession("report-test")
        var report: PrivacyMaskingReport? = null
        val input = buildString {
            append("API Key sk-").append("a".repeat(28)).append(" and sk-").append("b".repeat(28)).append("; ")
            append("mail=a@example.com b@example.com ")
        }
        session.redactJsonTracked(input, options()) { report = it }
        val captured = requireNotNull(report)
        assertEquals(2, captured.countsByCategory[PrivacyMaskingCategory.API_KEY])
        assertEquals(2, captured.countsByCategory[PrivacyMaskingCategory.EMAIL])
        assertEquals(captured.countsByCategory.values.sum(), captured.totalReplacements)
    }

    @Test
    fun reportNeverContainsOriginalValues() {
        val session = PrivacyMaskingSession("report-test-2")
        var report: PrivacyMaskingReport? = null
        session.redactJsonTracked("reach me at secret@example.com", options()) { report = it }
        val rendered = (report?.countsByCategory?.toString() ?: "") + report?.totalReplacements
        assertFalse(rendered.contains("secret@example.com"))
        assertFalse(rendered.contains("@example.com"))
        assertTrue(rendered.contains("EMAIL"))
    }

    @Test
    fun emptyTextYieldsZeroReport() {
        val session = PrivacyMaskingSession("report-test-3")
        var report: PrivacyMaskingReport? = null
        session.redactJsonTracked("nothing sensitive here", options()) { report = it }
        assertEquals(0, requireNotNull(report).totalReplacements)
        assertTrue(requireNotNull(report).countsByCategory.isEmpty())
    }
}
