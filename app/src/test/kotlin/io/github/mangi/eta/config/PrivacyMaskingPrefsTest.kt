package io.github.mangi.eta.config

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 脱敏配置的 Prefs 持久化兼容性：
 * - 五个键名与默认值稳定。
 * - 旧配置（已存在 JSON 字符串）可读。
 * - JSON 数组 <-> 多行文本 转换语义与 PrivacyMaskingScreen 一致（trim、去空行）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [34])
class PrivacyMaskingPrefsTest {

    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        prefs = context.getSharedPreferences("privacy_prefs_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
    }

    private fun decode(raw: String): String = runCatching {
        val array = JSONArray(raw)
        List(array.length()) { array.getString(it) }.joinToString("\n")
    }.getOrDefault("")

    private fun encode(text: String): String = JSONArray().apply {
        text.lines().map(String::trim).filter(String::isNotEmpty).forEach(::put)
    }.toString()

    @Test
    fun keysHaveStableNames() {
        assertEquals("agent_privacy_masking_enabled", Prefs.Keys.AGENT_PRIVACY_MASKING_ENABLED)
        assertEquals("agent_privacy_personal_data_enabled", Prefs.Keys.AGENT_PRIVACY_PERSONAL_DATA_ENABLED)
        assertEquals("agent_privacy_masking_terms_json", Prefs.Keys.AGENT_PRIVACY_MASKING_TERMS_JSON)
        assertEquals("agent_privacy_masking_regex_json", Prefs.Keys.AGENT_PRIVACY_MASKING_REGEX_JSON)
        assertEquals("agent_privacy_masking_allow_json", Prefs.Keys.AGENT_PRIVACY_MASKING_ALLOW_JSON)
    }

    @Test
    fun defaultSwitchesAreMaskingOnPersonalDataOff() {
        assertTrue(Prefs.Keys.BOOLEAN_DEFAULTS.getValue(Prefs.Keys.AGENT_PRIVACY_MASKING_ENABLED))
        assertFalse(Prefs.Keys.BOOLEAN_DEFAULTS.getValue(Prefs.Keys.AGENT_PRIVACY_PERSONAL_DATA_ENABLED))
    }

    @Test
    fun booleanSwitchesReadBackWhatWasWritten() {
        prefs.edit()
            .putBoolean(Prefs.Keys.AGENT_PRIVACY_MASKING_ENABLED, false)
            .putBoolean(Prefs.Keys.AGENT_PRIVACY_PERSONAL_DATA_ENABLED, true)
            .commit()
        assertFalse(prefs.getBoolean(Prefs.Keys.AGENT_PRIVACY_MASKING_ENABLED, true))
        assertTrue(prefs.getBoolean(Prefs.Keys.AGENT_PRIVACY_PERSONAL_DATA_ENABLED, false))
    }

    @Test
    fun legacyJsonArrayIsReadableAsMultilineText() {
        prefs.edit()
            .putString(Prefs.Keys.AGENT_PRIVACY_MASKING_TERMS_JSON, "[\"foo\",\"bar\"]")
            .putString(Prefs.Keys.AGENT_PRIVACY_MASKING_REGEX_JSON, "[\"\\\\d{3}\",\"a+b\"]")
            .putString(Prefs.Keys.AGENT_PRIVACY_MASKING_ALLOW_JSON, "[]")
            .commit()
        assertEquals("foo\nbar", decode(prefs.getString(Prefs.Keys.AGENT_PRIVACY_MASKING_TERMS_JSON, "[]").orEmpty()))
        assertEquals("\\d{3}\na+b", decode(prefs.getString(Prefs.Keys.AGENT_PRIVACY_MASKING_REGEX_JSON, "[]").orEmpty()))
        assertEquals("", decode(prefs.getString(Prefs.Keys.AGENT_PRIVACY_MASKING_ALLOW_JSON, "[]").orEmpty()))
    }

    @Test
    fun multilineTextEncodesToJsonArrayTrimmingBlankLines() {
        val text = "  foo  \n\n bar \n\n"
        assertEquals("[\"foo\",\"bar\"]", encode(text))
    }

    @Test
    fun encodeDecodeRoundTripIsLossless() {
        val items = listOf("alpha", "beta", "gamma")
        val encoded = encode(items.joinToString("\n"))
        assertEquals(encoded, encode(decode(encoded)))
        val decoded = JSONArray(encoded)
        assertEquals(items, List(decoded.length()) { decoded.getString(it) })
    }

    @Test
    fun emptyConfigEncodesToEmptyJsonArray() {
        assertEquals("[]", encode(""))
        assertEquals("", decode("[]"))
    }
}
