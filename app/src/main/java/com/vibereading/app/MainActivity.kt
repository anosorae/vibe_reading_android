package com.vibereading.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.vibereading.app.data.repository.SettingsRepository
import com.vibereading.app.domain.model.ThemeMode
import com.vibereading.app.domain.model.ThemeSettings
import com.vibereading.app.log.AppLog
import com.vibereading.app.ui.launch.LaunchBrandOverlay
import com.vibereading.app.ui.launch.LaunchBrandState
import com.vibereading.app.ui.navigation.AppNavigation
import com.vibereading.app.ui.theme.LocalIsDarkTheme
import com.vibereading.app.ui.theme.SystemBarOverride
import com.vibereading.app.ui.theme.VibeReadingTheme
import com.vibereading.app.ui.theme.applySystemBarAppearance
import com.vibereading.app.ui.theme.findActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : ComponentActivity() {

    /** 外部应用「打开方式 / 分享」送进来的待导入文件；交给 AppNavigation 消费一次后置空。 */
    private val pendingOpenUri = MutableStateFlow<Uri?>(null)

    /** 最近一次已派发给导入流程的外部 intent 指纹，用来识别 Activity 重建后的重复投递。 */
    private var handledOpenFingerprint: String? = null

    /** 系统启动页是否已放行；品牌页首帧合成后置 true（附兜底超时）。 */
    private var splashReleased = false

    override fun onCreate(savedInstanceState: Bundle?) {
        // 启动主题必须在 installSplashScreen() 之前定好：用户强制浅/深色且与系统相反时，
        // values-night 的启动底色会和 App 首帧对不上，这里先按偏好选显式变体。
        val startupTheme = readStartupTheme()
        val forcedDark = when (startupTheme?.themeMode) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM, null -> null
        }
        if (forcedDark != null) {
            setTheme(
                if (forcedDark) R.style.Theme_VibeReading_Starting_Dark
                else R.style.Theme_VibeReading_Starting_Light
            )
        }
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)

        // 品牌页首帧合成前一直保持系统启动页（图标、底色都一致，视觉上是同一张图在延续）；
        // 兜底超时防止数据异常时卡在启动页。
        splash.setKeepOnScreenCondition { !splashReleased }
        window.decorView.postDelayed({ splashReleased = true }, SPLASH_MAX_HOLD_MS)
        // 退出动画先停留再淡出：首帧「画完」不等于底层缓冲已经呈现，慢设备（软件渲染）
        // 上两者能差出一两秒；直接按默认动画退出会在系统启动页与品牌页之间露黑屏。
        // 停留 + 慢淡出把这段时间盖住，品牌页在下层呈现完成后自然接上。
        splash.setOnExitAnimationListener { provider ->
            provider.view.animate()
                .alpha(0f)
                .setStartDelay(SPLASH_EXIT_HOLD_MS)
                .setDuration(SPLASH_EXIT_FADE_MS)
                .withEndAction { provider.remove() }
                .start()
        }

        enableEdgeToEdge()
        restorePendingOpen(savedInstanceState)

        // 品牌页只在冷启动播一次：旋转、进程被杀后恢复都不重播
        val playBrand = savedInstanceState == null && !LaunchBrandState.played
        if (!playBrand) splashReleased = true
        // 品牌页底色必须与启动窗口一致（不能用 colorScheme.background：用户换主题色后
        // 页面底色会变，品牌页跟着变就会在系统启动页 → 品牌页之间跳一下）
        val launchBackground = Color(
            ContextCompat.getColor(
                this,
                when (forcedDark) {
                    true -> R.color.launch_background_dark
                    false -> R.color.launch_background_light
                    null -> R.color.launch_background
                }
            )
        )

        setContent {
            VibeReadingTheme(initialTheme = startupTheme) {
                Box(Modifier.fillMaxSize()) {
                    // 品牌页播放期间先不组合整个 App：首帧只画轻量的品牌页本身，底层缓冲
                    // 能尽快完成呈现，避免系统启动页退出后先露出一帧还没上屏的窗口（黑屏）。
                    // 品牌页不透明盖在上层，App 在其时间线内于下层完成组合即可。
                    var appContentReady by remember { mutableStateOf(!playBrand) }
                    if (appContentReady) {
                        AppNavigation(
                            pendingOpenUri = pendingOpenUri,
                            onPendingOpenConsumed = { pendingOpenUri.value = null }
                        )
                    }
                    var brandVisible by remember { mutableStateOf(playBrand) }
                    if (brandVisible) {
                        LaunchBrandOverlay(
                            backgroundColor = launchBackground,
                            onFirstFrame = {
                                splashReleased = true
                                appContentReady = true
                            },
                            onFinished = { brandVisible = false }
                        )
                    }
                    // 品牌页退出（内容真正显示）时窗口会重置系统栏 appearance 位；
                    // 在首帧后补回状态栏/导航栏图标明暗，避免白图标压在浅色底上。
                    val barView = LocalView.current
                    val barDark = LocalIsDarkTheme.current
                    LaunchedEffect(brandVisible, barDark) {
                        // 阅读器接管系统栏时跳过，避免品牌页补强逻辑覆盖阅读器自定义栏色/图标明暗。
                        if (!brandVisible && SystemBarOverride.current == null) {
                            withFrameNanos { }
                            val window = barView.context.findActivity()?.window ?: return@LaunchedEffect
                            applySystemBarAppearance(window, barView, barDark)
                            kotlinx.coroutines.delay(60)
                            if (SystemBarOverride.current == null) {
                                applySystemBarAppearance(window, barView, barDark)
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * 同步读取完整启动主题（亮暗 + 强调色），供首帧启动主题选择与 VibeReadingTheme 初始值使用；
     * 读取失败或超时返回 null，交给系统主题/默认值兜底（不阻塞启动）。
     */
    private fun readStartupTheme(): ThemeSettings? {
        val theme = try {
            runBlocking {
                withTimeoutOrNull(THEME_READ_TIMEOUT_MS) {
                    SettingsRepository(this@MainActivity).theme.settings.first()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.put("读取启动主题失败", e)
            return null
        }
        if (theme == null) {
            AppLog.put("读取启动主题超时，按系统主题启动")
        }
        return theme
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

        /**
         * 系统启动页最长保持时间：正常路径由品牌页首帧放行，这里只是防卡死的兜底。
         * 慢设备首帧可能要数秒，超时太短会抢在上屏前放掉启动页而露黑屏，故放宽到 4 秒。
         */
        const val SPLASH_MAX_HOLD_MS = 4000L

        /** 系统启动页退出前的停留：等底层首帧缓冲完成呈现，避免退出瞬间露黑。 */
        const val SPLASH_EXIT_HOLD_MS = 120L

        /** 系统启动页退出淡出时长：慢于默认动画，给下层品牌页留出呈现时间。 */
        const val SPLASH_EXIT_FADE_MS = 320L

        /** 启动前同步读主题偏好的上限：读不到就按 values-night 走，不拖慢启动。 */
        const val THEME_READ_TIMEOUT_MS = 150L
    }
}
