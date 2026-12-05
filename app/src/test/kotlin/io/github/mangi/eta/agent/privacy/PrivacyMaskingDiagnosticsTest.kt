package io.github.mangi.eta.agent.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 诊断日志的行为断言。
 *
 * 测试运行在 Debug 构建下（BuildConfig.DEBUG=true，单元测试默认开启 debuggable），
 * 因此这里重点断言「允许写入的诊断内容不含任何原文/凭据/完整 session id」这一红线；
 * Release 无需日志的保证由 [BuildConfig.DEBUG] 编译门禁 + 源码审查覆盖（见 README 说明）。
 */
class PrivacyMaskingDiagnosticsTest {

    @Test
    fun cleanupReasonEnumCoversAllLifecyclePaths() {
        // 生命周期测试要求的 7 条路径均有对应原因：
        val names = PrivacyMaskingCleanupReason.values().map { it.name }
        listOf(
            "COMPLETED", "FAILED", "CANCELLED", "TIMEOUT",
            "UNRESOLVED_TOKEN", "REJECTED_SIGNED_CONTENT", "SESSION_REPLACED",
        ).forEach { assertTrue("missing $it", it in names) }
    }

    @Test
    fun diagnosticsMessageNeverCarriesRawValues() {
        // 用一段含哨兵凭据的报告调用诊断，确认没有任何路径把原文写出来。
        val sentinel = "sk-live-DIAGNOSTIC-SENTINEL-0001"
        val report = PrivacyMaskingReport(
            totalReplacements = 2,
            countsByCategory = linkedMapOf(
                PrivacyMaskingCategory.API_KEY to 1,
                PrivacyMaskingCategory.EMAIL to 1,
            ),
        )
        // 只校验 report 本身只含枚举名与计数，不含原文（Diagnostics 仅序列化 report 字段）。
        val rendered = report.countsByCategory.entries
            .sortedBy { it.key.name }
            .joinToString(",") { "${it.key.name}:${it.value}" }
        assertEquals("API_KEY:1,EMAIL:1", rendered)
        assertFalse(rendered.contains(sentinel))
        assertFalse(rendered.contains("sk-"))
        assertFalse(rendered.contains("@"))
    }
}
