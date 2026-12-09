package io.github.mangi.eta.ui.components.chat

import java.util.Locale

private const val MIN_COMPACT_TOKEN_COUNT = 1_000

/** Compact total-token headline; detail rows continue to use [formatExactTokenCount]. */
internal fun formatTokenAmount(tokens: Int, locale: Locale = Locale.getDefault()): String {
    if (tokens < MIN_COMPACT_TOKEN_COUNT) return formatExactTokenCount(tokens, locale)
    val units = listOf(MIN_COMPACT_TOKEN_COUNT.toLong() to "K", 1_000_000L to "M", 1_000_000_000L to "B")
    var index = units.indexOfLast { tokens >= it.first }
    var tenths = (tokens.toLong() * 10L + units[index].first / 2L) / units[index].first
    while (tenths >= 10_000L && index < units.lastIndex) {
        index++
        tenths = (tokens.toLong() * 10L + units[index].first / 2L) / units[index].first
    }
    val whole = tenths / 10L
    val decimal = tenths % 10L
    return if (decimal == 0L) "$whole${units[index].second}" else "$whole.$decimal${units[index].second}"
}

/** Only show the exact total separately when the headline uses a compact unit. */
internal fun formatExactTokenTotalDetail(tokens: Int?, locale: Locale = Locale.getDefault()): String? =
    tokens?.takeIf { it >= MIN_COMPACT_TOKEN_COUNT }?.let { formatExactTokenCount(it, locale) }
