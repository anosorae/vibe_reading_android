package com.vibereading.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.vibereading.app.data.local.dao.BookDao
import com.vibereading.app.data.local.dao.BookGroupDao
import com.vibereading.app.data.local.dao.ChapterDao
import com.vibereading.app.data.local.dao.LlmCredentialDao
import com.vibereading.app.data.local.dao.LlmModelDao
import com.vibereading.app.data.local.dao.LlmProfileDao
import com.vibereading.app.data.local.dao.ReadingTimeDao
import com.vibereading.app.data.local.entity.BookEntity
import com.vibereading.app.data.local.entity.BookGroupEntity
import com.vibereading.app.data.local.entity.ChapterEntity
import com.vibereading.app.data.local.entity.LlmCredentialEntity
import com.vibereading.app.data.local.entity.LlmProfileEntity
import com.vibereading.app.data.local.entity.LlmProviderModelEntity
import com.vibereading.app.data.local.entity.ReadingTimeEntity

/**
 * 本地库（Room v22：阅读时长与书籍解耦，删书保留历史统计；LLM 配置支持服务商、
 * 推理强度与上下文窗口，按服务商记忆 API Key 并缓存模型列表）。
 *
 * 不再兼容旧版本 App：v2→v17 的迁移链已删除，后续 schema 变更从 v17 起
 * 重新累积 `MIGRATION_17_18` / `MIGRATION_18_19` / `MIGRATION_19_20` / `MIGRATION_20_21` /
 * `MIGRATION_21_22`…。旧版本数据库将被 Room 按版本不匹配拒绝打开。
 */
@Database(
    entities = [
        BookEntity::class,
        ChapterEntity::class,
        LlmProfileEntity::class,
        ReadingTimeEntity::class,
        BookGroupEntity::class,
        LlmCredentialEntity::class,
        LlmProviderModelEntity::class
    ],
    version = 22,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun chapterDao(): ChapterDao
    abstract fun llmProfileDao(): LlmProfileDao
    abstract fun llmCredentialDao(): LlmCredentialDao
    abstract fun llmModelDao(): LlmModelDao
    abstract fun readingTimeDao(): ReadingTimeDao
    abstract fun bookGroupDao(): BookGroupDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /**
         * v17 → v18：`llm_profiles` 用新表重建，新增 `providerId` / `contextWindow` /
         * `reasoningEffort` / `explainReasoningEffort`；旧的两个布尔开关转换为推理档位
         * （开启→`high`，关闭→`none`），服务商按历史 API Base 推断。
         *
         * SQL 字面量是 v18 结构快照，不要引用领域常量（LlmDefaults / 服务商目录）。
         */
        val MIGRATION_17_18: Migration = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `llm_profiles_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `apiKey` TEXT NOT NULL,
                        `apiBase` TEXT NOT NULL,
                        `model` TEXT NOT NULL,
                        `contextWindow` INTEGER NOT NULL,
                        `chapterMaxChars` INTEGER NOT NULL,
                        `maxOutputTokens` INTEGER NOT NULL,
                        `reasoningEffort` TEXT NOT NULL,
                        `explainReasoningEffort` TEXT NOT NULL,
                        `autoTranslateNext` INTEGER NOT NULL,
                        `temperature` REAL NOT NULL,
                        `topP` REAL NOT NULL,
                        `isActive` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `llm_profiles_new` (
                        `id`, `name`, `providerId`, `apiKey`, `apiBase`, `model`, `contextWindow`,
                        `chapterMaxChars`, `maxOutputTokens`, `reasoningEffort`, `explainReasoningEffort`,
                        `autoTranslateNext`, `temperature`, `topP`, `isActive`
                    )
                    SELECT
                        `id`, `name`,
                        CASE
                            WHEN `apiBase` LIKE '%opencode.ai/inference/go%' THEN 'opencode-go'
                            WHEN `apiBase` LIKE '%opencode.ai/inference%' THEN 'opencode-zen'
                            WHEN `apiBase` LIKE '%api.deepseek.com%' THEN 'deepseek'
                            WHEN `apiBase` LIKE '%open.bigmodel.cn/api/coding/%' THEN 'zhipu-coding-plan'
                            WHEN `apiBase` LIKE '%open.bigmodel.cn%' OR `apiBase` LIKE '%api.z.ai%' THEN 'zhipuai'
                            WHEN `apiBase` LIKE '%api.kimi.com/coding/%' THEN 'kimi-for-coding'
                            WHEN `apiBase` LIKE '%api.moonshot%' THEN 'moonshotai'
                            WHEN `apiBase` LIKE '%coding.dashscope.aliyuncs.com%' THEN 'qwen-coding-plan'
                            WHEN `apiBase` LIKE '%dashscope%' THEN 'alibaba-dashscope'
                            WHEN `apiBase` LIKE '%volces.com/api/coding/%' THEN 'ark-coding-plan'
                            WHEN `apiBase` LIKE '%volces.com%' THEN 'volcengine-ark'
                            WHEN `apiBase` LIKE '%api.minimax%' OR `apiBase` LIKE '%api.minimaxi%' THEN 'minimax'
                            WHEN `apiBase` LIKE '%siliconflow%' THEN 'siliconflow'
                            WHEN `apiBase` LIKE '%tokenhub.tencentmaas.com%' THEN 'tencent-tokenhub'
                            WHEN `apiBase` LIKE '%lkeap.cloud.tencent.com/coding%' THEN 'tencent-coding-plan'
                            WHEN `apiBase` LIKE '%api.stepfun.com/step_plan%' THEN 'stepfun-step-plan'
                            WHEN `apiBase` LIKE '%api.stepfun.com%' THEN 'stepfun'
                            WHEN `apiBase` LIKE '%token-plan-cn.xiaomimimo.com%' THEN 'xiaomi-token-plan'
                            WHEN `apiBase` LIKE '%sensenova%' THEN 'sensenova'
                            WHEN `apiBase` LIKE '%api.openai.com%' THEN 'openai'
                            WHEN `apiBase` LIKE '%api.anthropic.com%' THEN 'anthropic'
                            WHEN `apiBase` LIKE '%generativelanguage.googleapis.com%' THEN 'google'
                            WHEN `apiBase` LIKE '%openrouter.ai%' THEN 'openrouter'
                            WHEN `apiBase` LIKE '%api.groq.com%' THEN 'groq'
                            WHEN `apiBase` LIKE '%api.x.ai%' THEN 'xai'
                            WHEN `apiBase` LIKE '%api.mistral.ai%' THEN 'mistral'
                            ELSE 'custom-openai'
                        END,
                        `apiKey`, `apiBase`, `model`, 128000, `chapterMaxChars`, `maxOutputTokens`,
                        CASE WHEN `enableThinking` = 1 THEN 'high' ELSE 'none' END,
                        CASE WHEN `enableExplainThinking` = 1 THEN 'high' ELSE 'none' END,
                        `autoTranslateNext`, `temperature`, `topP`, `isActive`
                    FROM `llm_profiles`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `llm_profiles`")
                db.execSQL("ALTER TABLE `llm_profiles_new` RENAME TO `llm_profiles`")
            }
        }

        /**
         * v18 → v19：新增 `llm_credentials`（按 `providerId + apiBase` 记住 API Key），
         * 并从已有档案回填：同一组 `(providerId, apiBase)` 以活跃档案优先（其次较早的 id），
         * `apiBase` 去掉首尾空白与末尾 `/`，与运行时归一化口径一致；空 Key 不写入。
         *
         * SQL 字面量是 v19 结构快照，不要引用领域常量。
         */
        val MIGRATION_18_19: Migration = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `llm_credentials` (
                        `providerId` TEXT NOT NULL,
                        `apiBase` TEXT NOT NULL,
                        `apiKey` TEXT NOT NULL,
                        PRIMARY KEY(`providerId`, `apiBase`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `llm_credentials` (`providerId`, `apiBase`, `apiKey`)
                    SELECT trim(`providerId`), rtrim(trim(`apiBase`), '/'), trim(`apiKey`)
                    FROM `llm_profiles`
                    WHERE trim(`providerId`) != ''
                        AND rtrim(trim(`apiBase`), '/') != ''
                        AND trim(`apiKey`) != ''
                    ORDER BY `isActive` DESC, `id` ASC
                    """.trimIndent()
                )
            }
        }

        /**
         * v19 → v20：新增 `llm_provider_models`，按 `(providerId, apiBase, modelId)` 缓存
         * 远程 `/models` 返回的模型与元数据；不迁移旧数据（旧库没有缓存，回退内置目录）。
         *
         * SQL 字面量是 v20 结构快照，不要引用领域常量。
         */
        val MIGRATION_19_20: Migration = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `llm_provider_models` (
                        `providerId` TEXT NOT NULL,
                        `apiBase` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `contextWindow` INTEGER,
                        `maxOutputTokens` INTEGER,
                        `reasoningSupported` INTEGER,
                        `reasoningToggle` INTEGER NOT NULL,
                        `efforts` TEXT NOT NULL,
                        `supportsTemperature` INTEGER,
                        `supportsTopP` INTEGER,
                        `sortIndex` INTEGER NOT NULL,
                        PRIMARY KEY(`providerId`, `apiBase`, `modelId`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * v20 → v21：未知模型可手动填写推理强度原值，新增两个自定义推理强度列。
         */
        val MIGRATION_20_21: Migration = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `llm_profiles` ADD COLUMN `reasoningEffortCustom` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE `llm_profiles` ADD COLUMN `explainReasoningEffortCustom` TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        /**
         * v21 → v22：`reading_time_daily` 去掉到 `books` 的级联外键（保留全部历史行），
         * 使删书只清内容与进度、不抹掉已累计阅读时长。
         */
        val MIGRATION_21_22: Migration = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reading_time_daily_new` (
                        `bookId` INTEGER NOT NULL,
                        `epochDay` INTEGER NOT NULL,
                        `seconds` INTEGER NOT NULL,
                        PRIMARY KEY(`bookId`, `epochDay`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `reading_time_daily_new` (`bookId`, `epochDay`, `seconds`)
                    SELECT `bookId`, `epochDay`, `seconds` FROM `reading_time_daily`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `reading_time_daily`")
                db.execSQL("ALTER TABLE `reading_time_daily_new` RENAME TO `reading_time_daily`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reading_time_daily_bookId` ON `reading_time_daily` (`bookId`)"
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "vibe_reading"
                )
                    .addMigrations(
                        MIGRATION_17_18,
                        MIGRATION_18_19,
                        MIGRATION_19_20,
                        MIGRATION_20_21,
                        MIGRATION_21_22
                    )
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
