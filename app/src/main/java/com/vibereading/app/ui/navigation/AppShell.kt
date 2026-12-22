package com.vibereading.app.ui.navigation

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.vibereading.app.ui.bookshelf.ShelfMetrics
import com.vibereading.app.ui.bookshelf.BookshelfScreen
import com.vibereading.app.ui.bookshelf.BookshelfViewModel
import com.vibereading.app.ui.settings.SettingsScreen
import com.vibereading.app.ui.settings.SettingsViewModel
import com.vibereading.app.ui.stats.StatisticsScreen
import com.vibereading.app.ui.stats.StatisticsViewModel
import com.vibereading.app.ui.theme.LocalIsDarkTheme
import com.vibereading.app.ui.theme.LocalStableSystemBarInsets
import kotlinx.coroutines.launch

internal enum class AppTab(val label: String, val icon: ImageVector) {
    BOOKSHELF("书架", Icons.AutoMirrored.Filled.MenuBook),
    STATISTICS("统计", Icons.Filled.BarChart),
    SETTINGS("设置", Icons.Filled.Settings)
}

/**
 * 三栏导航外壳（书架 / 统计 / 设置）。
 *
 * 布局是**悬浮 overlay** 而非 Scaffold bottomBar：Tab 内容铺满整屏（玻璃底栏下方
 * 也有内容可透出），底部滚动余量作为参数下发到各页滚动容器；液态玻璃底栏与
 * 加号按钮悬浮在底部系统安全区之上。页面内容每帧录进 [captureLayer]，
 * 玻璃容器据此绘制实时背景模糊（材质与降级口径见 [LiquidGlassSurface]）。
 */
@Composable
internal fun AppShell(
    bookshelfVm: BookshelfViewModel,
    statsVm: StatisticsViewModel,
    settingsVm: SettingsViewModel,
    onOpenBook: (Long) -> Unit,
    onOpenLogs: () -> Unit,
    onOpenLlmSettings: () -> Unit,
    onOpenTranslationParams: () -> Unit,
    onOpenTextReplaceRules: () -> Unit,
    onOpenAbout: () -> Unit,
    coverTransition: @Composable (Long) -> Modifier,
    externalOpenUri: Uri? = null,
    onExternalOpenConsumed: () -> Unit = {}
) {
    // 三栏内容横向翻页：底栏点按与滑动手势共用同一个 PagerState。
    // 选中态从 settledPage 派生（吸附落页后才切换），避免拖过半页时底栏胶囊与 FAB 提前闪现；
    // PagerState 自带 saveable，旋转/进程重建后仍停在原来那一栏。
    val tabs = AppTab.entries
    val pagerState = rememberPagerState { tabs.size }
    // 选中态：点按后立即切换（高亮与色调跟手），手势拖动仍以落定页为准，
    // 避免拖过半页时选中态/FAB 提前闪烁；胶囊位置本身直接跟随 PagerState 的实时偏移。
    var selectedTab by remember { mutableStateOf(tabs[pagerState.settledPage]) }
    LaunchedEffect(pagerState) {
        // 用「滚动是否进行中 + 落定页」同步：点按动画若被手势打断并滑回原页，
        // 落定页数值可能没变，必须在滚动结束时按实际落定页纠正选中态。
        snapshotFlow { pagerState.isScrollInProgress to pagerState.settledPage }
            .collect { (scrolling, settled) ->
                if (!scrolling) selectedTab = tabs[settled]
            }
    }
    val scope = rememberCoroutineScope()
    val selectTab: (AppTab) -> Unit = { tab ->
        selectedTab = tab
        scope.launch { pagerState.animateScrollToPage(tab.ordinal) }
    }

    // 数据订阅跟随宿主生命周期与当前 Tab：进入阅读器 / 二级设置页、App 退后台或滑到其它 Tab 时
    // 暂停书架与统计的 Room 流，避免后台随进度/译文写库反复执行整本书架查询、排序与统计聚合。
    LifecycleStartEffect(selectedTab) {
        when (selectedTab) {
            AppTab.BOOKSHELF -> {
                bookshelfVm.onScreenActive()
                statsVm.onBackground()
            }
            AppTab.STATISTICS -> {
                bookshelfVm.onScreenInactive()
                statsVm.onForeground()
            }
            AppTab.SETTINGS -> {
                bookshelfVm.onScreenInactive()
                statsVm.onBackground()
            }
        }
        onStopOrDispose {
            bookshelfVm.onScreenInactive()
            statsVm.onBackground()
        }
    }

    val isDark = LocalIsDarkTheme.current
    val stableInsets = LocalStableSystemBarInsets.current

    // 底部滚动余量：从各页 Scaffold 的导航栏 inset 之上，再垫出「距手势区 12 + 条高 64 + 呼吸 16」，
    // 列表最后一项能完整滚出玻璃底栏
    val bottomChromePadding = ShelfMetrics.NavBarBottomGap +
        ShelfMetrics.NavBarHeight + ShelfMetrics.NavBarScrollBreath
    // 书架还有悬浮加号按钮：列表底部必须再让出整个按钮高度，否则滚到末尾时最后一本书被 FAB 压住
    val bookshelfBottomChromePadding = bottomChromePadding + ShelfMetrics.NavFabSize + 16.dp
    // 加号按钮底距：系统导航栏之上、玻璃底栏上方 12dp
    val fabBottomPadding = with(LocalDensity.current) {
        stableInsets.getBottom(this).toDp() + ShelfMetrics.NavBarBottomGap +
            ShelfMetrics.NavBarHeight + 12.dp
    }

    // 页面内容捕获层 + 帧失效信号：内容每帧重绘后自增，玻璃表面据此跟进重绘模糊底衬。
    // 背景模糊只在 API 31+ 可用，低版本不录制离屏层也不写帧信号，避免每帧无谓状态更新。
    val blurSupported = Build.VERSION.SDK_INT >= 31
    val captureLayer = rememberGraphicsLayer()
    val captureTick = remember { mutableIntStateOf(0) }

    // 上传书籍入口收在 AppShell：与玻璃加号按钮同层（原书架 Scaffold 的 FAB 槽位）。
    // TXT 与 EPUB 一起可选（ADR-002）；部分文件管理器对 epub 上报的 MIME 不规范，
    // 同时给出具体类型与 octet-stream 兜底（不用 */*，避免把任意文件都放进选择器）
    val context = LocalContext.current
    val fileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { bookshelfVm.uploadBook(context, it) }
    }

    // 外部应用「打开方式 / 分享」送来的文件：先切回书架 Tab（导入进度与结果横幅都在书架），
    // 再复用 ＋ 按钮的导入链路；成功后书架 ViewModel 置 pendingOpenBookId 自动打开新书
    LaunchedEffect(externalOpenUri) {
        val uri = externalOpenUri ?: return@LaunchedEffect
        pagerState.scrollToPage(AppTab.BOOKSHELF.ordinal)
        bookshelfVm.uploadBook(context, uri, autoOpenAfterImport = true)
        onExternalOpenConsumed()
    }

    val captureModifier: Modifier = if (blurSupported) {
        Modifier.drawWithContent {
            captureLayer.record { this@drawWithContent.drawContent() }
            drawContent()
            captureTick.intValue++
        }
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(captureModifier)
        ) {
            AppTabPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { tab ->
                when (tab) {
                    AppTab.BOOKSHELF -> BookshelfScreen(
                        vm = bookshelfVm,
                        onOpenBook = onOpenBook,
                        coverTransition = coverTransition,
                        bottomChromePadding = bookshelfBottomChromePadding
                    )
                    AppTab.STATISTICS -> StatisticsScreen(
                        vm = statsVm,
                        onOpenBook = onOpenBook,
                        bottomChromePadding = bottomChromePadding
                    )
                    AppTab.SETTINGS -> SettingsScreen(
                        vm = settingsVm,
                        onOpenLogs = onOpenLogs,
                        onOpenLlmSettings = onOpenLlmSettings,
                        onOpenTranslationParams = onOpenTranslationParams,
                        onOpenTextReplaceRules = onOpenTextReplaceRules,
                        onOpenAbout = onOpenAbout,
                        bottomChromePadding = bottomChromePadding
                    )
                }
            }
            // 底部渐隐：内容滚到玻璃底栏后先淡出成页面底色，再由玻璃底栏盖在上面；
            // 画在捕获层内部，玻璃底栏拿到的捕获画面也已带这层渐隐，不会透出半截书名/进度。
            // 渐隐顶与各页滚动容器底部预留对齐（bottomInset + bottomChromePadding，
            // 其中 bottomChromePadding = 12 + 52 + 16 = 80dp），不再额外多出一段渐隐空白。
            val bottomInsetDp = with(LocalDensity.current) { stableInsets.getBottom(this).toDp() }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(
                        bottomInsetDp + ShelfMetrics.NavBarBottomGap +
                            ShelfMetrics.NavBarHeight + ShelfMetrics.NavBarScrollBreath
                    )
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.07f to MaterialTheme.colorScheme.background.copy(alpha = 0.30f),
                            0.14f to MaterialTheme.colorScheme.background.copy(alpha = 0.72f),
                            0.20f to MaterialTheme.colorScheme.background.copy(alpha = 0.94f),
                            0.25f to MaterialTheme.colorScheme.background.copy(alpha = 0.99f),
                            0.4f to MaterialTheme.colorScheme.background,
                            1f to MaterialTheme.colorScheme.background
                        )
                    )
            )
        }

        if (selectedTab == AppTab.BOOKSHELF) {
            GlassAddBookFab(
                onClick = {
                    fileLauncher.launch(
                        arrayOf("text/plain", "application/epub+zip", "application/octet-stream")
                    )
                },
                isDark = isDark,
                captureLayer = captureLayer,
                captureTick = captureTick,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = ShelfMetrics.PagePadding, bottom = fabBottomPadding)
            )
        }

        GlassBottomBar(
            stableInsets = stableInsets,
            selectedTab = selectedTab,
            pagerState = pagerState,
            onSelect = selectTab,
            captureLayer = captureLayer,
            captureTick = captureTick,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

/**
 * 三栏内容的横向翻页容器。
 *
 * 单独抽出来是给「滑动切页」一个独立的 Compose 测试入口：AppShell 依赖三个
 * ViewModel，直接用手势测整套外壳成本过高。页 key 用枚举名固定，页面增删时
 * Pager 的保存状态按 key 恢复，不会错位。
 */
@Composable
internal fun AppTabPager(
    state: PagerState,
    modifier: Modifier = Modifier,
    content: @Composable (AppTab) -> Unit
) {
    HorizontalPager(
        state = state,
        modifier = modifier,
        key = { page -> AppTab.entries[page].name }
    ) { page ->
        content(AppTab.entries[page])
    }
}
