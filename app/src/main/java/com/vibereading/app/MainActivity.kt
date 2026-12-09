package com.vibereading.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.vibereading.app.ui.navigation.AppNavigation
import com.vibereading.app.ui.theme.VibeReadingTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    /** 外部应用「打开方式 / 分享」送进来的待导入文件；交给 AppNavigation 消费一次后置空。 */
    private val pendingOpenUri = MutableStateFlow<Uri?>(null)

    /** 最近一次已派发给导入流程的外部 intent 指纹，用来识别 Activity 重建后的重复投递。 */
    private var handledOpenFingerprint: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        restorePendingOpen(savedInstanceState)
        setContent {
            VibeReadingTheme {
                AppNavigation(
                    pendingOpenUri = pendingOpenUri,
                    onPendingOpenConsumed = { pendingOpenUri.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // singleTop：App 已在前台时外部再次打开/分享，复用本实例而不是新压一层
        setIntent(intent)
        val uri = ExternalOpenIntent.uriOf(intent) ?: return
        handledOpenFingerprint = ExternalOpenIntent.fingerprint(intent)
        pendingOpenUri.value = uri
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // 进程被杀后从最近任务恢复时 getIntent() 仍是原 intent：保存已处理指纹，
        // 避免把同一本书再导一遍；尚未消费的 URI 也一并保留，恢复后继续导入
        handledOpenFingerprint?.let { outState.putString(STATE_HANDLED_OPEN_FINGERPRINT, it) }
        pendingOpenUri.value?.let { outState.putString(STATE_PENDING_OPEN_URI, it.toString()) }
    }

    /**
     * 冷启动 / Activity 重建时决定是否派发外部打开请求：
     * - 当前 intent 是新的外部打开请求（指纹与已处理的不同）→ 派发；
     * - 否则恢复上次尚未消费的 URI（重建发生在导入完成前）；
     * - 都没命中则什么都不做（普通桌面启动、已消费 intent 的重建）。
     */
    private fun restorePendingOpen(savedInstanceState: Bundle?) {
        handledOpenFingerprint = savedInstanceState?.getString(STATE_HANDLED_OPEN_FINGERPRINT)
        val currentUri = ExternalOpenIntent.uriOf(intent)
        val currentFingerprint = ExternalOpenIntent.fingerprint(intent)
        pendingOpenUri.value = if (currentUri != null && currentFingerprint != handledOpenFingerprint) {
            handledOpenFingerprint = currentFingerprint
            currentUri
        } else {
            savedInstanceState?.getString(STATE_PENDING_OPEN_URI)?.let(Uri::parse)
        }
    }

    private companion object {
        const val STATE_PENDING_OPEN_URI = "state_pending_open_uri"
        const val STATE_HANDLED_OPEN_FINGERPRINT = "state_handled_open_fingerprint"
    }
}
