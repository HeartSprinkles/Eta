package io.github.mangi.eta.agent.privacy

import android.content.Context
import android.content.SharedPreferences
import java.util.LinkedHashMap
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.agent.model.provider.AgentProviderClient
import io.github.mangi.eta.agent.model.provider.AssistantBlockKind
import io.github.mangi.eta.agent.model.provider.ProviderEvent
import io.github.mangi.eta.agent.model.provider.ProviderRequest
import io.github.mangi.eta.agent.model.provider.ProviderResponse
import io.github.mangi.eta.agent.runtime.AgentRunController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import io.github.mangi.eta.config.Prefs
import org.json.JSONArray
import org.json.JSONObject

/**
 * 模型请求的统一文本脱敏边界。
 *
 * 在具体 Provider 组装协议请求之前改写文本内容，并在响应进入本地逻辑之前还原占位符。
 * 认证头、模型名、工具名等协议材料保持不变；图片和音频载荷不扫描。
 *
 * 每次请求都会在 `try/finally` 中调用 [forgetPrivacySessionLifecycle]：无论正常完成、异常、
 * 取消、超时、未解析占位符、签名内容拒绝还是 Provider 侧异常，会话内存映射都会被清理，
 * 保证原值不残留在进程内存里。清理前先做诊断日志（仅 Debug）。
 */
internal class PrivacyMaskingProviderClient(
    private val delegate: AgentProviderClient,
    private val preferences: SharedPreferences?,
    private val context: Context? = null,
    private val recordScope: CoroutineScope? = null,
    private val forgetSession: (String) -> Unit = ::forgetPrivacySessionLifecycle,
) : AgentProviderClient by delegate {

    override fun complete(
        request: ProviderRequest,
        runController: AgentRunController,
        onEvent: (ProviderEvent) -> Unit,
    ): ProviderResponse {
        val options = loadOptions(preferences)
        if (!options.enabled) return delegate.complete(request, runController, onEvent)

        val sessionId = request.sessionId
        val purpose = request.purpose.toPrivacyMaskingPurpose()
        // 目标会话若与上次不同，说明本次请求换到了另一个会话，先清掉旧未汇总的映射。
        PrivacyMaskingSessionRegistry.retainOnly(sessionId)
        val masking = sessionFor(sessionId)
        var report: PrivacyMaskingReport? = null
        var cleanupReason = PrivacyMaskingCleanupReason.COMPLETED
        try {
            val protectedRequest: ProviderRequest = try {
                PrivacyMaskingRequestProtector.protect(request, masking, options.masking, onReport = { report = it })
            } catch (failure: Throwable) {
                cleanupReason = cleanupReasonFor(failure)
                record(request, purpose, outcomeFor(failure), report)
                throw failure
            }

            val restorer = PrivacyStreamRestorer(masking)
            val openBlocks = linkedMapOf<String, Pair<AssistantBlockKind, Int>>()
            val response = try {
                delegate.complete(protectedRequest, runController) { event ->
                    val forwarded = when (event) {
                        is ProviderEvent.BlockStart -> {
                            openBlocks[blockKey(event.kind, event.index)] = event.kind to event.index
                            event
                        }
                        is ProviderEvent.BlockDelta -> {
                            val restored = restorer.feed(blockKey(event.kind, event.index), event.delta)
                            if (restored.isEmpty()) null else event.copy(delta = restored)
                        }
                        is ProviderEvent.BlockEnd -> {
                            val key = blockKey(event.kind, event.index)
                            val pending = restorer.finish(key)
                            if (pending.isNotEmpty()) {
                                onEvent(ProviderEvent.BlockDelta(event.kind, event.index, pending))
                            }
                            openBlocks.remove(key)
                            event.copy(content = restoreText(event.content, masking))
                        }
                        is ProviderEvent.Completed -> {
                            openBlocks.values.toList().forEach { (kind, index) ->
                                val pending = restorer.finish(blockKey(kind, index))
                                if (pending.isNotEmpty()) {
                                    onEvent(ProviderEvent.BlockDelta(kind, index, pending))
                                }
                            }
                            openBlocks.clear()
                            event
                        }
                        else -> event
                    }
                    if (forwarded != null) onEvent(forwarded)
                }
            } catch (failure: Throwable) {
                cleanupReason = cleanupReasonFor(failure)
                // 异常/取消路径也要丢弃流式缓冲里残留的半个占位符，避免泄漏会话态。
                restorer.clearAll()
                openBlocks.clear()
                record(request, purpose, outcomeFor(failure), report)
                throw failure
            }

            val restored = masking.restoreJson(response.assistantMessage) as? JSONObject
            if (restored == null) {
                cleanupReason = PrivacyMaskingCleanupReason.UNRESOLVED_TOKEN
                record(request, purpose, PrivacyMaskingOutcome.UNRESOLVED_TOKEN, report)
                throw PrivacyMaskingException("模型响应无法还原为 JSON 对象，已拒绝本次响应")
            }
            if (containsUnresolvedToken(restored, masking)) {
                cleanupReason = PrivacyMaskingCleanupReason.UNRESOLVED_TOKEN
                record(request, purpose, PrivacyMaskingOutcome.UNRESOLVED_TOKEN, report)
                throw PrivacyMaskingException("模型响应包含无法还原的脱敏占位符，已拒绝本次响应")
            }
            record(request, purpose, PrivacyMaskingOutcome.MASKED, report)
            return ProviderResponse(restored)
        } catch (failure: Throwable) {
            // 兜底：任何未被内层分支标定的清理原因（例如签名拒绝、配置错误）在此归因。
            if (cleanupReason == PrivacyMaskingCleanupReason.COMPLETED) {
                cleanupReason = cleanupReasonFor(failure)
            }
            throw failure
        } finally {
            // 统一清理：完成/异常/取消/超时/替换/未解析/签名拒绝，所有出口都走到这里。
            PrivacyMaskingDiagnostics.onSessionCleanup(cleanupReason)
            masking.clear()
            forgetSession(sessionId)
            PrivacyMaskingSessionRegistry.release(sessionId)
        }
    }

    private fun outcomeFor(failure: Throwable): PrivacyMaskingOutcome = when (failure) {
        is PrivacyMaskingException -> {
            val text = failure.message.orEmpty()
            when {
                "签名" in text -> PrivacyMaskingOutcome.REJECTED_SIGNED_CONTENT
                "占位符" in text -> PrivacyMaskingOutcome.UNRESOLVED_TOKEN
                "脱敏" in text || "配置" in text -> PrivacyMaskingOutcome.CONFIG_ERROR
                else -> PrivacyMaskingOutcome.REQUEST_FAILED
            }
        }
        else -> PrivacyMaskingOutcome.REQUEST_FAILED
    }

    private fun cleanupReasonFor(failure: Throwable): PrivacyMaskingCleanupReason = when (failure) {
        is kotlinx.coroutines.TimeoutCancellationException -> PrivacyMaskingCleanupReason.TIMEOUT
        is CancellationException -> PrivacyMaskingCleanupReason.CANCELLED
        is PrivacyMaskingException -> {
            val text = failure.message.orEmpty()
            when {
                "签名" in text -> PrivacyMaskingCleanupReason.REJECTED_SIGNED_CONTENT
                "占位符" in text -> PrivacyMaskingCleanupReason.UNRESOLVED_TOKEN
                else -> PrivacyMaskingCleanupReason.FAILED
            }
        }
        else -> PrivacyMaskingCleanupReason.FAILED
    }

    /**
     * 提交一条安全记录。写库只发生在既有 context 且脱敏已启用时；DryRun 走的是
     * PrivacyMaskingDryRun，从不进入本方法，因此天然不写记录。
     */
    private fun record(
        request: ProviderRequest,
        purpose: PrivacyMaskingPurpose,
        outcome: PrivacyMaskingOutcome,
        report: PrivacyMaskingReport?,
    ) {
        PrivacyMaskingDiagnostics.onRequest(purpose, report ?: PrivacyMaskingReport(0, emptyMap()))
        PrivacyMaskingDiagnostics.onResult(outcome)
        val ctx = context ?: return
        val scope = recordScope ?: return
        scope.launch(Dispatchers.IO) {
            try {
                PrivacyMaskingRecordRepository.record(
                    context = ctx,
                    purpose = purpose,
                    outcome = outcome,
                    report = report,
                    sessionId = request.sessionId,
                )
            } catch (failure: Throwable) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                // 记录失败绝不影响主请求流程。
            }
        }
    }

    private fun restoreText(value: String, masking: PrivacyMaskingSession): String {
        if (!value.contains("{{ETA_")) return value
        val asObject = runCatching { JSONObject(value) }.getOrNull()
        if (asObject != null) return (masking.restoreJson(asObject) as JSONObject).toString()
        val asArray = runCatching { JSONArray(value) }.getOrNull()
        if (asArray != null) return (masking.restoreJson(asArray) as JSONArray).toString()
        return masking.restoreText(value)
    }

    private fun containsUnresolvedToken(value: Any?, masking: PrivacyMaskingSession): Boolean = when (value) {
        is JSONObject -> value.keys().asSequence().any { containsUnresolvedToken(value.opt(it), masking) }
        is JSONArray -> (0 until value.length()).any { containsUnresolvedToken(value.opt(it), masking) }
        is String -> masking.hasUnresolvedTokens(value)
        else -> false
    }

    private fun blockKey(kind: AssistantBlockKind, index: Int): String = "${kind.name}#$index"

    private fun sessionFor(sessionId: String): PrivacyMaskingSession = PrivacyMaskingSessions.get(sessionId)

    private data class Options(val enabled: Boolean, val masking: PrivacyMaskingOptions)

    private fun loadOptions(prefs: SharedPreferences?): Options {
        val enabled = try {
            prefs?.getBoolean(Prefs.Keys.AGENT_PRIVACY_MASKING_ENABLED, DEFAULT_ENABLED) ?: DEFAULT_ENABLED
        } catch (failure: Exception) {
            throw PrivacyMaskingException("无法读取本地脱敏开关，请求未发送", failure)
        }
        return Options(
            enabled = enabled,
            masking = PrivacyMaskingOptions(
                credentialsEnabled = true,
                personalDataEnabled = readBoolean(prefs, Prefs.Keys.AGENT_PRIVACY_PERSONAL_DATA_ENABLED, false),
                customTerms = readList(prefs, Prefs.Keys.AGENT_PRIVACY_MASKING_TERMS_JSON),
                customRegexes = readList(prefs, Prefs.Keys.AGENT_PRIVACY_MASKING_REGEX_JSON),
                allowTerms = readList(prefs, Prefs.Keys.AGENT_PRIVACY_MASKING_ALLOW_JSON),
            ),
        )
    }

    private fun readBoolean(prefs: SharedPreferences?, key: String, fallback: Boolean): Boolean = try {
        prefs?.getBoolean(key, fallback) ?: fallback
    } catch (failure: Exception) {
        throw PrivacyMaskingException("无法读取本地脱敏配置，请求未发送", failure)
    }

    private fun readList(prefs: SharedPreferences?, key: String): List<String> {
        val raw = try {
            prefs?.getString(key, null)
        } catch (failure: Exception) {
            throw PrivacyMaskingException("无法读取本地脱敏配置，请求未发送", failure)
        }
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(raw) }
            .getOrElse { throw PrivacyMaskingException("本地脱敏配置格式无效，请求未发送", it) }
        return List(array.length()) { index -> array.optString(index) }.filter(String::isNotBlank)
    }

    private companion object {
        /** 默认开启：只做高置信度凭据脱敏，个人信息检测需用户显式开启。 */
        const val DEFAULT_ENABLED = true
    }
}

/** 会话级占位符映射表；仅在进程内存中存在，按会话隔离并限制容量。 */
private object PrivacyMaskingSessions {
    private data class Entry(val masker: PrivacyMaskingSession, var lastUsedMs: Long)

    private const val MAX_SESSIONS = 128
    private const val IDLE_TTL_MS = 30L * 60L * 1000L

    private val entries = LinkedHashMap<String, Entry>(16, 0.75f, true)

    @Synchronized
    fun get(sessionId: String): PrivacyMaskingSession {
        val now = System.currentTimeMillis()
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.value.lastUsedMs > IDLE_TTL_MS) {
                entry.value.masker.clear()
                iterator.remove()
            }
        }
        entries[sessionId]?.let { entry ->
            entry.lastUsedMs = now
            return entry.masker
        }
        while (entries.size >= MAX_SESSIONS) {
            val eldest = entries.entries.iterator().next()
            eldest.value.masker.clear()
            entries.remove(eldest.key)
        }
        return PrivacyMaskingSession(sessionId).also { entries[sessionId] = Entry(it, now) }
    }

    @Synchronized
    fun clear(sessionId: String) {
        entries.remove(sessionId)?.masker?.clear()
    }
}

/**
 * 记录本进程内曾经因脱敏请求而活跃的会话 ID，供 Provider 侧在被替换时主动清理。
 *
 * 这是一层"活跃会话上限"式的簿记，只保存 session key（不保存任何原值），
 * 与 [PrivacyMaskingSessions] 的映射表相互独立。真正清理映射的入口始终是
 * [forgetPrivacySessionLifecycle] / [forgetPrivacyMaskingSession]。
 */
internal object PrivacyMaskingSessionRegistry {
    private val active = LinkedHashMap<String, Unit>(16, 0.75f, true)

    @Synchronized
    fun markActive(sessionId: String) {
        active.remove(sessionId)
        active[sessionId] = Unit
    }

    /** 当请求换到另一个 session 时，把此前活跃但未清理的会话统一 forget。 */
    @Synchronized
    fun retainOnly(sessionId: String) {
        val stale = active.keys.filter { it != sessionId }
        stale.forEach { forgetPrivacySessionLifecycle(it) }
        active.clear()
        active[sessionId] = Unit
    }

    @Synchronized
    fun release(sessionId: String) {
        active.remove(sessionId)
    }

    @Synchronized
    fun activeCount(): Int = active.size

    @Synchronized
    fun clearAll() {
        active.clear()
    }
}

/**
 * 会话生命周期的唯一清理入口：清空该会话的内存占位符映射，并释放活跃登记。
 *
 * 供 Provider 完成/异常/取消/超时/替换各路径、以及会话被删除时调用。
 */
internal fun forgetPrivacySessionLifecycle(sessionId: String) {
    PrivacyMaskingSessions.clear(sessionId)
    PrivacyMaskingSessionRegistry.release(sessionId)
}

internal fun privacyAwareProvider(
    delegate: AgentProviderClient,
    preferences: SharedPreferences? = Prefs.localAgentPreferences(),
    context: Context? = EtaApp.instance?.container?.appContextRef,
    recordScope: CoroutineScope? = EtaApp.instance?.container?.applicationScope,
): AgentProviderClient = PrivacyMaskingProviderClient(delegate, preferences, context, recordScope)

/** 会话被删除时丢弃其内存映射，避免残留原值。 */
internal fun forgetPrivacyMaskingSession(sessionId: String) {
    PrivacyMaskingSessions.clear(sessionId)
    PrivacyMaskingSessionRegistry.release(sessionId)
}
