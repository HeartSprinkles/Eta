package io.github.mangi.eta.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
internal interface PrivacyMaskingRecordDao {

    @Insert
    suspend fun insert(record: PrivacyMaskingRecordEntity): Long

    @Query("SELECT * FROM privacy_masking_records ORDER BY created_at DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<PrivacyMaskingRecordEntity>>

    @Query("SELECT * FROM privacy_masking_records ORDER BY created_at DESC, id DESC LIMIT :limit")
    suspend fun listRecent(limit: Int): List<PrivacyMaskingRecordEntity>

    @Query("SELECT COUNT(*) FROM privacy_masking_records")
    suspend fun count(): Int

    /** 删除创建时间早于 sinceMs 的记录（TTL 过期）。 */
    @Query("DELETE FROM privacy_masking_records WHERE created_at < :sinceMs")
    suspend fun deleteOlderThan(sinceMs: Long): Int

    /** 只保留最新 keepCount 条，删除更旧的溢出记录（条数上限）。 */
    @Query(
        "DELETE FROM privacy_masking_records WHERE id NOT IN (" +
            "SELECT id FROM privacy_masking_records ORDER BY created_at DESC, id DESC LIMIT :keepCount" +
            ")"
    )
    suspend fun trimTo(keepCount: Int): Int

    @Query("DELETE FROM privacy_masking_records")
    suspend fun clearAll(): Int
}
