package com.vibereading.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.vibereading.app.data.local.entity.BookGroupEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Room 迁移回归测试：
 * - 5→6 手工建 v5 库 → 执行 MIGRATION_5_6 → 用 Room 打开（校验迁移后 schema 与实体一致，
 *   identity hash 不匹配会抛 IllegalStateException，测试失败）；
 * - 2→3→4→5→6 全链逐个执行迁移对象，验证数据保留、列变更与外键完整性。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppDatabaseMigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun migrate5To17_dropsTranslatedColumn_andAddsRunIdAndGroups() {
        val dbName = "migrate-5-6"
        createV5Database(context, dbName)
        try {
            // 用 Room + 迁移链打开：Room 严格校验迁移结果与当前实体 schema 一致
            val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
                .addMigrations(AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7, AppDatabase.MIGRATION_7_8, AppDatabase.MIGRATION_8_9, AppDatabase.MIGRATION_9_10, AppDatabase.MIGRATION_10_11, AppDatabase.MIGRATION_11_12, AppDatabase.MIGRATION_12_13, AppDatabase.MIGRATION_13_14, AppDatabase.MIGRATION_14_15, AppDatabase.MIGRATION_15_16, AppDatabase.MIGRATION_16_17)
                .build()
            runBlocking {
                val book = db.bookDao().getBookById(1L)!!
                assertEquals("测试书", book.title)
                assertEquals(2, book.totalChapters)
                val chapter = db.chapterDao().getChapterById(1L, 1L)!!
                assertEquals("EN A", chapter.translatedContent)
                assertEquals(2, chapter.status)
                assertEquals(0L, chapter.translationRunId)
                assertEquals(1, db.bookDao().getBooksWithProgress().first().size)
            }
            // 冗余列已移除，新列已加入
            val sqlite = db.openHelper.writableDatabase
            assertFalse("translatedChapters 应被移除", "translatedChapters" in columns(sqlite, "books"))
            assertTrue("translationRunId 应存在", "translationRunId" in columns(sqlite, "chapters"))
            // v12→v13：books 新增 sourceLanguage 列（ADR-003）
            assertTrue("sourceLanguage 应存在", "sourceLanguage" in columns(sqlite, "books"))
            // v13→v14：llm_profiles 新增 maxOutputTokens 列
            assertTrue("maxOutputTokens 应存在", "maxOutputTokens" in columns(sqlite, "llm_profiles"))
            // v14→v15：上下文增强三列已移除
            val profileColumns = columns(sqlite, "llm_profiles")
            assertFalse("enableContextBoost 应被移除", "enableContextBoost" in profileColumns)
            assertFalse("contextChapters 应被移除", "contextChapters" in profileColumns)
            assertFalse("contextMaxChars 应被移除", "contextMaxChars" in profileColumns)
            // v16→v17：书架分组表与 books.groupId
            assertTrue("book_groups 应存在", "book_groups" in tables(sqlite))
            assertTrue("groupId 应存在", "groupId" in columns(sqlite, "books"))
            assertNoForeignKeyViolations(sqlite)
            db.close()
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migrate2To17_fullChain_preservesData() {
        val dbName = "migrate-2-13"
        val db = createV2Database(context, dbName)

        AppDatabase.MIGRATION_2_3.migrate(db)
        AppDatabase.MIGRATION_3_4.migrate(db)
        AppDatabase.MIGRATION_4_5.migrate(db)
        AppDatabase.MIGRATION_5_6.migrate(db)
        AppDatabase.MIGRATION_6_7.migrate(db)
        AppDatabase.MIGRATION_7_8.migrate(db)
        AppDatabase.MIGRATION_8_9.migrate(db)
        AppDatabase.MIGRATION_9_10.migrate(db)
        AppDatabase.MIGRATION_10_11.migrate(db)
        AppDatabase.MIGRATION_11_12.migrate(db)
        AppDatabase.MIGRATION_12_13.migrate(db)
        AppDatabase.MIGRATION_13_14.migrate(db)
        AppDatabase.MIGRATION_14_15.migrate(db)
        AppDatabase.MIGRATION_15_16.migrate(db)
        AppDatabase.MIGRATION_16_17.migrate(db)

        try {
            // v5→v6 后：lastReadPage（v3 加入）被 lastReadOffset 替代，translatedChapters 被移除
            val bookColumns = columns(db, "books")
            assertFalse("lastReadPage 应被移除", "lastReadPage" in bookColumns)
            assertFalse("translatedChapters 应被移除", "translatedChapters" in bookColumns)
            assertTrue("lastReadOffset 应存在", "lastReadOffset" in bookColumns)
            // v9→v10：books 新增 languageMode 列，默认中文
            assertTrue("languageMode 应存在", "languageMode" in bookColumns)
            // v12→v13：books 新增 sourceLanguage 列，存量书默认中文（ADR-003）
            assertTrue("sourceLanguage 应存在", "sourceLanguage" in bookColumns)
            // v16→v17：books 新增可空 groupId 与 book_groups 表
            assertTrue("groupId 应存在", "groupId" in bookColumns)
            assertTrue("book_groups 应存在", "book_groups" in tables(db))
            val chapterColumns = columns(db, "chapters")
            assertTrue("errorMessage 应存在", "errorMessage" in chapterColumns)
            assertTrue("translationRunId 应存在", "translationRunId" in chapterColumns)

            // v7→v8：llm_profiles 增加 temperature / topP 列
            val profileColumns = columns(db, "llm_profiles")
            assertTrue("temperature 应存在", "temperature" in profileColumns)
            assertTrue("topP 应存在", "topP" in profileColumns)

            // v8→v9：llm_profiles 增加 enableExplainThinking 列
            assertTrue("enableExplainThinking 应存在", "enableExplainThinking" in profileColumns)
            // v10→v11：llm_profiles 增加 autoTranslateNext 列
            assertTrue("autoTranslateNext 应存在", "autoTranslateNext" in profileColumns)
            // v13→v14：llm_profiles 增加 maxOutputTokens 列
            assertTrue("maxOutputTokens 应存在", "maxOutputTokens" in profileColumns)
            // v14→v15：上下文增强三列移除
            assertFalse("enableContextBoost 应被移除", "enableContextBoost" in profileColumns)
            assertFalse("contextChapters 应被移除", "contextChapters" in profileColumns)
            assertFalse("contextMaxChars 应被移除", "contextMaxChars" in profileColumns)

            // 数据保留：进度 offset 归零（旧页码不转换），译文/状态保留
            db.query("SELECT lastReadChapterId, lastReadOffset, lastReadAt, languageMode, sourceLanguage, groupId FROM books WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1L, c.getLong(0))
                assertEquals(0, c.getInt(1))
                assertEquals(1000L, c.getLong(2))
                // v9→v10：languageMode 默认中文；v12→v13：sourceLanguage 默认中文
                assertEquals("zh", c.getString(3))
                assertEquals("zh", c.getString(4))
                // v16→v17：存量书未分组
                assertNull(c.getString(5))
            }
            db.query("SELECT translatedContent, status, translationRunId, errorMessage FROM chapters WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("EN A", c.getString(0))
                assertEquals(2, c.getInt(1))
                assertEquals(0, c.getInt(2))
                assertNull(c.getString(3))
            }
            assertNoForeignKeyViolations(db)
        } finally {
            db.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migrate15To17_createsReadingTimeDaily_andPreservesData() {
        val dbName = "migrate-15-16"
        createV15Database(context, dbName)
        try {
            // 用 Room + 迁移打开：Room 严格校验迁移结果与当前实体 schema 一致
            val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
                .addMigrations(AppDatabase.MIGRATION_15_16, AppDatabase.MIGRATION_16_17)
                .build()
            runBlocking {
                val book = db.bookDao().getBookById(1L)!!
                assertEquals("测试书", book.title)
                // 新表立即可用：UPSERT 累加 + 聚合查询
                db.readingTimeDao().addSeconds(1L, 100L, 60L)
                db.readingTimeDao().addSeconds(1L, 100L, 30L)
                val daily = db.readingTimeDao().observeDailyTotals().first().single()
                assertEquals(100L, daily.epochDay)
                assertEquals(90L, daily.seconds)
            }
            val sqlite = db.openHelper.writableDatabase
            assertTrue(
                "reading_time_daily 应存在",
                "reading_time_daily" in tables(sqlite)
            )
            assertTrue("book_groups 应存在", "book_groups" in tables(sqlite))
            assertNoForeignKeyViolations(sqlite)
            db.close()
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migrate16To17_createsBookGroups_andSetNullOnDelete() {
        val dbName = "migrate-16-17"
        createV16Database(context, dbName)
        try {
            val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
                .addMigrations(AppDatabase.MIGRATION_16_17)
                .build()
            runBlocking {
                val book = db.bookDao().getBookById(1L)!!
                assertEquals("测试书", book.title)
                assertNull("存量书应未分组", book.groupId)

                val groupId = db.bookGroupDao().insert(BookGroupEntity(name = "分组甲", orderIndex = 0))
                assertTrue(db.bookDao().updateGroup(1L, groupId) > 0)
                assertEquals(groupId, db.bookDao().getBookById(1L)!!.groupId)

                db.bookGroupDao().delete(groupId)
                assertNull("删除分组后书应回到未分组", db.bookDao().getBookById(1L)!!.groupId)
            }
            val sqlite = db.openHelper.writableDatabase
            assertTrue("book_groups 应存在", "book_groups" in tables(sqlite))
            assertTrue("books.groupId 应存在", "groupId" in columns(sqlite, "books"))
            assertNoForeignKeyViolations(sqlite)
            db.close()
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    /** 手工建 v5 库（结构对齐导出的 5.json；缺 room_master_table，Room 打开时执行迁移并校验）。 */
    private fun createV5Database(context: Context, name: String): SupportSQLiteDatabase {
        val factory = FrameworkSQLiteOpenHelperFactory()
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE books (" +
                            "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "title TEXT NOT NULL, filePath TEXT NOT NULL, " +
                            "totalChapters INTEGER NOT NULL, translatedChapters INTEGER NOT NULL, " +
                            "lastReadChapterId INTEGER, lastReadOffset INTEGER NOT NULL DEFAULT 0, " +
                            "lastReadAt INTEGER NOT NULL, createdAt INTEGER NOT NULL)"
                    )
                    db.execSQL(
                        "CREATE TABLE chapters (" +
                            "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "bookId INTEGER NOT NULL, title TEXT NOT NULL, section TEXT, " +
                            "chapterIndex INTEGER NOT NULL, content TEXT NOT NULL, " +
                            "translatedContent TEXT, status INTEGER NOT NULL, errorMessage TEXT, " +
                            "FOREIGN KEY(bookId) REFERENCES books(id) ON DELETE CASCADE)"
                    )
                    db.execSQL("CREATE INDEX index_books_lastReadChapterId ON books(lastReadChapterId)")
                    db.execSQL("CREATE INDEX index_chapters_bookId ON chapters(bookId)")
                    db.execSQL(
                        "INSERT INTO books (id, title, filePath, totalChapters, translatedChapters, lastReadChapterId, lastReadOffset, lastReadAt, createdAt) " +
                            "VALUES (1, '测试书', '/sdcard/a.txt', 2, 1, 1, 42, 1000, 2000)"
                    )
                    db.execSQL(
                        "INSERT INTO chapters (id, bookId, title, section, chapterIndex, content, translatedContent, status, errorMessage) " +
                            "VALUES (1, 1, '第一章', NULL, 0, '正文A', 'EN A', 2, NULL)"
                    )
                    db.execSQL(
                        "INSERT INTO chapters (id, bookId, title, section, chapterIndex, content, translatedContent, status, errorMessage) " +
                            "VALUES (2, 1, '第二章', NULL, 1, '正文B', NULL, 0, NULL)"
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        return factory.create(configuration).writableDatabase
    }

    private fun createV2Database(context: Context, name: String): SupportSQLiteDatabase {
        val factory = FrameworkSQLiteOpenHelperFactory()
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    // v2 结构：books 无 lastReadPage（v3 加入）；chapters 无 errorMessage（v4 加入）
                    db.execSQL(
                        "CREATE TABLE books (" +
                            "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "title TEXT NOT NULL, filePath TEXT NOT NULL, " +
                            "totalChapters INTEGER NOT NULL, translatedChapters INTEGER NOT NULL, " +
                            "lastReadChapterId INTEGER, lastReadAt INTEGER NOT NULL, " +
                            "createdAt INTEGER NOT NULL)"
                    )
                    db.execSQL(
                        "CREATE TABLE chapters (" +
                            "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "bookId INTEGER NOT NULL, title TEXT NOT NULL, section TEXT, " +
                            "chapterIndex INTEGER NOT NULL, content TEXT NOT NULL, " +
                            "translatedContent TEXT, status INTEGER NOT NULL, " +
                            "FOREIGN KEY(bookId) REFERENCES books(id) ON DELETE CASCADE)"
                    )
                    db.execSQL("CREATE INDEX index_chapters_bookId ON chapters(bookId)")
                    db.execSQL(
                        "INSERT INTO books (id, title, filePath, totalChapters, translatedChapters, lastReadChapterId, lastReadAt, createdAt) " +
                            "VALUES (1, '测试书', '/sdcard/a.txt', 2, 1, 1, 1000, 2000)"
                    )
                    db.execSQL(
                        "INSERT INTO chapters (id, bookId, title, section, chapterIndex, content, translatedContent, status) " +
                            "VALUES (1, 1, '第一章', NULL, 0, '正文A', 'EN A', 2)"
                    )
                    db.execSQL(
                        "INSERT INTO chapters (id, bookId, title, section, chapterIndex, content, translatedContent, status) " +
                            "VALUES (2, 1, '第二章', NULL, 1, '正文B', NULL, 0)"
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        return factory.create(configuration).writableDatabase
    }

    /** 手工建 v15 库：books/chapters/llm_profiles 均为 v15 终态（缺 room_master_table，Room 打开时执行迁移并校验）。 */
    private fun createV15Database(context: Context, name: String): SupportSQLiteDatabase {
        val factory = FrameworkSQLiteOpenHelperFactory()
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(15) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE books (" +
                            "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "title TEXT NOT NULL, filePath TEXT NOT NULL, " +
                            "totalChapters INTEGER NOT NULL, " +
                            "lastReadChapterId INTEGER, lastReadOffset INTEGER NOT NULL DEFAULT 0, " +
                            "lastReadAt INTEGER NOT NULL, createdAt INTEGER NOT NULL, " +
                            "languageMode TEXT NOT NULL DEFAULT 'zh', " +
                            "sourceLanguage TEXT NOT NULL DEFAULT 'zh', " +
                            "format TEXT NOT NULL DEFAULT 'txt', coverPath TEXT)"
                    )
                    db.execSQL(
                        "CREATE TABLE chapters (" +
                            "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "bookId INTEGER NOT NULL, title TEXT NOT NULL, section TEXT, " +
                            "chapterIndex INTEGER NOT NULL, content TEXT NOT NULL, " +
                            "translatedContent TEXT, status INTEGER NOT NULL, errorMessage TEXT, " +
                            "translationRunId INTEGER NOT NULL DEFAULT 0, " +
                            "FOREIGN KEY(bookId) REFERENCES books(id) ON DELETE CASCADE)"
                    )
                    db.execSQL("CREATE INDEX index_books_lastReadChapterId ON books(lastReadChapterId)")
                    db.execSQL("CREATE INDEX index_chapters_bookId ON chapters(bookId)")
                    db.execSQL(
                        "CREATE TABLE llm_profiles (" +
                            "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "name TEXT NOT NULL, apiKey TEXT NOT NULL, apiBase TEXT NOT NULL, model TEXT NOT NULL, " +
                            "chapterMaxChars INTEGER NOT NULL, maxOutputTokens INTEGER NOT NULL, " +
                            "enableThinking INTEGER NOT NULL, enableExplainThinking INTEGER NOT NULL, " +
                            "autoTranslateNext INTEGER NOT NULL, temperature REAL NOT NULL, topP REAL NOT NULL, " +
                            "isActive INTEGER NOT NULL)"
                    )
                    db.execSQL(
                        "INSERT INTO books (id, title, filePath, totalChapters, lastReadChapterId, lastReadOffset, lastReadAt, createdAt) " +
                            "VALUES (1, '测试书', '/sdcard/a.txt', 2, 1, 42, 1000, 2000)"
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        return factory.create(configuration).writableDatabase
    }

    /** 手工建 v16 库：v15 终态 + reading_time_daily（缺 room_master_table，Room 打开时执行迁移并校验）。 */
    private fun createV16Database(context: Context, name: String): SupportSQLiteDatabase {
        val factory = FrameworkSQLiteOpenHelperFactory()
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(16) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE books (" +
                            "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "title TEXT NOT NULL, filePath TEXT NOT NULL, " +
                            "totalChapters INTEGER NOT NULL, " +
                            "lastReadChapterId INTEGER, lastReadOffset INTEGER NOT NULL DEFAULT 0, " +
                            "lastReadAt INTEGER NOT NULL, createdAt INTEGER NOT NULL, " +
                            "languageMode TEXT NOT NULL DEFAULT 'zh', " +
                            "sourceLanguage TEXT NOT NULL DEFAULT 'zh', " +
                            "format TEXT NOT NULL DEFAULT 'txt', coverPath TEXT)"
                    )
                    db.execSQL(
                        "CREATE TABLE chapters (" +
                            "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "bookId INTEGER NOT NULL, title TEXT NOT NULL, section TEXT, " +
                            "chapterIndex INTEGER NOT NULL, content TEXT NOT NULL, " +
                            "translatedContent TEXT, status INTEGER NOT NULL, errorMessage TEXT, " +
                            "translationRunId INTEGER NOT NULL DEFAULT 0, " +
                            "FOREIGN KEY(bookId) REFERENCES books(id) ON DELETE CASCADE)"
                    )
                    db.execSQL(
                        "CREATE TABLE llm_profiles (" +
                            "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "name TEXT NOT NULL, apiKey TEXT NOT NULL, apiBase TEXT NOT NULL, model TEXT NOT NULL, " +
                            "chapterMaxChars INTEGER NOT NULL, maxOutputTokens INTEGER NOT NULL, " +
                            "enableThinking INTEGER NOT NULL, enableExplainThinking INTEGER NOT NULL, " +
                            "autoTranslateNext INTEGER NOT NULL, temperature REAL NOT NULL, topP REAL NOT NULL, " +
                            "isActive INTEGER NOT NULL)"
                    )
                    db.execSQL(
                        "CREATE TABLE reading_time_daily (" +
                            "bookId INTEGER NOT NULL, epochDay INTEGER NOT NULL, seconds INTEGER NOT NULL, " +
                            "PRIMARY KEY(bookId, epochDay), " +
                            "FOREIGN KEY(bookId) REFERENCES books(id) ON UPDATE NO ACTION ON DELETE CASCADE)"
                    )
                    db.execSQL("CREATE INDEX index_books_lastReadChapterId ON books(lastReadChapterId)")
                    db.execSQL("CREATE INDEX index_chapters_bookId ON chapters(bookId)")
                    db.execSQL("CREATE INDEX index_reading_time_daily_bookId ON reading_time_daily(bookId)")
                    db.execSQL(
                        "INSERT INTO books (id, title, filePath, totalChapters, lastReadChapterId, lastReadOffset, lastReadAt, createdAt) " +
                            "VALUES (1, '测试书', '/sdcard/a.txt', 2, 1, 42, 1000, 2000)"
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        return factory.create(configuration).writableDatabase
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
            val violations = c.count
            assertTrue("存在外键约束违规 ($violations 条)", violations == 0)
        }
    }
}
