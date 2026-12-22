package com.vibereading.app.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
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
 * v17 → v18 → v19 → v20 → v21 → v22 迁移测试：用真实 SQLite 文件库构造上版本 schema（含历史行），
 * 校验新列、服务商/推理档位转换、凭据回填、模型缓存表创建与阅读时长外键解耦。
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
    fun `migrate 17 to 22 preserves rows converts legacy thinking flags and seeds credentials`() = runBlocking {
        createV17Database()

        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_17_18,
                AppDatabase.MIGRATION_18_19,
                AppDatabase.MIGRATION_19_20,
                AppDatabase.MIGRATION_20_21,
                AppDatabase.MIGRATION_21_22
            )
            .build()
        try {
            val profiles = LlmProfileRepository(db.llmProfileDao(), db.llmCredentialDao(), db.llmModelDao()).profiles.first()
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
            assertEquals(ReasoningEffort.DEFAULT, custom.reasoningEffort)
            assertEquals("旧版未知模型档位迁移为手动值", "none", custom.reasoningEffortCustom)

            val openai = profiles.first { it.id == 4L }
            assertEquals("openai", openai.providerId)

            // v18 → v19：已有档案的 Key 自动回填到按 providerId + apiBase 索引的凭据表
            val credentials = credentialMap(db)
            assertEquals("key-1", credentials["deepseek|https://api.deepseek.com"])
            assertEquals("key-2", credentials["zhipu-coding-plan|https://open.bigmodel.cn/api/coding/paas/v4"])
            assertEquals("key-3", credentials["custom-openai|https://example.com/v1"])
            assertEquals("key-4", credentials["openai|https://api.openai.com/v1"])
            assertEquals(4, credentials.size)

            // 旧列已随表重建移除，v19→v20 建好模型缓存表，数据库版本推进到 22
            val sqlite = db.openHelper.writableDatabase
            val columns = columns(sqlite, "llm_profiles")
            assertTrue("providerId" in columns)
            assertTrue("reasoningEffort" in columns)
            assertTrue("contextWindow" in columns)
            assertTrue("reasoningEffortCustom" in columns)
            assertTrue("explainReasoningEffortCustom" in columns)
            assertFalse("enableThinking" in columns)
            assertFalse("enableExplainThinking" in columns)
            assertEquals(
                setOf(
                    "providerId", "apiBase", "modelId", "name", "contextWindow",
                    "maxOutputTokens", "reasoningSupported", "reasoningToggle",
                    "efforts", "supportsTemperature", "supportsTopP", "sortIndex"
                ),
                columns(sqlite, "llm_provider_models")
            )
            assertEquals(22, sqlite.version)
        } finally {
            db.close()
        }
    }

    @Test
    fun `migrate 18 to 22 seeds credentials with active profile priority and normalized base`() = runBlocking {
        createV18Database()

        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_18_19,
                AppDatabase.MIGRATION_19_20,
                AppDatabase.MIGRATION_20_21,
                AppDatabase.MIGRATION_21_22
            )
            .build()
        try {
            // 同 providerId + 归一化 apiBase 冲突时活跃档案优先；Key/Base/providerId 去空白，Base 去尾斜杠；
            // 空 Key、空 providerId 或归一化后空 Base 的脏行不写入
            val credentials = credentialMap(db)
            assertEquals(
                mapOf(
                    "deepseek|https://api.deepseek.com" to "active-key",
                    "opencode-go|https://opencode.ai/inference/go/openai/v1" to "go-key",
                    "opencode-go|https://trim-provider.example.com/v1" to "trim-provider-key",
                    "openai|https://api.openai.com/v1" to "openai-key"
                ),
                credentials
            )
            assertEquals(22, db.openHelper.writableDatabase.version)
            // 档案行保持完整
            val profiles = LlmProfileRepository(db.llmProfileDao(), db.llmCredentialDao(), db.llmModelDao()).profiles.first()
            assertEquals(8, profiles.size)
            assertEquals("https://api.deepseek.com/", profiles.first { it.id == 2L }.apiBase)
            assertTrue(db.llmModelDao().getAll().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun `migrate 19 to 22 creates model cache table and preserves profiles and credentials`() = runBlocking {
        createV19Database()

        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_19_20,
                AppDatabase.MIGRATION_20_21,
                AppDatabase.MIGRATION_21_22
            )
            .build()
        try {
            val sqlite = db.openHelper.writableDatabase
            assertEquals(22, sqlite.version)
            assertEquals(
                setOf(
                    "providerId", "apiBase", "modelId", "name", "contextWindow",
                    "maxOutputTokens", "reasoningSupported", "reasoningToggle",
                    "efforts", "supportsTemperature", "supportsTopP", "sortIndex"
                ),
                columns(sqlite, "llm_provider_models")
            )
            assertTrue("新表初始为空，等待首次拉取", db.llmModelDao().getAll().isEmpty())
            assertEquals("stored-key", credentialMap(db)["deepseek|https://api.deepseek.com"])
            val profiles = LlmProfileRepository(db.llmProfileDao(), db.llmCredentialDao(), db.llmModelDao()).profiles.first()
            assertEquals(1, profiles.size)
            assertEquals("deepseek-v4-flash", profiles.single().model)
            sqlite.query("PRAGMA foreign_key_check").use { c ->
                assertTrue("外键约束不得违规", c.count == 0)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `migrate 21 to 22 preserves reading time rows and removes foreign key cascade`() = runBlocking {
        createV21Database()

        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_21_22)
            .build()
        try {
            val sqlite = db.openHelper.writableDatabase
            assertEquals(22, sqlite.version)
            sqlite.query("PRAGMA foreign_key_list(`reading_time_daily`)").use { c ->
                assertEquals("阅读时长表不再有到 books 的外键", 0, c.count)
            }
            val daily = db.readingTimeDao().observeDailyTotals().first().single()
            assertEquals(100L, daily.epochDay)
            assertEquals(60L, daily.seconds)

            // 迁移后删书：时长行必须保留，仍参与按天/按书聚合
            db.bookDao().deleteById(1L)
            val afterDelete = db.readingTimeDao().observeDailyTotals().first().single()
            assertEquals(100L, afterDelete.epochDay)
            assertEquals(60L, afterDelete.seconds)
            val bookTotal = db.readingTimeDao().observeBookTotals().first().single()
            assertEquals(1L, bookTotal.bookId)
            assertEquals(60L, bookTotal.seconds)
        } finally {
            db.close()
        }
    }

    private suspend fun credentialMap(db: AppDatabase): Map<String, String> =
        db.llmCredentialDao().getAll().associate { "${it.providerId}|${it.apiBase}" to it.apiKey }

    private fun columns(db: SupportSQLiteDatabase, table: String): Set<String> {
        val result = mutableSetOf<String>()
        db.query("PRAGMA table_info($table)").use { c ->
            while (c.moveToNext()) result.add(c.getString(1))
        }
        return result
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

    /** 构造 v19 真实 SQLite 文件库（含一条档案与凭据），隔离验证 v19 → v20 模型缓存表迁移。 */
    private fun createV19Database() {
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
                "CREATE TABLE IF NOT EXISTS `llm_profiles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `providerId` TEXT NOT NULL, `apiKey` TEXT NOT NULL, `apiBase` TEXT NOT NULL, `model` TEXT NOT NULL, `contextWindow` INTEGER NOT NULL, `chapterMaxChars` INTEGER NOT NULL, `maxOutputTokens` INTEGER NOT NULL, `reasoningEffort` TEXT NOT NULL, `explainReasoningEffort` TEXT NOT NULL, `autoTranslateNext` INTEGER NOT NULL, `temperature` REAL NOT NULL, `topP` REAL NOT NULL, `isActive` INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `reading_time_daily` (`bookId` INTEGER NOT NULL, `epochDay` INTEGER NOT NULL, `seconds` INTEGER NOT NULL, PRIMARY KEY(`bookId`, `epochDay`), FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_reading_time_daily_bookId` ON `reading_time_daily` (`bookId`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `llm_credentials` (`providerId` TEXT NOT NULL, `apiBase` TEXT NOT NULL, `apiKey` TEXT NOT NULL, PRIMARY KEY(`providerId`, `apiBase`))"
            )
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '1a56fb7daee5eb612a1d2bf909b482bd')"
            )
            db.execSQL(
                "INSERT INTO `llm_profiles` (`id`,`name`,`providerId`,`apiKey`,`apiBase`,`model`,`contextWindow`,`chapterMaxChars`,`maxOutputTokens`,`reasoningEffort`,`explainReasoningEffort`,`autoTranslateNext`,`temperature`,`topP`,`isActive`) VALUES (1,'默认','deepseek','stored-key','https://api.deepseek.com','deepseek-v4-flash',128000,60000,32768,'none','none',0,0.6,1.0,1)"
            )
            db.execSQL(
                "INSERT INTO `llm_credentials` (`providerId`,`apiBase`,`apiKey`) VALUES ('deepseek','https://api.deepseek.com','stored-key')"
            )
            db.version = 19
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

    /** 构造 v18 真实 SQLite 文件库（含多组冲突/尾斜杠/空 Key 档案），用于隔离验证 v18 → v19 回填。 */
    private fun createV18Database() {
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
                "CREATE TABLE IF NOT EXISTS `llm_profiles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `providerId` TEXT NOT NULL, `apiKey` TEXT NOT NULL, `apiBase` TEXT NOT NULL, `model` TEXT NOT NULL, `contextWindow` INTEGER NOT NULL, `chapterMaxChars` INTEGER NOT NULL, `maxOutputTokens` INTEGER NOT NULL, `reasoningEffort` TEXT NOT NULL, `explainReasoningEffort` TEXT NOT NULL, `autoTranslateNext` INTEGER NOT NULL, `temperature` REAL NOT NULL, `topP` REAL NOT NULL, `isActive` INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `reading_time_daily` (`bookId` INTEGER NOT NULL, `epochDay` INTEGER NOT NULL, `seconds` INTEGER NOT NULL, PRIMARY KEY(`bookId`, `epochDay`), FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_reading_time_daily_bookId` ON `reading_time_daily` (`bookId`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '0a54e3428c01041a18a111ac847221ca')"
            )
            insertV18Profile(
                db, id = 1L, providerId = "deepseek", apiBase = "https://api.deepseek.com",
                apiKey = "active-key", isActive = 1
            )
            insertV18Profile(
                db, id = 2L, providerId = "deepseek", apiBase = "https://api.deepseek.com/",
                apiKey = "inactive-key", isActive = 0
            )
            insertV18Profile(
                db, id = 3L, providerId = "opencode-go",
                apiBase = "https://opencode.ai/inference/go/openai/v1",
                apiKey = "  go-key  ", isActive = 0
            )
            insertV18Profile(
                db, id = 4L, providerId = "zhipu-coding-plan",
                apiBase = "https://open.bigmodel.cn/api/coding/paas/v4",
                apiKey = "   ", isActive = 0
            )
            insertV18Profile(
                db, id = 5L, providerId = "openai", apiBase = "https://api.openai.com/v1//",
                apiKey = "openai-key", isActive = 0
            )
            insertV18Profile(
                db, id = 6L, providerId = "   ", apiBase = "https://ignored.example.com/v1",
                apiKey = "empty-provider-key", isActive = 0
            )
            insertV18Profile(
                db, id = 7L, providerId = "openai", apiBase = "   ",
                apiKey = "empty-base-key", isActive = 0
            )
            insertV18Profile(
                db, id = 8L, providerId = " opencode-go ", apiBase = "  https://trim-provider.example.com/v1/ ",
                apiKey = "  trim-provider-key  ", isActive = 0
            )
            db.version = 18
        } finally {
            db.close()
        }
    }

    /** 构造 v21 真实 SQLite 文件库（含一本书与一条带级联外键的阅读时长），隔离验证 v21 → v22。 */
    private fun createV21Database() {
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
                "CREATE TABLE IF NOT EXISTS `llm_profiles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `providerId` TEXT NOT NULL, `apiKey` TEXT NOT NULL, `apiBase` TEXT NOT NULL, `model` TEXT NOT NULL, `contextWindow` INTEGER NOT NULL, `chapterMaxChars` INTEGER NOT NULL, `maxOutputTokens` INTEGER NOT NULL, `reasoningEffort` TEXT NOT NULL, `explainReasoningEffort` TEXT NOT NULL, `reasoningEffortCustom` TEXT NOT NULL DEFAULT '', `explainReasoningEffortCustom` TEXT NOT NULL DEFAULT '', `autoTranslateNext` INTEGER NOT NULL, `temperature` REAL NOT NULL, `topP` REAL NOT NULL, `isActive` INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `reading_time_daily` (`bookId` INTEGER NOT NULL, `epochDay` INTEGER NOT NULL, `seconds` INTEGER NOT NULL, PRIMARY KEY(`bookId`, `epochDay`), FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_reading_time_daily_bookId` ON `reading_time_daily` (`bookId`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `llm_credentials` (`providerId` TEXT NOT NULL, `apiBase` TEXT NOT NULL, `apiKey` TEXT NOT NULL, PRIMARY KEY(`providerId`, `apiBase`))"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `llm_provider_models` (`providerId` TEXT NOT NULL, `apiBase` TEXT NOT NULL, `modelId` TEXT NOT NULL, `name` TEXT NOT NULL, `contextWindow` INTEGER, `maxOutputTokens` INTEGER, `reasoningSupported` INTEGER, `reasoningToggle` INTEGER NOT NULL, `efforts` TEXT NOT NULL, `supportsTemperature` INTEGER, `supportsTopP` INTEGER, `sortIndex` INTEGER NOT NULL, PRIMARY KEY(`providerId`, `apiBase`, `modelId`))"
            )
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'ff9dbc7e9c330ab7696ac28f0b0c072a')"
            )
            db.execSQL(
                "INSERT INTO `books` (`id`,`title`,`filePath`,`totalChapters`,`lastReadOffset`,`lastReadAt`,`languageMode`,`sourceLanguage`,`format`,`createdAt`) VALUES (1,'旧书','',1,0,1000,'zh','zh','txt',1000)"
            )
            db.execSQL(
                "INSERT INTO `reading_time_daily` (`bookId`,`epochDay`,`seconds`) VALUES (1,100,60)"
            )
            db.version = 21
        } finally {
            db.close()
        }
    }

    private fun insertV18Profile(
        db: SQLiteDatabase,
        id: Long,
        providerId: String,
        apiBase: String,
        apiKey: String,
        isActive: Int
    ) {
        db.execSQL(
            "INSERT INTO `llm_profiles` (`id`,`name`,`providerId`,`apiKey`,`apiBase`,`model`,`contextWindow`,`chapterMaxChars`,`maxOutputTokens`,`reasoningEffort`,`explainReasoningEffort`,`autoTranslateNext`,`temperature`,`topP`,`isActive`) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            arrayOf<Any>(
                id, "配置$id", providerId, apiKey, apiBase, "deepseek-v4-flash",
                128_000, 60_000, 32_768, "none", "none", 0, 0.6f, 1f, isActive
            )
        )
    }
}
