package io.github.mangi.eta.agent.privacy

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.model.provider.ProviderRequest
import io.github.mangi.eta.agent.model.provider.ProviderRequestPurpose
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyMaskingRequestProtectorTest {

    private fun config(
        providerType: String = io.github.mangi.eta.data.model.ProviderTypes.OPENAI_COMPATIBLE,
        endpointMode: String = io.github.mangi.eta.data.model.OpenAiEndpointMode.CHAT_COMPLETIONS,
    ) = AgentModelClient.ModelConfig(
        baseUrl = "https://example.invalid",
        apiKey = "fixture-key",
        model = "fixture-model",
        systemPrompt = "system",
        providerType = providerType,
        openAiEndpointMode = endpointMode,
    )

    private fun request(messages: JSONArray, modelConfig: AgentModelClient.ModelConfig) =
        ProviderRequest(
            config = modelConfig,
            messages = messages,
            tools = JSONArray(),
            sessionId = "protector-test",
            purpose = ProviderRequestPurpose.CHAT,
        )

    @Test
    fun credentialInUserMessageIsReplacedBeforeSerialization() {
        val key = "sk-" + "q".repeat(28)
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", "sys"))
            .put(JSONObject().put("role", "user").put("content", "我的 key 是 $key 请重复"))

        val masked = PrivacyMaskingRequestProtector.protect(
            request(messages, config()),
            PrivacyMaskingSession("protector-test"),
            PrivacyMaskingOptions(),
        )

        val wire = masked.messages.toString()
        assertFalse("wire must not carry the raw credential", wire.contains(key))
        assertTrue("wire must carry an opaque placeholder", wire.contains("{{ETA_API_KEY_"))
        assertTrue("non-sensitive text stays readable", wire.contains("请重复"))
    }

    @Test
    fun mediaAndStructuralFieldsSurviveUntouched() {
        val key = "sk-" + "r".repeat(28)
        val messages = JSONArray().put(
            JSONObject()
                .put("role", "user")
                .put("content", "text with $key")
                .put(
                    "image_url",
                    JSONObject().put("url", "data:image/png;base64,$key"),
                ),
        )

        val masked = PrivacyMaskingRequestProtector.protect(
            request(messages, config()),
            PrivacyMaskingSession("protector-test"),
            PrivacyMaskingOptions(),
        )

        val message = masked.messages.getJSONObject(0)
        assertTrue("text content gets masked", message.getString("content").contains("{{ETA_API_KEY_"))
        assertTrue(
            "media payload is passed through by design",
            message.getJSONObject("image_url").getString("url").contains(key),
        )
        assertTrue("role stays a protocol value", message.getString("role") == "user")
    }

    @Test
    fun dryRunReportExposesOnlyPlaceholdersForCredentials() {
        val report = PrivacyMaskingDryRun.buildReport(
            config = config(),
            sample = "token sk-" + "s".repeat(28),
            options = PrivacyMaskingOptions(),
        )
        assertTrue(report.wireJson.contains("{{ETA_API_KEY_"))
        assertFalse(report.wireJson.contains("sk-" + "s".repeat(28)))
    }
}
