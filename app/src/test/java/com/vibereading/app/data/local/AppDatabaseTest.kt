package com.vibereading.app.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import com.vibereading.app.newInMemoryDb
import com.vibereading.app.seedBookAndChapters
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v22 基线 schema 回归测试（不再兼容旧版本：v17 → v18 → v19 → v20 → v21 → v22 迁移链见 AppDatabaseMigrationTest）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppDatabaseTest {

    @Test
    fun freshDatabase_hasBaselineSchemaWithoutLegacyColumns() = runBlocking {
        val db = newInMemoryDb()
        try {
            seedBookAndChapters(db, bookId = 1L, chapterCount = 2)
            val sqlite = db.openHelper.writableDatabase

            val bookColumns = columns(sqlite, "books")
            assertFalse("translatedChapters 不在基线 schema 中", "translatedChapters" in bookColumns)
            assertFalse("lastReadPage 不在基线 schema 中", "lastReadPage" in bookColumns)
            assertTrue("lastReadOffset 应存在", "lastReadOffset" in bookColumns)
            assertTrue("languageMode 应存在", "languageMode" in bookColumns)
            assertTrue("sourceLanguage 应存在", "sourceLanguage" in bookColumns)
            assertTrue("format 应存在", "format" in bookColumns)
            assertTrue("coverPath 应存在", "coverPath" in bookColumns)
            assertTrue("groupId 应存在", "groupId" in bookColumns)

            val chapterColumns = columns(sqlite, "chapters")
            assertTrue("errorMessage 应存在", "errorMessage" in chapterColumns)
            assertTrue("translationRunId 应存在", "translationRunId" in chapterColumns)

            val profileColumns = columns(sqlite, "llm_profiles")
            assertTrue("maxOutputTokens 应存在", "maxOutputTokens" in profileColumns)
            assertTrue("providerId 应存在", "providerId" in profileColumns)
            assertTrue("contextWindow 应存在", "contextWindow" in profileColumns)
            assertTrue("reasoningEffort 应存在", "reasoningEffort" in profileColumns)
            assertTrue("explainReasoningEffort 应存在", "explainReasoningEffort" in profileColumns)
            assertTrue("reasoningEffortCustom 应存在", "reasoningEffortCustom" in profileColumns)
            assertTrue("explainReasoningEffortCustom 应存在", "explainReasoningEffortCustom" in profileColumns)
            assertFalse("旧列 enableThinking 已移除", "enableThinking" in profileColumns)
            assertFalse("旧列 enableExplainThinking 已移除", "enableExplainThinking" in profileColumns)
            assertFalse("enableContextBoost 不在基线 schema 中", "enableContextBoost" in profileColumns)
            assertFalse("contextChapters 不在基线 schema 中", "contextChapters" in profileColumns)
            assertFalse("contextMaxChars 不在基线 schema 中", "contextMaxChars" in profileColumns)

            val tables = tables(sqlite)
            assertTrue("reading_time_daily 应存在", "reading_time_daily" in tables)
            assertTrue("book_groups 应存在", "book_groups" in tables)
            assertTrue("llm_credentials 应存在", "llm_credentials" in tables)
            val credentialColumns = columns(sqlite, "llm_credentials")
            assertEquals(setOf("providerId", "apiBase", "apiKey"), credentialColumns)
            assertTrue("llm_provider_models 应存在", "llm_provider_models" in tables)
            assertEquals(
                setOf(
                    "providerId", "apiBase", "modelId", "name", "contextWindow",
                    "maxOutputTokens", "reasoningSupported", "reasoningToggle",
                    "efforts", "supportsTemperature", "supportsTopP", "sortIndex"
                ),
                columns(sqlite, "llm_provider_models")
            )
            // 阅读时长与 books 解耦：无外键，删书不会级联清历史
            sqlite.query("PRAGMA foreign_key_list(reading_time_daily)").use { c ->
                assertEquals(0, c.count)
            }
            assertEquals(22, sqlite.version)
            assertNoForeignKeyViolations(sqlite)
        } finally {
            db.close()
        }
    }

    @Test
    fun readingTimeDao_accumulatesSecondsAtBaseline() = runBlocking {
        val db = newInMemoryDb()
        try {
            seedBookAndChapters(db, bookId = 1L, chapterCount = 1)
            db.readingTimeDao().addSeconds(1L, 100L, 60L)
            db.readingTimeDao().addSeconds(1L, 100L, 30L)
            val daily = db.readingTimeDao().observeDailyTotals().first().single()
            assertEquals(100L, daily.epochDay)
            assertEquals(90L, daily.seconds)
        } finally {
            db.close()
        }
    }

    private fun columns(db: SupportSQLiteDatabase, table: String): Set<String> {
        val result = mutableSetOf<String>()
        db.query("PRAGMA table_info($table)").use { c ->
            while (c.moveToNext()) result.add(c.getString(1))
        }
        return result
    }

    private fun tables(db: SupportSQLiteDatabase): Set<String> {
        val result = mutableSetOf<String>()
        db.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
            while (c.moveToNext()) result.add(c.getString(0))
        }
        return result
    }

    private fun assertNoForeignKeyViolations(db: SupportSQLiteDatabase) {
        db.query("PRAGMA foreign_key_check").use { c ->
            assertTrue("存在外键约束违规 (${c.count} 条)", c.count == 0)
        }
    }
}
