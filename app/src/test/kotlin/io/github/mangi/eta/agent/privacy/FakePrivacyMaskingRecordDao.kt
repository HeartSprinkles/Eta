package io.github.mangi.eta.agent.privacy

import io.github.mangi.eta.data.db.PrivacyMaskingRecordDao
import io.github.mangi.eta.data.db.PrivacyMaskingRecordEntity
import java.util.concurrent.atomic.AtomicLong

/**
 * ProviderClient 与 DryRun 报告生成的共享测试替身：内存版记录 DAO。
 *
 * 记录按插入顺序保存在内存，支持观察、计数、按 TTL/上限裁剪与清空，行为对齐真实 DAO，
 * 供 PrivacyMaskingRecorderTest 等断言「写没写、写了什么、裁剪是否生效」。
 */
internal class FakePrivacyMaskingRecordDao : PrivacyMaskingRecordDao {
    private val nextId = AtomicLong(0L)
    private val rows = mutableListOf<PrivacyMaskingRecordEntity>()

    @Synchronized
    override suspend fun insert(record: PrivacyMaskingRecordEntity): Long {
        val id = nextId.incrementAndGet()
        rows += record.copy(id = id)
        return id
    }

    @Synchronized
    fun snapshot(): List<PrivacyMaskingRecordEntity> =
        rows.sortedWith(compareByDescending<PrivacyMaskingRecordEntity> { it.createdAtMs }.thenByDescending { it.id })

    @Synchronized
    override suspend fun listRecent(limit: Int): List<PrivacyMaskingRecordEntity> =
        snapshot().take(limit)

    override fun observeRecent(limit: Int): kotlinx.coroutines.flow.Flow<List<PrivacyMaskingRecordEntity>> =
        kotlinx.coroutines.flow.flowOf(snapshot().take(limit))

    @Synchronized
    override suspend fun count(): Int = rows.size

    @Synchronized
    override suspend fun deleteOlderThan(sinceMs: Long): Int {
        val before = rows.size
        rows.removeAll { it.createdAtMs < sinceMs }
        return before - rows.size
    }

    @Synchronized
    override suspend fun trimTo(keepCount: Int): Int {
        if (rows.size <= keepCount) return 0
        val keepIds = snapshot().take(keepCount).map { it.id }.toSet()
        val before = rows.size
        rows.removeAll { it.id !in keepIds }
        return before - rows.size
    }

    @Synchronized
    override suspend fun clearAll(): Int {
        val before = rows.size
        rows.clear()
        return before
    }
}
