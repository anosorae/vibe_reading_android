package com.vibereading.app.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.vibereading.app.log.AppLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * 读取偏好，失败（文件损坏/IO 错误）时落日志并回退空偏好。
 *
 * 各偏好域共用：此前 6 处各自写 `.catch { emit(emptyPreferences()) }` 且不落日志，
 * 用户「设置莫名回到默认」时在「设置 → 调试 → 日志」里查不到任何线索。
 * 注意 [catch] 对协程取消是透明的，不会把取消当成读取失败。
 */
internal fun DataStore<Preferences>.safeData(logMessage: String): Flow<Preferences> =
    data.catch { e ->
        AppLog.put(logMessage, e)
        emit(emptyPreferences())
    }

/**
 * App 偏好的组合根：把六个互不相关的偏好域装配在同一个 DataStore 上。
 *
 * 此前本类自身承担了全部偏好域的读写（约 270 行、16 个公开成员），
 * 改一处设置得在一个大类里找；现在各域各有自己的类，本类只负责装配，
 * 调用方按域访问（`settingsRepo.reading.settings`、`settingsRepo.bookshelf.sort`…）。
 *
 * 构造签名保持不变：`AppNavigation` / 各 ViewModel / 测试的接线无需改动。
 */
class SettingsRepository(
    context: Context,
    store: DataStore<Preferences> = context.dataStore
) {
    /** 阅读设置（字号/边距/翻页/排版）与夜间模式。 */
    val reading = ReadingSettingsStore(store)

    /** 全局主题（亮暗模式 + 强调色）。 */
    val theme = ThemeSettingsStore(store)

    /** 书架偏好（布局/排序/顺序）。 */
    val bookshelf = BookshelfPrefsStore(store)

    /** Web 伴读服务开关（ADR-005）。 */
    val companion = CompanionPrefsStore(store)

    /** DataStore 旧 LLM 键 → Room 的一次性迁移。 */
    val llmLegacy = LlmLegacyKeysStore(store)

    /** 替换净化规则（阅读时只作用于展示文本）。 */
    val textRules = TextRulePrefsStore(store)
}
