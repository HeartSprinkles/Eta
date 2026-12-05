package io.github.mangi.eta.agent.privacy

/** 脱敏命中的类别；只作为枚举名进入记录，绝不携带命中原文。 */
enum class PrivacyMaskingCategory {
    API_KEY,
    JWT,
    BEARER,
    PRIVATE_KEY,
    SECRET,
    EMAIL,
    CN_PHONE,
    CUSTOM,
    TERM,
    ;

    companion object {
        /** 把 [TextPrivacyMasking] 内部的类型字符串映射为稳定枚举。 */
        fun fromInternalType(type: String): PrivacyMaskingCategory? = when (type) {
            "API_KEY" -> API_KEY
            "JWT" -> JWT
            "BEARER" -> BEARER
            "PRIVATE_KEY" -> PRIVATE_KEY
            "SECRET" -> SECRET
            "EMAIL" -> EMAIL
            "CN_PHONE" -> CN_PHONE
            "CUSTOM" -> CUSTOM
            "TERM" -> TERM
            else -> null
        }
    }
}

/** 请求用途，用于在记录里区分脱敏发生在哪条链路。 */
enum class PrivacyMaskingPurpose {
    CHAT,
    CONTEXT_COMPACTION,
    TITLE_GENERATION,
    ASR_REFINEMENT,
    SUB_AGENT,
    OTHER_TEXT_REQUEST,
}

/** 脱敏结果；仅描述结果类别，不含任何原文或异常消息。 */
enum class PrivacyMaskingOutcome {
    MASKED,
    REJECTED_SIGNED_CONTENT,
    UNRESOLVED_TOKEN,
    CONFIG_ERROR,
    REQUEST_FAILED,
}

/**
 * 请求保护层生成的、不含原文的脱敏报告。
 *
 * 只有类别与计数，外加总替换数；用于提交记录与后续测试断言。
 */
data class PrivacyMaskingReport(
    val totalReplacements: Int,
    val countsByCategory: Map<PrivacyMaskingCategory, Int>,
)
