package com.vibereading.app.ui.theme

import android.app.Activity
import android.os.Build
import android.view.View
import android.view.Window
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.vibereading.app.data.repository.SettingsRepository
import com.vibereading.app.domain.model.AppAccent
import com.vibereading.app.domain.model.ThemeMode
import com.vibereading.app.domain.model.ThemeSettings

// ── 稳定系统栏 insets（沉浸式切换时不归零，防止非阅读页布局跳动） ──
// 阅读器隐藏系统栏后 WindowInsets.systemBars 归零，但非阅读页的 Scaffold 需要稳定的参考尺寸；
// 此 CompositionLocal 由 VibeReadingTheme 内的 StableSystemBarInsetsProvider 提供，
// 缓存系统栏最大尺寸（只增不减），确保从阅读器返回时布局不跳动。
val LocalStableSystemBarInsets = compositionLocalOf { WindowInsets(0) }

/**
 * 当前主题解析后的深浅（`themeMode` 已折算成系统/浅色/深色），**不是** `isSystemInDarkTheme()`。
 * 需要按「自己这块表面是深是浅」挑色时用它（例：目录抽屉是 Material 表面，
 * 取主题深浅；阅读器正文背景的深浅要用 `ReaderBgPresets.isDark`）。
 */
val LocalIsDarkTheme = staticCompositionLocalOf { false }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StableSystemBarInsetsProvider(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val statusBarPx = WindowInsets.systemBarsIgnoringVisibility.getTop(density)
    val navBarPx = WindowInsets.systemBarsIgnoringVisibility.getBottom(density)
    val cachedTop = remember { mutableIntStateOf(statusBarPx) }
    val cachedBottom = remember { mutableIntStateOf(navBarPx) }
    if (statusBarPx > cachedTop.intValue) cachedTop.intValue = statusBarPx
    if (navBarPx > cachedBottom.intValue) cachedBottom.intValue = navBarPx
    val stableInsets = WindowInsets(
        top = with(density) { maxOf(statusBarPx, cachedTop.intValue).toDp() },
        bottom = with(density) { maxOf(navBarPx, cachedBottom.intValue).toDp() }
    )
    CompositionLocalProvider(LocalStableSystemBarInsets provides stableInsets) {
        content()
    }
}

/**
 * 全局主题（对齐 Legado themeMode / ThemeConfig）：
 * themeMode = 跟随系统 / 浅色 / 深色；accent = 原木 / 黛蓝 / 苔绿 / 藕荷 / 墨白。
 * 阅读器页面的背景色/文字色由 ReadingSettings + ReaderBgPresets 独立控制，不依赖本主题。
 *
 * 全部 colorScheme（原木在本文件、其余四档在 PaletteSchemes.kt）必须把 M3 的色彩角色**全部**显式填上：未填的角色会静默落回
 * `lightColorScheme()`/`darkColorScheme()` 的 Material 基线值（淡紫调），而底部弹窗、
 * 对话框、下拉菜单、`surfaceTint` 恰好都读这些角色 —— 只填常用角色会得到「暖米底上
 * 浮出一层淡紫弹窗」。`python tools/check_theme_contrast.py` 会检查是否有遗漏。
 */
@Composable
fun VibeReadingTheme(
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val settingsRepo = remember { SettingsRepository(context) }
    val settings by settingsRepo.theme.settings.collectAsState(initial = ThemeSettings())

    val systemDark = isSystemInDarkTheme()
    val dark = when (settings.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemDark
    }

    val colorScheme = when (settings.accent) {
        AppAccent.VIBE -> if (dark) vibeDarkColorScheme() else vibeColorScheme()
        AppAccent.INDIGO -> if (dark) indigoDarkColorScheme() else indigoColorScheme()
        AppAccent.MOSS -> if (dark) mossDarkColorScheme() else mossColorScheme()
        AppAccent.LOTUS -> if (dark) lotusDarkColorScheme() else lotusColorScheme()
        AppAccent.INK -> if (dark) inkDarkColorScheme() else inkColorScheme()
    }

    // 状态栏/导航栏的明暗图标跟随主题（阅读器 SideEffect 执行顺序在 Theme 之后，可覆盖）。
    // 栏底色只在 API 35 以下生效：API 35 起 targetSdk 35 的应用被强制边到边，
    // statusBarColor/navigationBarColor 已被系统忽略，此时由各页面自己铺满背景。
    val view = LocalView.current
    // Compose 视图的 context 可能是 ContextThemeWrapper，逐层解包到 Activity；
    // 解不到会让下面的系统栏图标明暗设置整段失效（状态栏白图标压在浅底上）。
    val activity = view.context.findActivity()
    SideEffect {
        val window = activity?.window ?: return@SideEffect
        val applyBarAppearance = {
            if (Build.VERSION.SDK_INT < 35) {
                window.statusBarColor = colorScheme.background.toArgb()
                window.navigationBarColor = colorScheme.background.toArgb()
            }
            applySystemBarAppearance(window, view, dark = dark)
        }
        applyBarAppearance()
        // 首次组合时窗口可能尚未 attach（insetsController 为空，设置会静默丢弃）；
        // post 保证 attach 后再应用一次，避免状态栏白图标压在浅色底上。
        view.post { applyBarAppearance() }
    }

    // 从其他 App / 系统页面返回时，部分 Android 15 设备会清掉窗口的 appearance 位；
    // 回到前台（ON_START/ON_RESUME）后重新应用一次，状态栏/导航栏图标明暗始终跟着主题。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, activity, dark, colorScheme) {
        val window = activity?.window
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START || event == Lifecycle.Event.ON_RESUME) {
                view.post {
                    if (window != null) {
                        if (Build.VERSION.SDK_INT < 35) {
                            window.statusBarColor = colorScheme.background.toArgb()
                            window.navigationBarColor = colorScheme.background.toArgb()
                        }
                        applySystemBarAppearance(window, view, dark = dark)
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    StableSystemBarInsetsProvider {
        CompositionLocalProvider(LocalIsDarkTheme provides dark) {
            MaterialTheme(
                colorScheme = colorScheme,
                typography = AppTypography,
                shapes = AppShapes,
                content = content
            )
        }
    }
}

/**
 * 全局排版：沿用 M3 默认字阶，只把**正文类角色**的行高放松一些。
 * M3 默认行高按拉丁文设计（bodyMedium 14/20 ≈ 1.43），中文字面填满 em 框，
 * 同样的行高在中英混排段落里偏挤。不调整字号，避免影响各处既有版式。
 */
val AppTypography: Typography = Typography().run {
    copy(
        bodyLarge = bodyLarge.copy(lineHeight = 26.sp),
        bodyMedium = bodyMedium.copy(lineHeight = 22.sp),
        bodySmall = bodySmall.copy(lineHeight = 18.sp)
    )
}

/**
 * 圆角刻度：本轮钮 4 / 小控件 8 / 卡片与输入框 12 / 底部弹窗与图片块 16。 */
val AppShapes: Shapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp)
)

/**
 * 阅读器弹窗的固定 Material 皮肤：目录/阅读设置/翻译配置这类阅读页内的大表单弹窗
 * 包一层原木（Vibe）色系的 colorScheme，使其内部所有 M3 控件（开关/输入框/按钮/文字）
 * 都用阅读器自己的暖纸配色，**不随全局主题 accent 变化**——与 [com.vibereading.app.ui.reader.ReaderChromeColors]
 * 同属「阅读器是独立视觉世界」的口径。App 侧同组件仍跑在 VibeReadingTheme 下，互不影响。
 * 字阶与圆角沿用全局刻度，只覆盖色彩。
 */
@Composable
fun ReaderSheetTheme(
    isDark: Boolean,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (isDark) vibeDarkColorScheme() else vibeColorScheme(),
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}

// ── 原木 (Vibe) ──

private fun vibeColorScheme() = lightColorScheme(
    primary = VibeColors.Sienna,
    onPrimary = VibeColors.White,
    primaryContainer = VibeColors.SiennaContainer,
    onPrimaryContainer = VibeColors.OnSiennaContainer,
    inversePrimary = VibeDarkColors.Primary,
    secondary = VibeColors.Sage,
    onSecondary = VibeColors.White,
    secondaryContainer = VibeColors.SageLight,
    onSecondaryContainer = VibeColors.OnSageLight,
    tertiary = VibeColors.Tertiary,
    onTertiary = VibeColors.OnTertiary,
    tertiaryContainer = VibeColors.AmberLight,
    onTertiaryContainer = VibeColors.OnAmberLight,
    error = VibeColors.RedMuted,
    onError = VibeColors.White,
    errorContainer = VibeColors.RedContainer,
    onErrorContainer = VibeColors.OnRedContainer,
    background = VibeColors.Cream,
    onBackground = VibeColors.Charcoal,
    surface = VibeColors.Cream,
    onSurface = VibeColors.Charcoal,
    surfaceVariant = VibeColors.Parchment,
    onSurfaceVariant = VibeColors.WarmGray,
    surfaceTint = VibeColors.Sienna,
    surfaceDim = VibeColors.Linen,
    surfaceBright = VibeColors.White,
    surfaceContainerLowest = VibeColors.White,
    surfaceContainerLow = Color(0xFFF7F3EB),
    surfaceContainer = VibeColors.Parchment,
    surfaceContainerHigh = VibeColors.Linen,
    surfaceContainerHighest = Color(0xFFEAE3D8),
    outline = VibeColors.Outline,
    outlineVariant = VibeColors.Sand,
    scrim = Color.Black,
    inverseSurface = VibeColors.Ink,
    inverseOnSurface = VibeColors.Cream
)

private fun vibeDarkColorScheme() = darkColorScheme(
    primary = VibeDarkColors.Primary,
    onPrimary = VibeDarkColors.OnPrimary,
    primaryContainer = VibeDarkColors.PrimaryContainer,
    onPrimaryContainer = VibeDarkColors.OnPrimaryContainer,
    inversePrimary = VibeColors.Sienna,
    secondary = VibeDarkColors.Secondary,
    onSecondary = VibeDarkColors.OnSecondary,
    secondaryContainer = VibeDarkColors.SecondaryContainer,
    onSecondaryContainer = VibeDarkColors.OnSecondaryContainer,
    tertiary = VibeDarkColors.Tertiary,
    onTertiary = VibeDarkColors.OnTertiary,
    tertiaryContainer = VibeDarkColors.TertiaryContainer,
    onTertiaryContainer = VibeDarkColors.OnTertiaryContainer,
    error = VibeDarkColors.Error,
    onError = VibeDarkColors.OnError,
    errorContainer = VibeDarkColors.ErrorContainer,
    onErrorContainer = VibeDarkColors.OnErrorContainer,
    background = VibeDarkColors.Background,
    onBackground = VibeDarkColors.OnBackground,
    surface = VibeDarkColors.Surface,
    onSurface = VibeDarkColors.OnSurface,
    surfaceVariant = VibeDarkColors.SurfaceVariant,
    onSurfaceVariant = VibeDarkColors.OnSurfaceVariant,
    surfaceTint = VibeDarkColors.Primary,
    surfaceDim = VibeDarkColors.Background,
    surfaceBright = VibeDarkColors.ContainerHighest,
    surfaceContainerLowest = VibeDarkColors.ContainerLowest,
    surfaceContainerLow = VibeDarkColors.ContainerLow,
    surfaceContainer = VibeDarkColors.Container,
    surfaceContainerHigh = VibeDarkColors.ContainerHigh,
    surfaceContainerHighest = VibeDarkColors.ContainerHighest,
    outline = VibeDarkColors.Outline,
    outlineVariant = VibeDarkColors.OutlineVariant,
    scrim = Color.Black,
    inverseSurface = VibeDarkColors.InverseSurface,
    inverseOnSurface = VibeDarkColors.InverseOnSurface
)


internal fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}


/**
 * 统一设置系统栏图标明暗（浅色底 → 深色图标）。
 * 同时写 WindowCompat 接口与 API 30+ appearance 位：部分 Android 15 设备只写旧版
 * systemUiVisibility 时 SystemUI 仍按白图标绘制，或后续 show() 会清掉 appearance。
 */
fun applySystemBarAppearance(window: Window, view: View, dark: Boolean) {
    val controller = WindowCompat.getInsetsController(window, view)
    controller.isAppearanceLightStatusBars = !dark
    controller.isAppearanceLightNavigationBars = !dark
    if (Build.VERSION.SDK_INT >= 30) {
        window.insetsController?.setSystemBarsAppearance(
            if (!dark) {
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            } else {
                0
            },
            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        )
    }
}
