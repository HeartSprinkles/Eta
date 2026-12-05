package io.github.mangi.eta.agent.privacy

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 断言脱敏记录的 Room 行为：写入、排序、TTL、上限、清空，以及 DryRun 不写记录。
 * 用内存 DAO 注入到 [PrivacyMaskingRecordRepository]，无需真实数据库。
 */
class PrivacyMaskingRecorderTest {

    private val dao = FakePrivacyMaskingRecordDao()

    @org.junit.Before
    fun setup() {
        PrivacyMaskingRecordRepository.setDaoForTests(dao)
    }

    @After
    fun tearDown() {
        PrivacyMaskingRecordRepository.setDaoForTests(null)
        PrivacyMaskingRecordRepository.onRecordInserted = null
    }

    @Test
    fun recordPersistsOnlySafeMetadataAndHashesSession() = runBlocking {
        setup()
        PrivacyMaskingRecordRepository.record(
            context = null,
            purpose = PrivacyMaskingPurpose.CHAT,
            outcome = PrivacyMaskingOutcome.MASKED,
            report = PrivacyMaskingReport(3, mapOf(PrivacyMaskingCategory.API_KEY to 2, PrivacyMaskingCategory.EMAIL to 1)),
            sessionId = "full-session-id-1234567890",
            nowMs = 1_000L,
        )
        val rows = PrivacyMaskingRecordRepository.recent(null)
        assertEquals(1, rows.size)
        val row = rows.single()
        assertEquals("CHAT", row.purpose)
        assertEquals("MASKED", row.outcome)
        assertEquals("API_KEY:2,EMAIL:1", row.categoriesJson)
        // session 只存短哈希，绝不是完整 ID。
        assertNotEquals("full-session-id-1234567890", row.sessionHash)
        assertTrue(row.sessionHash.length <= 24)
        assertFalse(row.categoriesJson.contains("sk-"))
    }

    @Test
    fun recentOrdersNewestFirst() = runBlocking {
        setup()
        PrivacyMaskingRecordRepository.record(
            null, PrivacyMaskingPurpose.CHAT, PrivacyMaskingOutcome.MASKED,
            PrivacyMaskingReport(1, mapOf(PrivacyMaskingCategory.JWT to 1)), "s1", nowMs = 100L,
        )
        PrivacyMaskingRecordRepository.record(
            null, PrivacyMaskingPurpose.CHAT, PrivacyMaskingOutcome.MASKED,
            PrivacyMaskingReport(1, mapOf(PrivacyMaskingCategory.BEARER to 1)), "s2", nowMs = 200L,
        )
        val rows = PrivacyMaskingRecordRepository.recent(null)
        assertEquals(200L, rows.first().createdAtMs)
        assertEquals(100L, rows.last().createdAtMs)
    }

    @Test
    fun ttlPrunesExpiredRecords() = runBlocking {
        setup()
        val now = 10L * 24L * 60L * 60L * 1000L
        PrivacyMaskingRecordRepository.record(
            null, PrivacyMaskingPurpose.CHAT, PrivacyMaskingOutcome.MASKED,
            PrivacyMaskingReport(1, mapOf(PrivacyMaskingCategory.SECRET to 1)), "old",
            nowMs = now - PrivacyMaskingRecordRepository.DEFAULT_TTL_MS - 1,
        )
        PrivacyMaskingRecordRepository.record(
            null, PrivacyMaskingPurpose.CHAT, PrivacyMaskingOutcome.MASKED,
            PrivacyMaskingReport(1, mapOf(PrivacyMaskingCategory.SECRET to 1)), "fresh", nowMs = now,
        )
        PrivacyMaskingRecordRepository.prune(null, nowMs = now, force = true)
        val rows = PrivacyMaskingRecordRepository.recent(null)
        assertEquals(1, rows.size)
        assertEquals(PrivacyMaskingRecordRepository.shortHash("fresh"), rows.single().sessionHash)
    }

    @Test
    fun countLimitKeepsNewest500() = runBlocking {
        setup()
        for (index in 1..505) {
            PrivacyMaskingRecordRepository.record(
                null, PrivacyMaskingPurpose.CHAT, PrivacyMaskingOutcome.MASKED,
                PrivacyMaskingReport(1, mapOf(PrivacyMaskingCategory.TERM to 1)), "s$index", nowMs = index.toLong(),
            )
        }
        PrivacyMaskingRecordRepository.prune(null, nowMs = 505L, force = true)
        assertEquals(500, PrivacyMaskingRecordRepository.count(null))
        val newest = PrivacyMaskingRecordRepository.recent(null, limit = 1).single()
        assertEquals(505L, newest.createdAtMs)
    }

    @Test
    fun clearAllEmptiesRecords() = runBlocking {
        setup()
        PrivacyMaskingRecordRepository.record(
            null, PrivacyMaskingPurpose.CHAT, PrivacyMaskingOutcome.MASKED,
            PrivacyMaskingReport(1, mapOf(PrivacyMaskingCategory.EMAIL to 1)), "s1",
        )
        PrivacyMaskingRecordRepository.clearAll(null)
        assertEquals(0, PrivacyMaskingRecordRepository.count(null))
    }

    @Test
    fun dryRunNeverWritesRecord() = runBlocking {
        setup()
        // DryRun 只构造 wire 预览，不接触 Repository；这里验证其执行后仓库仍为空。
        PrivacyMaskingDryRun.buildReport(
            config = null,
            sample = "mail me at dryrun@example.com",
            options = PrivacyMaskingOptions(credentialsEnabled = true, personalDataEnabled = true),
        )
        val rows = dao.snapshot()
        assertTrue(rows.isEmpty())
        assertEquals(0, PrivacyMaskingRecordRepository.count(null))
        assertTrue(PrivacyMaskingRecordRepository.observeRecent(null).first().isEmpty())
    }

    @Test
    fun shortHashIsStableAndNotReversible() {
        val first = PrivacyMaskingRecordRepository.shortHash("session-abc")
        val second = PrivacyMaskingRecordRepository.shortHash("session-abc")
        assertEquals(first, second)
        assertNotEquals("session-abc", first)
        assertTrue(first.length in 1..24)
    }
}
