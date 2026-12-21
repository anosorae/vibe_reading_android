package com.vibereading.app.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.domain.model.ReasoningEffort
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v17 → v18 迁移测试：用真实 SQLite 文件库构造上版本 schema（含历史行），
 * 经 [AppDatabase.MIGRATION_17_18] 打开后校验新列、按 API Base 推断的服务商与推理档位转换。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppDatabaseMigrationTest {

    private lateinit var context: Context
    private lateinit var dbName: String

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = "migration-17-18-${System.nanoTime()}.db"
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    @Test
    fun `migrate 17 to 18 preserves rows and converts legacy thinking flags`() = runBlocking {
        createV17Database()

        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_17_18)
            .build()
        try {
            val profiles = LlmProfileRepository(db.llmProfileDao()).profiles.first()
            assertEquals(4, profiles.size)

            val deepseek = profiles.first { it.id == 1L }
            assertEquals("默认", deepseek.name)
            assertEquals("deepseek", deepseek.providerId)
            assertEquals("key-1", deepseek.apiKey)
            assertEquals("https://api.deepseek.com", deepseek.apiBase)
            assertEquals("deepseek-v4-flash", deepseek.model)
            assertEquals(128_000, deepseek.contextWindow)
            assertEquals(60_000, deepseek.chapterMaxChars)
            assertEquals(32_768, deepseek.maxOutputTokens)
            assertEquals(ReasoningEffort.HIGH, deepseek.reasoningEffort)
            assertEquals(ReasoningEffort.OFF, deepseek.explainReasoningEffort)
            assertFalse(deepseek.autoTranslateNext)
            assertEquals(0.6f, deepseek.temperature, 0.0001f)
            assertEquals(1f, deepseek.topP, 0.0001f)

            val coding = profiles.first { it.id == 2L }
            assertEquals("zhipu-coding-plan", coding.providerId)
            assertEquals(ReasoningEffort.OFF, coding.reasoningEffort)
            assertEquals(ReasoningEffort.HIGH, coding.explainReasoningEffort)
            assertTrue(coding.autoTranslateNext)
            assertEquals(0.2f, coding.temperature, 0.0001f)
            assertEquals(0.9f, coding.topP, 0.0001f)

            val custom = profiles.first { it.id == 3L }
            assertEquals("custom-openai", custom.providerId)
            assertEquals(128_000, custom.contextWindow)

            val openai = profiles.first { it.id == 4L }
            assertEquals("openai", openai.providerId)

            // 旧列已随表重建移除，数据库版本推进到 18
            val sqlite = db.openHelper.writableDatabase
            val columns = mutableSetOf<String>()
            sqlite.query("PRAGMA table_info(llm_profiles)").use { c ->
                while (c.moveToNext()) columns.add(c.getString(1))
            }
            assertTrue("providerId" in columns)
            assertTrue("reasoningEffort" in columns)
            assertTrue("contextWindow" in columns)
            assertFalse("enableThinking" in columns)
            assertFalse("enableExplainThinking" in columns)
            assertEquals(18, sqlite.version)
        } finally {
            db.close()
        }
    }

    private fun createV17Database() {
        val file = context.getDatabasePath(dbName)
        file.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `book_groups` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `orderIndex` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `books` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `filePath` TEXT NOT NULL, `totalChapters` INTEGER NOT NULL, `lastReadChapterId` INTEGER, `lastReadOffset` INTEGER NOT NULL, `lastReadAt` INTEGER NOT NULL, `languageMode` TEXT NOT NULL, `sourceLanguage` TEXT NOT NULL, `format` TEXT NOT NULL, `coverPath` TEXT, `groupId` INTEGER, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`groupId`) REFERENCES `book_groups`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_books_lastReadChapterId` ON `books` (`lastReadChapterId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_books_groupId` ON `books` (`groupId`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `chapters` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `bookId` INTEGER NOT NULL, `title` TEXT NOT NULL, `section` TEXT, `chapterIndex` INTEGER NOT NULL, `content` TEXT NOT NULL, `translatedContent` TEXT, `status` INTEGER NOT NULL, `errorMessage` TEXT, `translationRunId` INTEGER NOT NULL, FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_chapters_bookId` ON `chapters` (`bookId`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `llm_profiles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `apiKey` TEXT NOT NULL, `apiBase` TEXT NOT NULL, `model` TEXT NOT NULL, `chapterMaxChars` INTEGER NOT NULL, `maxOutputTokens` INTEGER NOT NULL, `enableThinking` INTEGER NOT NULL, `enableExplainThinking` INTEGER NOT NULL, `autoTranslateNext` INTEGER NOT NULL, `temperature` REAL NOT NULL, `topP` REAL NOT NULL, `isActive` INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `reading_time_daily` (`bookId` INTEGER NOT NULL, `epochDay` INTEGER NOT NULL, `seconds` INTEGER NOT NULL, PRIMARY KEY(`bookId`, `epochDay`), FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_reading_time_daily_bookId` ON `reading_time_daily` (`bookId`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '7025ded0c548c18e2dc72cfe5ee804ef')"
            )
            insertLegacyProfile(
                db, id = 1L, name = "默认", apiKey = "key-1", apiBase = "https://api.deepseek.com",
                model = "deepseek-v4-flash", enableThinking = 1, explainThinking = 0,
                autoTranslate = 0, temperature = 0.6f, topP = 1f, isActive = 1
            )
            insertLegacyProfile(
                db, id = 2L, name = "智谱", apiKey = "key-2",
                apiBase = "https://open.bigmodel.cn/api/coding/paas/v4",
                model = "glm-5.3", enableThinking = 0, explainThinking = 1,
                autoTranslate = 1, temperature = 0.2f, topP = 0.9f, isActive = 0
            )
            insertLegacyProfile(
                db, id = 3L, name = "自定义", apiKey = "key-3", apiBase = "https://example.com/v1",
                model = "custom-model", enableThinking = 0, explainThinking = 0,
                autoTranslate = 0, temperature = 0.7f, topP = 0.8f, isActive = 0
            )
            insertLegacyProfile(
                db, id = 4L, name = "OpenAI", apiKey = "key-4", apiBase = "https://api.openai.com/v1",
                model = "gpt-5.4-mini", enableThinking = 1, explainThinking = 1,
                autoTranslate = 0, temperature = 0.5f, topP = 1f, isActive = 0
            )
            db.version = 17
        } finally {
            db.close()
        }
    }

    private fun insertLegacyProfile(
        db: SQLiteDatabase,
        id: Long,
        name: String,
        apiKey: String,
        apiBase: String,
        model: String,
        enableThinking: Int,
        explainThinking: Int,
        autoTranslate: Int,
        temperature: Float,
        topP: Float,
        isActive: Int
    ) {
        db.execSQL(
            "INSERT INTO `llm_profiles` (`id`,`name`,`apiKey`,`apiBase`,`model`,`chapterMaxChars`,`maxOutputTokens`,`enableThinking`,`enableExplainThinking`,`autoTranslateNext`,`temperature`,`topP`,`isActive`) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
            arrayOf<Any>(
                id, name, apiKey, apiBase, model, 60_000, 32_768,
                enableThinking, explainThinking, autoTranslate, temperature, topP, isActive
            )
        )
    }
}
