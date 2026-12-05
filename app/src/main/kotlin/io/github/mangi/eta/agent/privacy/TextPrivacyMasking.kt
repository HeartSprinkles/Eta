package io.github.mangi.eta.agent.privacy

import java.security.SecureRandom
import java.util.LinkedHashMap
import java.util.Locale
import java.util.regex.Pattern
import org.json.JSONArray
import org.json.JSONObject

/**
 * 文本请求脱敏选项。
 *
 * 只处理文本内容；图片、音频等媒体载荷按用户要求默认原样放行。
 */
data class PrivacyMaskingOptions(
    val credentialsEnabled: Boolean = true,
    val personalDataEnabled: Boolean = false,
    val customTerms: List<String> = emptyList(),
    val customRegexes: List<String> = emptyList(),
    val allowTerms: List<String> = emptyList(),
)

data class PrivacyMaskResult(val text: String, val replacedCount: Int)

/** 脱敏配置非法、超出资源上限或命中无法安全改写的签名内容时抛出；调用方必须阻止本次发送。 */
class PrivacyMaskingException(message: String, cause: Throwable? = null) : IllegalArgumentException(message, cause)

/**
 * 请求级可逆占位符映射。
 *
 * 原值只存在于本对象的进程内内存中；同一会话内相同值映射到相同占位符以便复用供应商前缀缓存，
 * 该对象不得持久化、导出或写入日志。
 */
class PrivacyMaskingSession(
    private val sessionId: String,
    private val maxMappings: Int = MAX_MAPPINGS,
) {
    private data class Span(val start: Int, val end: Int, val type: String, val value: String)

    private val random = SecureRandom()
    private val forward = LinkedHashMap<String, String>()
    private val reverse = LinkedHashMap<String, String>()
    private var mappedOriginalChars = 0
    private var hitSink: ((PrivacyMaskingCategory) -> Unit)? = null

    @Synchronized
    fun redactText(text: String, options: PrivacyMaskingOptions): PrivacyMaskResult {
        validate(text, options)
        if (text.isEmpty()) return PrivacyMaskResult(text, 0)
        val spans = collectSpans(text, options)
        if (spans.isEmpty()) return PrivacyMaskResult(text, 0)
        val sorted = spans.sortedWith(compareBy<Span> { it.start }.thenByDescending { it.end - it.start })
        val out = StringBuilder(text.length)
        var cursor = 0
        var count = 0
        for (span in sorted) {
            if (span.start < cursor) continue
            out.append(text, cursor, span.start).append(tokenFor(span.type, span.value))
            PrivacyMaskingCategory.fromInternalType(span.type)?.let { hitSink?.invoke(it) }
            cursor = span.end
            count++
        }
        out.append(text, cursor, text.length)
        return PrivacyMaskResult(out.toString(), count)
    }

    @Synchronized
    fun restoreText(text: String): String {
        validateText(text)
        if (!text.contains(TOKEN_PREFIX)) return text
        val matcher = TOKEN.matcher(text)
        val out = StringBuffer(text.length)
        while (matcher.find()) {
            val original = reverse[matcher.group()] ?: continue
            matcher.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(original))
        }
        matcher.appendTail(out)
        return out.toString()
    }

    /** 递归脱敏结构化请求体中的文本；协议结构字段和媒体载荷保持原值。 */
    fun redactJson(value: Any?, options: PrivacyMaskingOptions): Any? = transform(value, options, restore = false)

    /** 递归还原响应中的占位符；不做任何结构重写。 */
    fun restoreJson(value: Any?): Any? = transform(value, PrivacyMaskingOptions(), restore = true)

    /** 响应里出现无法还原的占位符时说明内容可疑，调用方必须拒绝该响应。 */
    @Synchronized
    fun hasUnresolvedTokens(text: String): Boolean {
        if (!text.contains(TOKEN_PREFIX)) return false
        val matcher = TOKEN.matcher(text)
        while (matcher.find()) if (matcher.group() !in reverse) return true
        return false
    }

    @Synchronized
    fun clear() {
        forward.clear()
        reverse.clear()
        mappedOriginalChars = 0
        hitSink = null
    }

    /**
     * 与 [redactJson] 相同，但顺带在 [block] 执行期间采集命中类别，用于生成不含原文的
     * [PrivacyMaskingReport]。block 返回后立即撤除采集，不残留任何引用。
     */
    @Synchronized
    fun redactJsonTracked(
        value: Any?,
        options: PrivacyMaskingOptions,
        block: (PrivacyMaskingReport) -> Unit,
    ): Any? {
        val counts = LinkedHashMap<PrivacyMaskingCategory, Int>()
        hitSink = { category -> counts[category] = (counts[category] ?: 0) + 1 }
        try {
            return redactJson(value, options)
        } finally {
            hitSink = null
            block(PrivacyMaskingReport(totalReplacements = counts.values.sum(), countsByCategory = counts.toMap()))
        }
    }

    private fun collectSpans(text: String, options: PrivacyMaskingOptions): List<Span> {
        val spans = mutableListOf<Span>()
        if (options.credentialsEnabled) {
            CREDENTIAL_PATTERNS.forEach { (type, pattern) -> find(pattern, text, type, spans, group = 1) }
        }
        options.customRegexes.forEach { raw -> find(compileUserPattern(raw), text, CUSTOM_TYPE, spans, group = 0) }
        if (options.personalDataEnabled) {
            PERSONAL_PATTERNS.forEach { (type, pattern) -> find(pattern, text, type, spans, group = 1) }
        }
        options.customTerms.forEach { term ->
            if (term.isBlank()) return@forEach
            var from = 0
            while (true) {
                val at = text.indexOf(term, from, ignoreCase = true)
                if (at < 0) break
                val end = at + term.length
                if (!isAllowed(text, at, end, options.allowTerms)) {
                    spans += Span(at, end, "TERM", text.substring(at, end))
                }
                from = end
            }
        }
        return spans.filterNot { isAllowed(text, it.start, it.end, options.allowTerms) }
    }

    private fun find(
        pattern: Pattern,
        text: String,
        type: String,
        result: MutableList<Span>,
        group: Int,
    ) {
        val matcher = pattern.matcher(text)
        while (matcher.find()) {
            if (group > matcher.groupCount()) continue
            val start = matcher.start(group)
            val end = matcher.end(group)
            if (start >= 0 && end > start) result += Span(start, end, type, text.substring(start, end))
        }
    }

    private fun isAllowed(text: String, start: Int, end: Int, allowTerms: List<String>): Boolean =
        allowTerms.any { term ->
            term.isNotBlank() && start + term.length == end &&
                text.regionMatches(start, term, 0, term.length, ignoreCase = true)
        }

    private fun transform(value: Any?, options: PrivacyMaskingOptions, restore: Boolean): Any? = when (value) {
        is JSONObject -> transformJsonObject(value, options, restore)
        is JSONArray -> JSONArray().also { result ->
            for (index in 0 until value.length()) result.put(transform(value.opt(index), options, restore))
        }
        is String -> if (restore) restoreText(value) else redactText(value, options).text
        else -> value
    }

    private fun transformJsonObject(value: JSONObject, options: PrivacyMaskingOptions, restore: Boolean): JSONObject {
        if (!restore && containsSignedState(value)) {
            // 签名块由供应商校验完整性；一旦其中含需要脱敏的文本，既不能改写也不能原样发出。
            if (containsMaskableText(value, options)) {
                throw PrivacyMaskingException(
                    "签名绑定的模型内容包含需要脱敏的文本，本次请求未发送；请关闭脱敏或调整上下文后重试",
                )
            }
            return JSONObject(value.toString())
        }
        val isToolDefinition = TOOL_DEFINITION_MARKERS.any { value.has(it) }
        return JSONObject().also { result ->
            val keys = value.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val child = value.opt(key)
                val normalized = key.lowercase(Locale.ROOT)
                val opaque = normalized in OPAQUE_KEYS ||
                    normalized in MEDIA_KEYS ||
                    (normalized == "name" && isToolDefinition)
                result.put(key, if (opaque) child else transform(child, options, restore))
            }
        }
    }

    private fun containsSignedState(value: JSONObject): Boolean {
        val keys = value.keys()
        while (keys.hasNext()) {
            if (keys.next().lowercase(Locale.ROOT) in SIGNED_STATE_KEYS) return true
        }
        return false
    }

    private fun containsMaskableText(value: Any?, options: PrivacyMaskingOptions): Boolean = when (value) {
        is JSONObject -> value.keys().asSequence().any { containsMaskableText(value.opt(it), options) }
        is JSONArray -> (0 until value.length()).any { containsMaskableText(value.opt(it), options) }
        is String -> redactText(value, options).replacedCount > 0
        else -> false
    }

    private fun tokenFor(type: String, value: String): String {
        val key = "$type\u0000$value"
        forward[key]?.let { return it }
        if (maxMappings !in 1..MAX_MAPPINGS ||
            forward.size >= maxMappings ||
            mappedOriginalChars + value.length > MAX_MAPPED_CHARS
        ) {
            throw PrivacyMaskingException("脱敏占位符数量超出本次请求上限，请求未发送")
        }
        val bytes = ByteArray(TOKEN_BYTES)
        var placeholder: String
        do {
            random.nextBytes(bytes)
            placeholder = "$TOKEN_PREFIX${type}_${bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }}$TOKEN_SUFFIX"
        } while (placeholder in reverse)
        forward[key] = placeholder
        reverse[placeholder] = value
        mappedOriginalChars += value.length
        return placeholder
    }

    private fun validate(text: String, options: PrivacyMaskingOptions) {
        validateText(text)
        if (options.customTerms.size > MAX_CUSTOM_TERMS ||
            options.customRegexes.size > MAX_CUSTOM_REGEXES ||
            options.allowTerms.size > MAX_ALLOW_TERMS
        ) {
            throw PrivacyMaskingException("脱敏规则数量超出上限")
        }
        if (options.customTerms.any { it.length > MAX_TERM_LENGTH } ||
            options.allowTerms.any { it.length > MAX_TERM_LENGTH }
        ) {
            throw PrivacyMaskingException("脱敏词过长")
        }
        options.customRegexes.forEach(::compileUserPattern)
    }

    private fun validateText(text: String) {
        if (sessionId.isBlank()) throw PrivacyMaskingException("脱敏会话标识缺失")
        if (text.length > MAX_TEXT_CHARS) throw PrivacyMaskingException("待脱敏文本超出单次处理上限")
    }

    /**
     * 用户自定义正则只接受有界子集：禁止分组、重复与交替，避免灾难性回溯；
     * 非法规则直接失败，绝不退回「原文直发」。
     */
    private fun compileUserPattern(raw: String): Pattern {
        val expression = raw.trim()
        if (expression.isEmpty()) throw PrivacyMaskingException("脱敏正则不能为空")
        if (expression.length > MAX_REGEX_LENGTH) throw PrivacyMaskingException("脱敏正则过长")
        if (expression.any { it in FORBIDDEN_REGEX_CHARS }) throw PrivacyMaskingException("脱敏正则包含不支持的语法")
        if (BACK_REFERENCE.containsMatchIn(expression)) throw PrivacyMaskingException("脱敏正则不支持反向引用")
        val quantifiers = BOUNDED_QUANTIFIER.findAll(expression).toList()
        if (expression.count { it == '{' } != quantifiers.size) throw PrivacyMaskingException("脱敏正则只支持有界重复")
        quantifiers.forEach { match ->
            val bounds = match.value.trim('{', '}')
            val parts = bounds.split(',')
            val upper = parts.lastOrNull()?.trim()?.takeIf(String::isNotEmpty)?.toIntOrNull()
                ?: parts.first().trim().toIntOrNull()
            if (upper == null || upper > MAX_QUANTIFIER) throw PrivacyMaskingException("脱敏正则重复次数过大")
        }
        return try {
            Pattern.compile(expression, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE)
        } catch (failure: Exception) {
            throw PrivacyMaskingException("脱敏正则无效", failure)
        }
    }

    companion object {
        const val MAX_TEXT_CHARS = 1_048_576
        const val MAX_MAPPINGS = 2048
        private const val MAX_MAPPED_CHARS = 128 * 1024
        private const val MAX_CUSTOM_TERMS = 200
        private const val MAX_CUSTOM_REGEXES = 20
        private const val MAX_ALLOW_TERMS = 200
        private const val MAX_TERM_LENGTH = 256
        private const val MAX_REGEX_LENGTH = 256
        private const val MAX_QUANTIFIER = 256
        private const val TOKEN_BYTES = 16
        private const val TOKEN_PREFIX = "{{ETA_"
        private const val TOKEN_SUFFIX = "}}"
        private const val CUSTOM_TYPE = "CUSTOM"

        /**
         * Android 的 java.util.regex 由 ICU 实现，字面量 `}` 必须转义；
         * 而 JVM 单测允许裸 `}`，因此这里必须显式写成 `\}`。
         */
        private val TOKEN = Pattern.compile("\\{\\{ETA_[A-Z0-9_]+_[0-9a-f]{32}\\}\\}")
        private val BACK_REFERENCE = Regex("\\\\[1-9]")
        private val BOUNDED_QUANTIFIER = Regex("\\{\\d+(?:,\\d*)?\\}")
        private val FORBIDDEN_REGEX_CHARS = setOf('*', '+', '?', '(', ')', '|')

        /** 供应商签名/不透明状态字段：不得改写，只能整段放行或拒绝发送。 */
        private val SIGNED_STATE_KEYS = setOf(
            "signature",
            "thoughtsignature",
            "thought_signature",
            "encrypted_content",
            "encryptedcontent",
        )

        /** 协议结构字段：既不是用户文本，也不能被替换。 */
        private val OPAQUE_KEYS = setOf(
            "role", "type", "id", "model", "tool_call_id", "tool_use_id", "call_id",
            "message_id", "index", "status", "mime_type", "media_type", "encoding",
            "cache_control", "stop_reason", "finish_reason",
        )

        /** 媒体载荷：按用户要求默认原样放行。 */
        private val MEDIA_KEYS = setOf(
            "image", "images", "image_url", "input_image", "inline_data",
            "audio", "input_audio", "audio_data", "video", "bytes", "base64", "file_data", "binary_data",
        )

        private val TOOL_DEFINITION_MARKERS = listOf("arguments", "parameters", "input_schema", "inputschema")

        private fun rx(pattern: String) = Pattern.compile(pattern, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE)

        private val CREDENTIAL_PATTERNS = listOf(
            "PRIVATE_KEY" to rx("(-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z0-9 ]*PRIVATE KEY-----)"),
            "JWT" to rx("\\b(eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,})\\b"),
            "BEARER" to rx("\\bBearer\\s+([A-Za-z0-9._~+/=-]{12,})"),
            "API_KEY" to rx(
                "\\b((?:sk-[A-Za-z0-9_-]{12,}|ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}" +
                    "|glpat-[A-Za-z0-9_-]{16,}|AIza[A-Za-z0-9_-]{30,}|xox[baprs]-[A-Za-z0-9-]{10,}" +
                    "|AKIA[A-Z0-9]{16}|ASIA[A-Z0-9]{16}|npm_[A-Za-z0-9]{30,}|pypi-[A-Za-z0-9_-]{20,}))\\b",
            ),
            "SECRET" to rx(
                "(?i)\\b(?:api[_-]?key|access[_-]?token|refresh[_-]?token|client[_-]?secret|password|passwd|secret" +
                    "|credential)\\b\\s*(?:[:=]|\\bis\\b)\\s*[\"']?([^\\s,;\"']{6,})",
            ),
        )

        private val PERSONAL_PATTERNS = listOf(
            "EMAIL" to rx("\\b([A-Z0-9._%+-]{1,64}@[A-Z0-9.-]{1,255}\\.[A-Z]{2,24})\\b"),
            "CN_PHONE" to rx("(?<!\\d)((?:\\+?86[- ]?)?1[3-9]\\d{9})(?!\\d)"),
        )
    }
}

/**
 * 按响应块还原被拆分到多个流式增量中的占位符。
 *
 * 调用方必须在块结束时调用 [finish]，否则尾部保留的半个占位符不会输出。
 */
class PrivacyStreamRestorer(private val session: PrivacyMaskingSession) {
    private val pending = HashMap<String, StringBuilder>()

    @Synchronized
    fun feed(blockKey: String, delta: String): String {
        if (delta.isEmpty()) return ""
        val buffer = pending.getOrPut(blockKey) { StringBuilder() }
        buffer.append(delta)
        val text = buffer.toString()
        val readyEnd = readyPrefixLength(text)
        if (readyEnd <= 0) return ""
        val ready = text.substring(0, readyEnd)
        buffer.delete(0, readyEnd)
        return session.restoreText(ready)
    }

    @Synchronized
    fun finish(blockKey: String): String {
        val buffer = pending.remove(blockKey) ?: return ""
        return session.restoreText(buffer.toString())
    }

    /**
     * 异常 / 取消 / 超时路径的统一收尾：把仍在缓冲中的残余文本（可能含半个占位符）
     * 全部冲刷出来并清空缓冲，确保会话态不残留在 restorer 实例里。
     *
     * 返回值仅为残留片段，调用方可丢弃；此方法本身不写日志、不碰原文以外的状态。
     */
    @Synchronized
    fun clearAll(): Map<String, String> {
        if (pending.isEmpty()) return emptyMap()
        val drained = LinkedHashMap<String, String>(pending.size)
        for ((key, buffer) in pending) {
            if (buffer.isNotEmpty()) drained[key] = session.restoreText(buffer.toString())
        }
        pending.clear()
        return drained
    }

    /** 保留可能仍在增长的部分占位符，其余立即输出。 */
    private fun readyPrefixLength(text: String): Int {
        val marker = text.lastIndexOf(TOKEN_PREFIX)
        if (marker >= 0 && text.indexOf(TOKEN_SUFFIX, marker) < 0) return marker
        val maxTail = minOf(text.length, TOKEN_PREFIX.length - 1)
        for (size in maxTail downTo 1) {
            if (text.endsWith(TOKEN_PREFIX.substring(0, size))) return text.length - size
        }
        return text.length
    }

    private companion object {
        const val TOKEN_PREFIX = "{{ETA_"
        const val TOKEN_SUFFIX = "}}"
    }
}
