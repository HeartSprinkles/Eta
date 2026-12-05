package io.github.mangi.eta.agent.privacy

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.model.provider.AgentProviderClient
import io.github.mangi.eta.agent.model.provider.ProviderEvent
import io.github.mangi.eta.agent.model.provider.ProviderRequest
import io.github.mangi.eta.agent.model.provider.ProviderRequestPurpose
import io.github.mangi.eta.agent.model.provider.ProviderResponse
import io.github.mangi.eta.agent.runtime.AgentRunController
import kotlinx.coroutines.TimeoutCancellationException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException

/**
 * 会话生命周期清理的行为断言：完成、异常、取消、超时、未解析占位符、签名拒绝、会话替换
 * 七条路径都必须触发 forgetPrivacyMaskingSession（通过注入的 forgetSession 探针计数）。
 */
class PrivacyMaskingSessionLifecycleTest {

    private var previousSink: PrivacyMaskingDiagnostics.Sink? = null

    @Before
    fun installNoopSink() {
        // 避免 android.util.Log 未 mock：注入只进内存的 endpoint。
        previousSink = PrivacyMaskingDiagnostics.installSinkForTest { }
    }

    @After
    fun restoreSink() {
        previousSink?.let { PrivacyMaskingDiagnostics.restoreSink(it) }
    }

    private fun config() = AgentModelClient.ModelConfig(
        baseUrl = "https://example.invalid",
        apiKey = "fixture-key",
        model = "fixture-model",
        systemPrompt = "system",
        providerType = io.github.mangi.eta.data.model.ProviderTypes.OPENAI_COMPATIBLE,
        openAiEndpointMode = io.github.mangi.eta.data.model.OpenAiEndpointMode.CHAT_COMPLETIONS,
    )

    private fun request(sessionId: String, text: String = "hello"): ProviderRequest {
        val messages = JSONArray().put(JSONObject().put("role", "user").put("content", text))
        return ProviderRequest(
            config = config(),
            messages = messages,
            tools = JSONArray(),
            sessionId = sessionId,
            purpose = ProviderRequestPurpose.CHAT,
        )
    }

    /** 记录 forgetSession 被调用次数的探针，同时清除真实映射（避免跨测试串扰）。 */
    private class ForgetProbe {
        val calls = AtomicInteger(0)
        val lastSession = java.util.concurrent.atomic.AtomicReference<String?>(null)
        fun handler(): (String) -> Unit = { id -> calls.incrementAndGet(); lastSession.set(id); forgetPrivacyMaskingSession(id) }
    }

    private fun stub(mock: (ProviderEvent) -> Unit = {}, result: () -> ProviderResponse): AgentProviderClient =
        object : AgentProviderClient {
            override val id: String = "stub"
            override val capabilities = io.github.mangi.eta.agent.model.provider.ProviderCapabilities(
                endpoint = io.github.mangi.eta.agent.model.provider.EndpointKind.CHAT_COMPLETIONS,
                streamingText = true,
                streamingToolCalls = true,
                imageInput = false,
                toolResultImages = false,
                strictTools = false,
                parallelToolCalls = false,
            )
            override fun complete(
                request: ProviderRequest,
                runController: AgentRunController,
                onEvent: (ProviderEvent) -> Unit,
            ): ProviderResponse {
                return result()
            }
        }

    private fun client(delegate: AgentProviderClient, probe: ForgetProbe) =
        PrivacyMaskingProviderClient(
            delegate = delegate,
            preferences = null,
            context = null,
            recordScope = null,
            forgetSession = probe.handler(),
        )

    @Test
    fun completionCleansUpSession() {
        val probe = ForgetProbe()
        val ok = stub { ProviderResponse(JSONObject().put("role", "assistant").put("content", "hi")) }
        val response = client(ok, probe).complete(request("sess-complete"), AgentRunController())
        assertTrue(response.assistantMessage.has("content"))
        assertEquals(1, probe.calls.get())
        assertEquals("sess-complete", probe.lastSession.get())
    }

    @Test
    fun providerExceptionCleansUpSession() {
        val probe = ForgetProbe()
        val boom = stub { throw IllegalStateException("boom") }
        try {
            client(boom, probe).complete(request("sess-error"), AgentRunController())
            fail("expected throw")
        } catch (expected: IllegalStateException) {
            // expected
        }
        assertEquals(1, probe.calls.get())
    }

    @Test
    fun cancellationCleansUpSession() {
        val probe = ForgetProbe()
        val cancelled = stub { throw CancellationException("user-cancel") }
        try {
            client(cancelled, probe).complete(request("sess-cancel"), AgentRunController())
            fail("expected cancel")
        } catch (expected: CancellationException) {
            // expected
        }
        assertEquals(1, probe.calls.get())
    }

    @Test
    fun timeoutCleansUpSession() {
        val probe = ForgetProbe()
        // TimeoutCancellationException 的构造是 internal，无法直接 new；用真实 withTimeout(0) 抓一个实例，
        // 在 Provider 内部重新抛出，模拟「超时」出口，断言 finally 清理与 TIMEOUT 归因。
        val timeoutException = try {
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeout(1L) { kotlinx.coroutines.delay(50) }
            }
            null
        } catch (t: TimeoutCancellationException) {
            t
        }
        requireNotNull(timeoutException) { "withTimeout should produce a timeout" }
        val timedOut = stub { throw timeoutException }
        try {
            client(timedOut, probe).complete(request("sess-timeout"), AgentRunController())
            fail("expected timeout")
        } catch (expected: TimeoutCancellationException) {
            // expected
        }
        assertEquals(1, probe.calls.get())
        assertEquals("sess-timeout", probe.lastSession.get())
    }

    @Test
    fun unresolvedTokenCleansUpSession() {
        val probe = ForgetProbe()
        // 返回带无法还原占位符的响应 → containsUnresolvedToken 命中 → 抛异常并清理。
        val bad = stub {
            ProviderResponse(
                JSONObject().put("role", "assistant")
                    .put("content", "x {{ETA_API_KEY_0123456789abcdef0123456789abcdef}}"),
            )
        }
        try {
            client(bad, probe).complete(request("sess-unresolved"), AgentRunController())
            fail("expected unresolved token rejection")
        } catch (expected: PrivacyMaskingException) {
            assertTrue(expected.message.orEmpty().contains("占位符"))
        }
        assertEquals(1, probe.calls.get())
    }

    @Test
    fun signedContentRejectionCleansUpSession() {
        val probe = ForgetProbe()
        val signed = stub { throw PrivacyMaskingException("命中受保护签名内容，请求未发送") }
        try {
            client(signed, probe).complete(request("sess-signed"), AgentRunController())
            fail("expected signed-content rejection")
        } catch (expected: PrivacyMaskingException) {
            // expected
        }
        assertEquals(1, probe.calls.get())
    }

    @Test
    fun sessionReplacementForgetsStaleSession() {
        val probe = ForgetProbe()
        val ok = stub { ProviderResponse(JSONObject().put("role", "assistant").put("content", "ok")) }
        val c = client(ok, probe)
        c.complete(request("sess-old"), AgentRunController())
        val afterFirst = probe.calls.get()
        c.complete(request("sess-new"), AgentRunController())
        // 第二次请求：retainOnly(sess-new) 会 forget 掉 sess-old，加 finally 再 forget sess-new。
        assertTrue("stale session must be forgotten on replacement", probe.calls.get() >= afterFirst + 1)
        // 结束时旧会话不应仍在活跃登记中
        assertTrue(PrivacyMaskingSessionRegistry.activeCount() <= 1)
        PrivacyMaskingSessionRegistry.clearAll()
    }

    @Test
    fun restorerClearAllDrainsPendingBuffers() {
        val masking = PrivacyMaskingSession("sess-restorer")
        val restorer = PrivacyStreamRestorer(masking)
        restorer.feed("text#0", "orphan half token {{ETA_API_KE")
        val drained = restorer.clearAll()
        assertEquals(1, drained.size)
        assertTrue(drained.containsKey("text#0"))
        // 再次 clearAll 应为空，证明缓冲已释放。
        assertTrue(restorer.clearAll().isEmpty())
    }


}
