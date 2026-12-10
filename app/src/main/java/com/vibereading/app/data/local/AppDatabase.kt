package com.vibereading.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.vibereading.app.data.local.dao.BookDao
import com.vibereading.app.data.local.dao.BookGroupDao
import com.vibereading.app.data.local.dao.ChapterDao
import com.vibereading.app.data.local.dao.LlmProfileDao
import com.vibereading.app.data.local.dao.ReadingTimeDao
import com.vibereading.app.data.local.entity.BookEntity
import com.vibereading.app.data.local.entity.BookGroupEntity
import com.vibereading.app.data.local.entity.ChapterEntity
import com.vibereading.app.data.local.entity.LlmProfileEntity
import com.vibereading.app.data.local.entity.ReadingTimeEntity

/**
 * 本地库（Room v17 基线 schema）。
 *
 * 不再兼容旧版本 App：v2→v17 的全部手写迁移链已删除，后续 schema 变更从 v17 起
 * 重新累积 `MIGRATION_17_18`…。旧版本数据库将被 Room 按版本不匹配拒绝打开。
 */
@Database(
    entities = [BookEntity::class, ChapterEntity::class, LlmProfileEntity::class, ReadingTimeEntity::class, BookGroupEntity::class],
    version = 17,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun chapterDao(): ChapterDao
    abstract fun llmProfileDao(): LlmProfileDao
    abstract fun readingTimeDao(): ReadingTimeDao
    abstract fun bookGroupDao(): BookGroupDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "vibe_reading"
                ).build()
                INSTANCE = instance
                instance
            }
        }
    }
}
