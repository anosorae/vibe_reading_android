package com.vibereading.app.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.security.SecureRandom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Web 伴读服务的开关与 Token（ADR-005）；由 [SettingsRepository.companion] 提供。 */
class CompanionPrefsStore(private val store: DataStore<Preferences>) {

    private object Keys {
        val ENABLED = booleanPreferencesKey("web_companion_enabled")
        val TOKEN = stringPreferencesKey("web_companion_token")
    }

    /**
     * 伴读服务期望开启状态。
     * 注意：**不随 App 启动自动拉起**——每次启动都被 `AppNavigation` 归为关闭，
     * 由用户在设置页手动开启（前台服务不该在用户没要求时自出现）。
     */
    val enabled: Flow<Boolean> = store.safeData("读取伴读开关失败，回退默认值")
        .map { prefs -> prefs[Keys.ENABLED] ?: false }

    suspend fun saveEnabled(enabled: Boolean) {
        store.edit { prefs -> prefs[Keys.ENABLED] = enabled }
    }

    /**
     * 伴读 Token：首次开启时生成并持久化，之后跨服务重启、App 进程重启都保持不变，
     * 直到用户手动「重新生成 Token」。旧版本没有这个键，首次读取时补生成。
     */
    val token: Flow<String?> = store.safeData("读取伴读 Token 失败，回退为重新生成")
        .map { prefs -> prefs[Keys.TOKEN]?.takeIf { it.isNotBlank() } }

    /** 读取已有 Token；不存在时生成一个并落库（稳定 Token 的单一入口）。 */
    suspend fun ensureToken(): String {
        token.first()?.let { return it }
        val generated = newCompanionToken()
        store.edit { prefs -> prefs[Keys.TOKEN] = generated }
        return generated
    }

    /** 用户主动更换 Token：生成新值并落库，旧地址与浏览器 Cookie 随即失效。 */
    suspend fun regenerateToken(): String {
        val generated = newCompanionToken()
        store.edit { prefs -> prefs[Keys.TOKEN] = generated }
        return generated
    }
}

/** 128-bit 随机 Token，URL 安全字符集（去掉 0/O、1/l/I 等易混淆字符）。 */
internal fun newCompanionToken(): String {
    val alphabet = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    val random = SecureRandom()
    return buildString { repeat(24) { append(alphabet[random.nextInt(alphabet.length)]) } }
}
