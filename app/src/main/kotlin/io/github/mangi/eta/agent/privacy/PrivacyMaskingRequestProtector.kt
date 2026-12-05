package io.github.mangi.eta.agent.privacy

import io.github.mangi.eta.agent.model.provider.ProviderRequest
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject

/**
 * 把发往模型服务商的请求改写成脱敏版本。
 *
 * 独立出来是为了让 Provider 边界、Debug 预览和单元测试使用完全同一段改写逻辑，
 * 避免预览与实际外发内容出现差异。
 */
internal object PrivacyMaskingRequestProtector {

    fun protect(
        request: ProviderRequest,
        masking: PrivacyMaskingSession,
        options: PrivacyMaskingOptions,
        onReport: (PrivacyMaskingReport) -> Unit = {},
    ): ProviderRequest {
        val effective = request.copy(config = request.effectiveConfig, tools = request.effectiveTools)
        val safeMessages = masking.redactJsonTracked(effective.messages, options, onReport) as? JSONArray
            ?: throw PrivacyMaskingException("无法脱敏请求消息，请求未发送")
        val safeTools = masking.redactJson(effective.tools, options) as? JSONArray
            ?: throw PrivacyMaskingException("无法脱敏工具定义，请求未发送")

        val config = effective.config
        val safeExtraBody = if (config.extraBodyJson.isBlank()) {
            config.extraBodyJson
        } else {
            val masked = masking.redactText(config.extraBodyJson, options).text
            runCatching { JSONObject(masked) }
                .getOrElse { throw PrivacyMaskingException("自定义请求体脱敏后不再是合法 JSON，请求未发送", it) }
            masked
        }
        val safeCustomBody = config.customBody.map { body ->
            val maskedText = masking.redactText(body.value.toString(), options).text
            val element = runCatching { Json.parseToJsonElement(maskedText) }
                .getOrElse { throw PrivacyMaskingException("自定义字段脱敏后不再是合法 JSON，请求未发送", it) }
            body.copy(value = element)
        }

        return effective.copy(
            config = config.copy(extraBodyJson = safeExtraBody, customBody = safeCustomBody),
            messages = safeMessages,
            tools = safeTools,
        )
    }
}
