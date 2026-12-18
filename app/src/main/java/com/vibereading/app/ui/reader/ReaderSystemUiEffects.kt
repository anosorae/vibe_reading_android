package com.vibereading.app.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.vibereading.app.ui.theme.ReaderSystemBarOverride
import com.vibereading.app.ui.theme.SystemBarOverride
import com.vibereading.app.ui.theme.applySystemBars
import com.vibereading.app.ui.theme.findActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 生命周期 flush、返回处理与阅读器系统栏效果。 */
@Composable
fun ReaderSystemUiEffects(
    toolbarHidden: Boolean,
    hideStatusBar: Boolean,
    hideNavigationBar: Boolean,
    isDark: Boolean,
    background: Color,
    scope: CoroutineScope,
    syncProgress: () -> Unit,
    flushProgress: suspend () -> Unit,
    onBack: () -> Unit,
    resumeReadingTime: () -> Unit = {},
    pauseReadingTime: () -> Unit = {},
    flushReadingTime: suspend () -> Unit = {},
    /** 离场拦截：返回 true 表示本次返回已被消费（书内搜索退出/恢复弹窗），不离场也不藏系统栏。 */
    interceptLeave: () -> Boolean = { false }
): () -> Unit {
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current
    // Compose 视图的 context 可能是 ContextThemeWrapper，逐层解包到 Activity；
    // 直接 as? Activity 会在包壳场景下拿到 null，隐藏/恢复系统栏整段失效。
    val activity = view.context.findActivity()

    // DisposableEffect 只在 lifecycleOwner 变化时重注册，观察者闭包若直接捕获参数
    // 会一直持有首帧组合的 syncProgress（当时 window 为空 → chapterOfPage 恒 null，
    // ON_STOP 的「先按当前页同步再落盘」实际一直是 no-op）。经 rememberUpdatedState
    // 转发，观察者拿到的恒为最新组合的闭包（含当前 window/isPagerMode）。
    val currentSyncProgress by rememberUpdatedState(syncProgress)
    val currentFlushProgress by rememberUpdatedState(flushProgress)
    val currentResumeReadingTime by rememberUpdatedState(resumeReadingTime)
    val currentPauseReadingTime by rememberUpdatedState(pauseReadingTime)
    val currentFlushReadingTime by rememberUpdatedState(flushReadingTime)

    val restoreSystemBars = {
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).apply {
                show(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            }
        }
    }
    val leaveReader: () -> Unit = leave@{
        if (interceptLeave()) return@leave
        restoreSystemBars()
        syncProgress()
        currentPauseReadingTime()
        scope.launch {
            currentFlushReadingTime()
            flushProgress()
            onBack()
        }
        Unit
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> currentResumeReadingTime()
                Lifecycle.Event.ON_STOP -> {
                    currentPauseReadingTime()
                    currentSyncProgress()
                    scope.launch {
                        currentFlushReadingTime()
                        currentFlushProgress()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(Unit) {
        // 进入阅读器即接管系统栏：VibeReadingTheme 读取该覆盖，切后台回前台时
        // 生命周期观察者会优先应用阅读器栏色/图标明暗，不再被全局主题覆盖。
        SystemBarOverride.current = ReaderSystemBarOverride(dark = isDark, background = background)
        onDispose {
            // 清掉覆盖后 VibeReadingTheme 会重组并按全局主题重新应用系统栏外观。
            SystemBarOverride.current = null
            restoreSystemBars()
        }
    }
    BackHandler(onBack = leaveReader)

    LaunchedEffect(toolbarHidden, hideStatusBar, hideNavigationBar) {
        val window = activity?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, view).apply {
            if (toolbarHidden && hideNavigationBar) hide(WindowInsetsCompat.Type.navigationBars())
            else show(WindowInsetsCompat.Type.navigationBars())
            if (toolbarHidden && hideStatusBar) hide(WindowInsetsCompat.Type.statusBars())
            else show(WindowInsetsCompat.Type.statusBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
    SideEffect {
        // 阅读背景或深浅变化时更新覆盖并立即应用（API 35+ 只写图标明暗，不写栏底色）。
        SystemBarOverride.current = ReaderSystemBarOverride(dark = isDark, background = background)
        activity?.window?.let { window ->
            applySystemBars(window, view, dark = isDark, background = background)
        }
    }
    return leaveReader
}
