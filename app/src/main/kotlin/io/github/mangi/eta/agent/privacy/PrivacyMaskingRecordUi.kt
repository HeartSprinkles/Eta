package io.github.mangi.eta.agent.privacy

import android.content.Context
import android.text.format.DateFormat
import io.github.mangi.eta.data.db.PrivacyMaskingRecordEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 把 [PrivacyMaskingRecordEntity] 渲染成页面展示用的多行文本。
 *
 * 渲染只读取安全元数据（时间/用途/类别计数/结果），不含任何原文；[context] 仅用于取本地化文案名。
 */
internal object PrivacyMaskingRecordUi {

    fun render(record: PrivacyMaskingRecordEntity, context: Context): List<String> {
        val time = SimpleDateFormat(
            DateFormat.getTimeFormat(context)?.let { "${it.toPattern()} ${DateFormat.getDateFormat(context).toPattern()}" }
                ?: "yyyy-MM-dd HH:mm",
            Locale.getDefault(),
        ).format(Date(record.createdAtMs))
        val purpose = runCatching { PrivacyMaskingPurpose.valueOf(record.purpose) }
            .getOrDefault(PrivacyMaskingPurpose.OTHER_TEXT_REQUEST)
        val outcome = runCatching { PrivacyMaskingOutcome.valueOf(record.outcome) }
            .getOrDefault(PrivacyMaskingOutcome.MASKED)
        val categories = record.categoriesJson
            .split(',')
            .filter { it.isNotBlank() }
            .joinToString("  ") { token ->
                val name = token.substringBefore(':')
                val count = token.substringAfter(':', "0")
                val label = runCatching { PrivacyMaskingCategory.valueOf(name).name }
                    .getOrDefault(name)
                "$label×$count"
            }
        val categoryText = categories.ifBlank { "—" }
        return listOf(
            "$time · ${purpose.name} · ${outcome.name}",
            "  $categoryText",
        )
    }
}
