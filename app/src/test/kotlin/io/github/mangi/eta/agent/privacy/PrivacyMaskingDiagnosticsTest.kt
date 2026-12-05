package io.github.mangi.eta.agent.privacy

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 诊断日志的行为断言：Debug 下生成的日志事件只含枚举/计数，绝不含原文与凭据；
 * 无任何替换时 onRequest 不产出；onFailure 只记录异常类型名。
 */
class PrivacyMaskingDiagnosticsTest {

    private val events = mutableListOf<String>()
    private var previousSink: PrivacyMaskingDiagnostics.Sink? = null

    @Before
    fun installCapturingSink() {
        events.clear()
        previousSink = PrivacyMaskingDiagnostics.installSinkForTest { events.add(it) }
    }

    @After
    fun restoreSink() {
        previousSink?.let { PrivacyMaskingDiagnostics.restoreSink(it) }
    }

    @Test
    fun cleanupReasonEnumCoversAllLifecyclePaths() {
        val names = PrivacyMaskingCleanupReason.values().map { it.name }
        listOf(
            "COMPLETED", "FAILED", "CANCELLED", "TIMEOUT",
            "UNRESOLVED_TOKEN", "REJECTED_SIGNED_CONTENT", "SESSION_REPLACED",
        ).forEach { assertTrue("missing $it", it in names) }
    }

    @Test
    fun requestEventCarriesOnlyEnumsAndCounts() {
        val report = PrivacyMaskingReport(
            totalReplacements = 2,
            countsByCategory = linkedMapOf(
                PrivacyMaskingCategory.API_KEY to 1,
                PrivacyMaskingCategory.EMAIL to 1,
            ),
        )
        PrivacyMaskingDiagnostics.onRequest(PrivacyMaskingPurpose.CHAT, report)
        assertEquals(1, events.size)
        assertEquals("privacy request=CHAT categories=API_KEY:1,EMAIL:1", events.first())
        assertFalse(events.first().contains("sk-"))
        assertFalse(events.first().contains("@"))
    }

    @Test
    fun emptyReportProducesNoRequestEvent() {
        PrivacyMaskingDiagnostics.onRequest(
            PrivacyMaskingPurpose.CHAT,
            PrivacyMaskingReport(0, emptyMap()),
        )
        assertTrue(events.isEmpty())
    }

    @Test
    fun resultAndCleanupEventsCarryReasonNamesOnly() {
        PrivacyMaskingDiagnostics.onResult(PrivacyMaskingOutcome.MASKED)
        PrivacyMaskingDiagnostics.onSessionCleanup(PrivacyMaskingCleanupReason.COMPLETED)
        assertEquals(
            listOf("privacy result=MASKED", "privacy session_cleanup reason=COMPLETED"),
            events,
        )
    }

    @Test
    fun failureEventCarriesOnlyTypeName() {
        PrivacyMaskingDiagnostics.onFailure(IllegalStateException("secret sk-live-ABC123 raw payload"))
        assertEquals(1, events.size)
        assertEquals("privacy failure type=IllegalStateException", events.first())
        assertFalse(events.first().contains("sk-live"))
        assertFalse(events.first().contains("secret"))
    }
}
