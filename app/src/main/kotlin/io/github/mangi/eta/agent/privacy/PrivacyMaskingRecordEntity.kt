package io.github.mangi.eta.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 一条脱敏记录（安全元数据）。
 *
 * 该实体刻意不保存任何原文：只保留时间戳、用途、命中类别及计数、结果与请求标识的短哈希。
 * 绝不写入原始匹配值、请求/响应正文、占位符映射、完整 session/conversation/run ID，
 * 也不写入自定义词与正则正文。见 docs/PRIVACY_MASKING_HANDOFF.md。
 */
@Entity(
    tableName = "privacy_masking_records",
    indices = [
        Index(value = ["created_at"]),
    ],
)
internal data class PrivacyMaskingRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "created_at") val createdAtMs: Long,
    val purpose: String,
    /** 形如 "API_KEY:2,EMAIL:1"，只含枚举名与计数，不含任何命中原文。 */
    @ColumnInfo(name = "categories_json") val categoriesJson: String,
    val outcome: String,
    /** 请求标识的单向短哈希，非完整 session/conversation/run ID。 */
    @ColumnInfo(name = "session_hash") val sessionHash: String,
)
