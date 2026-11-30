package io.github.mangi.eta.agent.runtime

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Totals of paired requests only. A content window is retained only if every pair has one. */
@Serializable
data class TokenSpeedMetrics internal constructor(
    val outputTokens: Long,
    val requestMs: Long,
    val afterFirstTokens: Long? = null,
    val contentWindowMs: Long? = null,
) {
    internal operator fun plus(other: TokenSpeedMetrics): TokenSpeedMetrics = TokenSpeedMetrics(
        outputTokens = outputTokens + other.outputTokens,
        requestMs = requestMs + other.requestMs,
        afterFirstTokens = afterFirstTokens?.let { left -> other.afterFirstTokens?.let { left + it } },
        contentWindowMs = contentWindowMs?.let { left -> other.contentWindowMs?.let { left + it } },
    )

    internal fun encode(): String = codec.encodeToString(serializer(), this)

    companion object {
        private const val MIN_CONTENT_WINDOW_MS = 100L
        private val codec = Json { ignoreUnknownKeys = true }

        internal fun forRequest(outputTokens: Int?, requestMs: Long?, contentWindowMs: Long?): TokenSpeedMetrics? {
            val tokens = outputTokens?.takeIf { it > 0 }?.toLong() ?: return null
            val elapsed = requestMs?.takeIf { it > 0L } ?: return null
            val window = contentWindowMs?.takeIf { tokens > 1 && it in MIN_CONTENT_WINDOW_MS..elapsed }
            return TokenSpeedMetrics(tokens, elapsed, (tokens - 1).takeIf { window != null }, window)
        }

        internal fun decode(raw: String?): TokenSpeedMetrics? {
            if (raw.isNullOrBlank()) return null
            return runCatching { codec.decodeFromString(serializer(), raw) }.getOrNull()?.takeIf { metrics ->
                val tokens = metrics.afterFirstTokens
                val window = metrics.contentWindowMs
                metrics.outputTokens > 0L && metrics.requestMs > 0L &&
                    ((tokens == null && window == null) ||
                        (tokens != null && tokens in 1L until metrics.outputTokens &&
                            window != null && window in MIN_CONTENT_WINDOW_MS..metrics.requestMs))
            }
        }
    }
}
