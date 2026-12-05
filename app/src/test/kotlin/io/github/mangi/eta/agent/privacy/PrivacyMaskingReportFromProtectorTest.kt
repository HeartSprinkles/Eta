package io.github.mangi.eta.agent.privacy

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.model.provider.ProviderRequest
import io.github.mangi.eta.agent.model.provider.ProviderRequestPurpose
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 断言由请求保护层生成的报告按类别计数、聚合多种类别，且不含原文。
 */
class PrivacyMaskingReportFromProtectorTest {

    private fun config() = AgentModelClient.ModelConfig(
        baseUrl = "https://example.invalid",
        apiKey = "fixture-key",
        model = "fixture-model",
        systemPrompt = "system",
        providerType = io.github.mangi.eta.data.model.ProviderTypes.OPENAI_COMPATIBLE,
        openAiEndpointMode = io.github.mangi.eta.data.model.OpenAiEndpointMode.CHAT_COMPLETIONS,
    )

    @Test
    fun protectorProducesCategoryCountsWithoutOriginals() {
        val key1 = "sk-" + "a".repeat(28)
        val key2 = "sk-" + "b".repeat(28)
        val mail = "someone@example.com"
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", "sys"))
            .put(
                JSONObject().put("role", "user")
                    .put("content", "keys $key1 and $key2, mail $mail")
            )
        val request = ProviderRequest(
            config = config(),
            messages = messages,
            tools = JSONArray(),
            sessionId = "protector-report",
            purpose = ProviderRequestPurpose.CHAT,
        )
        var report: PrivacyMaskingReport? = null
        PrivacyMaskingRequestProtector.protect(
            request = request,
            masking = PrivacyMaskingSession("protector-report"),
            options = PrivacyMaskingOptions(personalDataEnabled = true),
            onReport = { report = it },
        )
        val captured = requireNotNull(report)
        assertEquals(2, captured.countsByCategory[PrivacyMaskingCategory.API_KEY])
        assertEquals(1, captured.countsByCategory[PrivacyMaskingCategory.EMAIL])
        val rendered = captured.countsByCategory.toString() + captured.totalReplacements
        assertFalse(rendered.contains(key1))
        assertFalse(rendered.contains(mail))
    }
}
