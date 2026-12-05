package io.github.mangi.eta.agent.privacy

import io.github.mangi.eta.BuildConfig
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType

/**
 * 仅 Debug 生效的集中式脱敏诊断日志。
 *
 * 使用编译期 `BuildConfig.DEBUG` 门禁：Release 构建下整段调用被剥离。允许记录的只有
 * 用途、类别与计数、结果和清理原因；绝不记录用户原文、原始凭据、完整 JSON、
 * 占位符映射、自定义词/正则内容、完整 session ID 或异常消息原文（异常只记类型）。
 *
 * 输出经由可替换的 [sink]：默认写 [AndroidAgentLogger.debug]，JVM 单元测试可注入
 * 一个纯内存收集器，从而既不触碰 `android.util.Log`（未 mock 会抛异常），
 * 又能断言 Release 零产出与内容红线。
 */
internal object PrivacyMaskingDiagnostics {

    /** 诊断输出端点；默认写 Android Log，测试可替换。 */
    internal fun interface Sink {
        fun emit(message: String)
    }

    @Volatile
    private var sink: Sink = Sink { AndroidAgentLogger.debug { it } }

    /** 仅测试使用：替换输出端点并在结束时恢复。 */
    internal fun installSinkForTest(replacement: Sink): Sink {
        val previous = sink
        sink = replacement
        return previous
    }

    internal fun restoreSink(previous: Sink) {
        sink = previous
    }

    private fun emit(message: String) {
        if (!BuildConfig.DEBUG) return
        sink.emit(message)
    }

    fun onRequest(purpose: PrivacyMaskingPurpose, report: PrivacyMaskingReport) {
        if (report.totalReplacements <= 0) return
        val categories = report.countsByCategory.entries
            .sortedBy { it.key.name }
            .joinToString(",") { "${it.key.name}:${it.value}" }
        emit("privacy request=${purpose.name} categories=$categories")
    }

    fun onResult(outcome: PrivacyMaskingOutcome) {
        emit("privacy result=${outcome.name}")
    }

    fun onSessionCleanup(reason: PrivacyMaskingCleanupReason) {
        emit("privacy session_cleanup reason=${reason.name}")
    }

    /** 只记录异常类型名，绝不记录异常消息（可能含原文片段）。 */
    fun onFailure(throwable: Throwable) {
        emit("privacy failure type=${throwable.safeLogType()}")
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
