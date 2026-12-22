package com.vibereading.app.web

import androidx.test.core.app.ApplicationProvider
import com.vibereading.app.data.local.AppDatabase
import com.vibereading.app.data.repository.BookRepository
import com.vibereading.app.data.repository.ChapterRepository
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.data.repository.SettingsRepository
import com.vibereading.app.domain.model.ReplaceRule
import com.vibereading.app.inMemoryPreferenceStore
import com.vibereading.app.log.AppLog
import com.vibereading.app.newInMemoryDb
import com.vibereading.app.seedBookAndChapters
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 伴读业务的低开销路径：进度重复回写去重（服务端兜底）与替换净化规则的
 * 短期 TTL 缓存。前者减少 Room 写与 AppLog 落盘，后者减少状态轮询热路径的
 * DataStore 读取与正则编译。
 */
@RunWith(RobolectricTestRunner::class)
class CompanionApiEfficiencyTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = newInMemoryDb()
        AppLog.clear()
    }

    @After
    fun tearDown() {
        AppLog.clear()
        db.close()
    }

    private fun newApi(
        settingsRepo: SettingsRepository? = null,
        nowMs: () -> Long = { System.currentTimeMillis() },
        rulesCacheTtlMs: Long = 5_000L
    ): CompanionApi = CompanionApi(
        bookRepo = BookRepository(db.bookDao()),
        chapterRepo = ChapterRepository(db.chapterDao()),
        llmProfileRepo = LlmProfileRepository(
            db.llmProfileDao(), db.llmCredentialDao(), db.llmModelDao()
        ),
        coordinatorProvider = { error("本测试不应触发翻译协调器") },
        settingsRepo = settingsRepo,
        nowMs = nowMs,
        rulesCacheTtlMs = rulesCacheTtlMs
    )

    @Test
    fun `repeated progress save is skipped while changes and external moves persist`() = runBlocking {
        val chapterIds = seedBookAndChapters(
            db, chapterCount = 2, chapterContent = { "正文-${it + 1}" }
        )
        val bookRepo = BookRepository(db.bookDao())
        val api = newApi()

        // 首次必须写库并落一条进度日志
        assertTrue(api.saveProgress(1L, chapterIds[0], 2))
        assertEquals(1, progressLogs().size)

        // 同章同 offset 的重复回写：跳过写库与日志
        assertTrue(api.saveProgress(1L, chapterIds[0], 2))
        assertEquals(1, progressLogs().size)

        // 位置变化必须照常写库并留痕
        assertTrue(api.saveProgress(1L, chapterIds[0], 3))
        assertEquals(2, progressLogs().size)

        // 换章也必须写
        assertTrue(api.saveProgress(1L, chapterIds[1], 1))
        assertEquals(3, progressLogs().size)

        // App 端把进度改到别处后，Web 回写相同位置仍须覆盖并记录（不能被服务端缓存误跳过）
        assertTrue(bookRepo.updateLastReadProgress(1L, chapterIds[0], 0))
        assertTrue(api.saveProgress(1L, chapterIds[1], 1))
        assertEquals(4, progressLogs().size)

        val book = db.bookDao().getBookById(1L)!!
        assertEquals(chapterIds[1], book.lastReadChapterId)
        assertEquals(1, book.lastReadOffset)
    }

    @Test
    fun `first save still writes and logs even when database already has same progress`() = runBlocking {
        val chapterId = seedBookAndChapters(
            db, chapterCount = 1, chapterContent = { "正文-1" }
        ).first()
        val bookRepo = BookRepository(db.bookDao())
        // 模拟 App 端刚写过同一位置；服务端本次是首次收到 Web 回写，仍须按「首次必须写库」处理
        assertTrue(bookRepo.updateLastReadProgress(1L, chapterId, 1))
        AppLog.clear()

        val api = newApi()
        assertTrue(api.saveProgress(1L, chapterId, 1))
        assertEquals(1, progressLogs().size)
    }

    @Test
    fun `replacement rules are cached for ttl and refresh afterwards`() = runBlocking {
        seedBookAndChapters(
            db,
            chapterCount = 1,
            bookTitle = "测试书",
            chapterTitle = { "第一章" },
            chapterContent = { "第一段内容。\n\n第二段内容。" }
        )
        val store = inMemoryPreferenceStore()
        val settingsRepo = SettingsRepository(ApplicationProvider.getApplicationContext(), store)
        settingsRepo.textRules.saveRules(
            listOf(ReplaceRule(pattern = "第", replacement = "Chapter ", scopeTitle = true, scopeContent = false))
        )
        var now = 0L
        val api = newApi(settingsRepo = settingsRepo, nowMs = { now }, rulesCacheTtlMs = 5_000L)

        assertEquals("Chapter 一章", api.chapterList(1L)!!.chapters.single().title)

        // 规则变更后 TTL 内仍用缓存，避免每个 4s 轮询都读 DataStore / 编译正则
        settingsRepo.textRules.saveRules(
            listOf(ReplaceRule(pattern = "一章", replacement = "X", scopeTitle = true, scopeContent = false))
        )
        now += 1_000L
        assertEquals("Chapter 一章", api.chapterList(1L)!!.chapters.single().title)

        // 超过 TTL 后新规则生效
        now += 5_000L
        assertEquals("第X", api.chapterList(1L)!!.chapters.single().title)
    }

    private fun progressLogs() =
        AppLog.logs.filter { it.message.contains("Web 伴读回写进度") }
}
