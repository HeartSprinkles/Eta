package io.github.mangi.eta.agent.privacy

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TextPrivacyMaskingTest {

    @Test
    fun apiKeyIsMaskedStablyAndRestored() {
        val masking = PrivacyMaskingSession("conversation-1")
        val key = "sk-" + "a".repeat(32)
        val options = PrivacyMaskingOptions()
        val first = masking.redactText("key=$key", options)
        assertFalse(first.text.contains(key))
        assertTrue(first.text.contains("{{ETA_API_KEY_"))
        val token = TOKEN_ALL.find(first.text)?.value ?: fail("missing token").let { "" }
        assertTrue(token.isNotEmpty())
        assertTrue(masking.redactText("again $key", options).text.contains(token))
        assertEquals("key=$key", masking.restoreText(first.text))
    }

    @Test
    fun personalDataIsOptInAndAllowTermsWin() {
        val masking = PrivacyMaskingSession("conversation-2")
        val email = "alice@example.com"
        val phone = "+8613800138000"
        val original = "mail $email or call $phone"
        assertEquals(original, masking.redactText(original, PrivacyMaskingOptions()).text)

        val masked = masking.redactText(
            original,
            PrivacyMaskingOptions(personalDataEnabled = true, allowTerms = listOf(email)),
        ).text
        assertTrue(masked.contains(email))
        assertFalse(masked.contains(phone))
        assertTrue(masked.contains("{{ETA_CN_PHONE_"))
    }

    @Test
    fun customTermsAndBoundedRegexAreApplied() {
        val masking = PrivacyMaskingSession("conversation-3")
        val result = masking.redactText(
            "Use Nightjar with acct=ABCD123456",
            PrivacyMaskingOptions(
                credentialsEnabled = false,
                customTerms = listOf("Nightjar"),
                customRegexes = listOf("ABCD[0-9]{6}"),
            ),
        )
        assertFalse(result.text.contains("Nightjar"))
        assertFalse(result.text.contains("ABCD123456"))
        assertEquals(2, result.replacedCount)
    }

    @Test
    fun unsafeCustomRegexFailsClosed() {
        val masking = PrivacyMaskingSession("conversation-4")
        try {
            masking.redactText("anything", PrivacyMaskingOptions(customRegexes = listOf("(a+)+$")))
            fail("unbounded custom regex must be rejected")
        } catch (_: PrivacyMaskingException) {
            // 预期：非法规则直接失败，不退回明文发送。
        }
    }

    @Test
    fun jsonMasksTextButKeepsStructureAndMedia() {
        val masking = PrivacyMaskingSession("conversation-5")
        val key = "sk-" + "b".repeat(32)
        val source = JSONObject()
            .put("role", "user")
            .put("content", "use $key")
            .put("image_url", JSONObject().put("url", "data:image/png;base64,$key"))
            .put(
                "tool_calls",
                JSONArray().put(
                    JSONObject()
                        .put("id", "call-1")
                        .put(
                            "function",
                            JSONObject()
                                .put("name", "run_command")
                                .put("arguments", "{\"command\":\"echo $key\"}"),
                        ),
                ),
            )

        val masked = masking.redactJson(source, PrivacyMaskingOptions()) as JSONObject
        assertEquals("user", masked.getString("role"))
        assertFalse(masked.getString("content").contains(key))
        assertTrue(masked.getJSONObject("image_url").getString("url").contains(key))
        assertEquals(
            "run_command",
            masked.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"),
        )
        val maskedArguments = masked.getJSONArray("tool_calls").getJSONObject(0)
            .getJSONObject("function").getString("arguments")
        assertFalse(maskedArguments.contains(key))

        val restored = masking.restoreJson(masked) as JSONObject
        assertTrue(restored.getString("content").contains(key))
        assertTrue(restored.getJSONObject("image_url").getString("url").contains(key))
        assertTrue(
            restored.getJSONArray("tool_calls").getJSONObject(0)
                .getJSONObject("function").getString("arguments").contains(key),
        )
    }

    @Test
    fun signedProviderStateWithSensitiveTextIsRejected() {
        val masking = PrivacyMaskingSession("conversation-6")
        val key = "sk-" + "c".repeat(32)
        val signed = JSONObject()
            .put("type", "thinking")
            .put("thinking", "internal reasoning about $key")
            .put("signature", "opaque-signature")
        try {
            masking.redactJson(signed, PrivacyMaskingOptions())
            fail("signed content containing a credential must block the request")
        } catch (_: PrivacyMaskingException) {
            // 预期：签名绑定内容不能安全改写，也不能原样外发。
        }
    }

    @Test
    fun signedProviderStateWithoutSensitiveTextPassesThrough() {
        val masking = PrivacyMaskingSession("conversation-7")
        val signed = JSONObject()
            .put("type", "thinking")
            .put("thinking", "plain reasoning")
            .put("signature", "opaque-signature")
        val masked = masking.redactJson(signed, PrivacyMaskingOptions()) as JSONObject
        assertEquals("plain reasoning", masked.getString("thinking"))
        assertEquals("opaque-signature", masked.getString("signature"))
    }

    @Test
    fun streamRestorerRebuildsTokenSplitAcrossDeltas() {
        val masking = PrivacyMaskingSession("conversation-8")
        val secret = "ghp_" + "x".repeat(30)
        val token = masking.redactText(secret, PrivacyMaskingOptions()).text
        assertTrue(token.startsWith("{{ETA_"))

        val restorer = PrivacyStreamRestorer(masking)
        val split = token.length / 2
        val out = StringBuilder()
        out.append(restorer.feed("text#0", "prefix "))
        out.append(restorer.feed("text#0", token.substring(0, split)))
        out.append(restorer.feed("text#0", token.substring(split)))
        out.append(restorer.finish("text#0"))
        assertEquals("prefix $secret", out.toString())
    }

    @Test
    fun unknownTokenIsReportedAsUnresolved() {
        val masking = PrivacyMaskingSession("conversation-9")
        assertTrue(masking.hasUnresolvedTokens("value {{ETA_API_KEY_0123456789abcdef0123456789abcdef}}"))
        val masked = masking.redactText("key " + "sk-" + "d".repeat(32), PrivacyMaskingOptions()).text
        assertFalse(masking.hasUnresolvedTokens(masked))
    }

    @Test
    fun clearDropsLiveMappings() {
        val masking = PrivacyMaskingSession("conversation-10")
        val masked = masking.redactText("key " + "sk-" + "e".repeat(32), PrivacyMaskingOptions()).text
        assertFalse(masking.hasUnresolvedTokens(masked))
        masking.clear()
        assertTrue(masking.hasUnresolvedTokens(masked))
    }
}

private val TOKEN_ALL = Regex("\\{\\{ETA_[A-Z0-9_]+_[0-9a-f]{32}}}")
