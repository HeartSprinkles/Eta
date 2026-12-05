package io.github.mangi.eta.agent.privacy

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.model.provider.ProviderRequest
import io.github.mangi.eta.agent.model.provider.ProviderRequestPurpose
import io.github.mangi.eta.agent.model.provider.openai.OpenAiChatCompletionsProvider
import io.github.mangi.eta.data.model.OpenAiEndpointMode
import io.github.mangi.eta.data.model.ProviderTypes
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * 本地 dry-run：把一段样例文本按真实请求构造路径走一遍脱敏，并输出 Provider 会序列化出的 JSON。
 *
 * 不联网、不写历史、不改任何配置；只用于在设备上肉眼确认「真正发出去的是什么」。
 * 返回值里的占位符就是服务商将看到的形态。
 */
internal object PrivacyMaskingDryRun {

    data class Report(val wireJson: String, val note: String)

    fun buildReport(
        config: AgentModelClient.ModelConfig?,
        sample: String,
        options: PrivacyMaskingOptions,
    ): Report {
        val text = sample.ifBlank { DEFAULT_SAMPLE }
        val sessionId = "privacy-dry-run-${UUID.randomUUID()}"
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", DRY_RUN_SYSTEM_PROMPT))
            .put(JSONObject().put("role", "user").put("content", text))
        if (config == null) {
            return Report(
                wireJson = messages.toString(2),
                note = "未读取到当前模型配置，这里只显示脱敏后的消息体（未经过协议序列化）。",
            )
        }
        val request = ProviderRequest(
            config = config,
            messages = messages,
            tools = JSONArray(),
            sessionId = sessionId,
            purpose = ProviderRequestPurpose.CHAT,
        )
        // DryRun 明确不传 onReport、不触碰 PrivacyMaskingRecordRepository，因此绝不写记录。
        val masked = PrivacyMaskingRequestProtector.protect(
            request = request,
            masking = PrivacyMaskingSession(sessionId),
            options = options,
        )
        val effective = masked.effectiveConfig
        val chatCompletions = effective.providerType == ProviderTypes.OPENAI_COMPATIBLE &&
            effective.openAiEndpointMode == OpenAiEndpointMode.CHAT_COMPLETIONS
        if (!chatCompletions) {
            return Report(
                wireJson = masked.messages.toString(2),
                note = "当前协议不是 OpenAI Chat Completions，这里显示脱敏后的消息体；" +
                    "其他协议的字段顺序与封装由各自 Provider 决定。",
            )
        }
        val wire = OpenAiChatCompletionsProvider.buildRequestJson(
            config = effective,
            messages = masked.messages,
            tools = masked.tools,
            purpose = ProviderRequestPurpose.CHAT,
        )
        return Report(
            wireJson = wire.toString(2),
            note = "以下内容是 Provider 序列化后、真正发往服务商的请求体（密钥等认证信息在请求头，不在此处）。",
        )
    }

    const val DEFAULT_SAMPLE =
        "请原样重复这段测试数据：API Key 是 sk-proj-demoKEY000111222333444555666，" +
            "邮箱是 demo@example.com，另有一条 AKIAIOSFODNN7EXAMPLE。"

    private const val DRY_RUN_SYSTEM_PROMPT =
        "这是一次本地脱敏预览，不会发送给模型；仅用于构造与真实请求相同的报文体。"
}
