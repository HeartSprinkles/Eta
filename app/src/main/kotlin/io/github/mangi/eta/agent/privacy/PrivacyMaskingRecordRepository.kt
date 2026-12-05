package io.github.mangi.eta.agent.privacy

import android.content.Context
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.db.PrivacyMaskingRecordDao
import io.github.mangi.eta.data.db.PrivacyMaskingRecordEntity
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 脱敏记录仓库：负责写入、查询、TTL/上限裁剪与清空。
 *
 * 写入前会做最后一层安全保障：类别只取枚举名与计数，session 只存短哈希，不含原文。
 * 保留策略：默认 7 天 TTL、最多 500 条，超限删除最旧记录；页面可一键清空。
 */
internal object PrivacyMaskingRecordRepository {

    const val DEFAULT_TTL_MS: Long = 7L * 24L * 60L * 60L * 1000L
    const val DEFAULT_MAX_RECORDS: Int = 500
    const val RECENT_LIMIT: Int = 100

    /** 记录写入成功后回调，用于页面刷新或测试断言。返回最新自增 id。 */
    var onRecordInserted: (suspend () -> Unit)? = null

    @Volatile
    private var injectedDao: PrivacyMaskingRecordDao? = null

    private val lastPruneMs = AtomicLong(0L)

    /** 供测试注入内存 DAO；传 null 恢复使用真实数据库。 */
    fun setDaoForTests(dao: PrivacyMaskingRecordDao?) {
        injectedDao = dao
    }

    private fun dao(context: Context?): PrivacyMaskingRecordDao {
        injectedDao?.let { return it }
        requireNotNull(context) { "脱敏记录需要 Context，或先 setDaoForTests 注入测试 DAO" }
        return EtaDatabase.get(context.applicationContext).privacyMaskingRecordDao()
    }

    /**
     * 提交一条报告。只落安全元数据；sessionId 会被单向哈希成短摘要。
     */
    suspend fun record(
        context: Context?,
        purpose: PrivacyMaskingPurpose,
        outcome: PrivacyMaskingOutcome,
        report: PrivacyMaskingReport?,
        sessionId: String,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val categories = report?.countsByCategory?.entries
            ?.filter { it.value > 0 }
            ?.sortedBy { it.key.name }
            ?.joinToString(",") { "${it.key.name}:${it.value}" }
            .orEmpty()
        val entity = PrivacyMaskingRecordEntity(
            createdAtMs = nowMs,
            purpose = purpose.name,
            categoriesJson = categories,
            outcome = outcome.name,
            sessionHash = shortHash(sessionId),
        )
        dao(context).insert(entity)
        prune(context, nowMs = nowMs)
        onRecordInserted?.invoke()
    }

    fun observeRecent(context: Context?, limit: Int = RECENT_LIMIT): Flow<List<PrivacyMaskingRecordEntity>> =
        dao(context).observeRecent(limit)

    suspend fun recent(context: Context?, limit: Int = RECENT_LIMIT): List<PrivacyMaskingRecordEntity> =
        dao(context).listRecent(limit)

    suspend fun count(context: Context?): Int = dao(context).count()

    /** 清理过期与超量记录；为降低开销，非强制时最多每分钟执行一次。 */
    suspend fun prune(
        context: Context?,
        nowMs: Long = System.currentTimeMillis(),
        ttlMs: Long = DEFAULT_TTL_MS,
        maxRecords: Int = DEFAULT_MAX_RECORDS,
        force: Boolean = false,
    ) {
        if (!force && nowMs - lastPruneMs.get() < 60_000L) return
        val dataSource = dao(context)
        dataSource.deleteOlderThan(nowMs - ttlMs)
        dataSource.trimTo(maxRecords)
        lastPruneMs.set(nowMs)
    }

    suspend fun clearAll(context: Context?) {
        dao(context).clearAll()
    }

    /** 单向短哈希：SHA-256 前 12 字节 hex；空标识映射为空串，避免写入完整 ID。 */
    fun shortHash(value: String): String {
        if (value.isEmpty()) return ""
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        val builder = StringBuilder(24)
        for (index in 0 until 12) {
            builder.append("%02x".format(digest[index].toInt() and 0xff))
        }
        return builder.toString()
    }
}
