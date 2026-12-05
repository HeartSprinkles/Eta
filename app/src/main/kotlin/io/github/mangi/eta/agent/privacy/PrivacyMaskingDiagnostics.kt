package io.github.mangi.eta.agent.privacy

import io.github.mangi.eta.BuildConfig
import io.github.mangi.eta.core.safeLogType

/**
 * 仅 Debug 生效的集中式脱敏诊断日志。
 *
 * 使用编译期 `BuildConfig.DEBUG` 门禁：Release 构建下整段调用被剥离。允许记录的只有
 * 用途、类别与计数、结果和清理原因；绝不记录用户原文、原始凭据、完整 JSON、
 * 占位符映射、自定义词/正则内容、完整 session ID 或异常消息原文（异常只记类型）。
 */
internal object PrivacyMaskingDiagnostics {

    fun onRequest(purpose: PrivacyMaskingPurpose, report: PrivacyMaskingReport) {
        if (!BuildConfig.DEBUG) return
        if (report.totalReplacements <= 0) return
        val categories = report.countsByCategory.entries
            .sortedBy { it.key.name }
            .joinToString(",") { "${it.key.name}:${it.value}" }
        io.github.mangi.eta.core.AndroidAgentLogger.debug {
            "privacy request=${purpose.name} categories=$categories"
        }
    }

    fun onResult(outcome: PrivacyMaskingOutcome) {
        if (!BuildConfig.DEBUG) return
        io.github.mangi.eta.core.AndroidAgentLogger.debug {
            "privacy result=${outcome.name}"
        }
    }

    fun onSessionCleanup(reason: PrivacyMaskingCleanupReason) {
        if (!BuildConfig.DEBUG) return
        io.github.mangi.eta.core.AndroidAgentLogger.debug {
            "privacy session_cleanup reason=${reason.name}"
        }
    }

    /** 只记录异常类型名，绝不记录异常消息（可能含原文片段）。 */
    fun onFailure(throwable: Throwable) {
        if (!BuildConfig.DEBUG) return
        io.github.mangi.eta.core.AndroidAgentLogger.debug {
            "privacy failure type=${throwable.safeLogType()}"
        }
    }
}

/** 会话清理原因，用于诊断日志。 */
enum class PrivacyMaskingCleanupReason {
    COMPLETED,
    FAILED,
    CANCELLED,
    TIMEOUT,
    UNRESOLVED_TOKEN,
    REJECTED_SIGNED_CONTENT,
    SESSION_REPLACED,
}
