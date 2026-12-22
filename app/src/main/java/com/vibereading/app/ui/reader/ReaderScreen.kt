package com.vibereading.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import com.vibereading.app.domain.model.ReadingSettings
import com.vibereading.app.domain.parser.TextPurifier
import com.vibereading.app.ui.reader.components.CatalogGroup
import com.vibereading.app.ui.reader.components.LlmSettingsSheetActions
import com.vibereading.app.ui.reader.components.LocalParagraphTextMeasurer
import com.vibereading.app.ui.reader.components.TextSelectionState
import com.vibereading.app.ui.reader.pagination.BookWindow
import com.vibereading.app.ui.reader.pagination.PageStyle
import com.vibereading.app.ui.reader.pagination.ReaderFonts
import com.vibereading.app.ui.reader.pagination.SimFlipState
import com.vibereading.app.ui.theme.ReaderBgPresets
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
fun ReaderScreen(
    vm: ReaderViewModel,
    onBack: () -> Unit,
    onOpenTextReplaceRules: () -> Unit = {}
) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewportSize = IntSize(
            width = with(density) { maxWidth.roundToPx() },
            height = with(density) { maxHeight.roundToPx() }
        )
        ReaderScreenContent(vm, onBack, viewportSize, onOpenTextReplaceRules)
    }
}

@Composable
private fun ReaderScreenContent(
    vm: ReaderViewModel,
    onBack: () -> Unit,
    viewportSize: IntSize,
    onOpenTextReplaceRules: () -> Unit
) {
    // 高频流式正文字段从主界面状态中剥离：翻译 streaming 期间每个 chunk 只触发
    // TranslationStatusPanel 内部重组，ReaderScreen / 正文 / 覆盖层不整屏重组。
    val stableStateFlow = remember(vm) {
        vm.uiState.map { it.withoutStreamingText() }.distinctUntilChanged()
    }
    val stableInitial = remember(vm) { vm.uiState.value.withoutStreamingText() }
    val state by stableStateFlow.collectAsState(initial = stableInitial)
    val streamingTextFlow = remember(vm) {
        vm.uiState.map { ReaderStreamingTextState.from(it) }.distinctUntilChanged()
    }
    val streamingInitial = remember(vm) { ReaderStreamingTextState.from(vm.uiState.value) }
    val streamingTextState = streamingTextFlow.collectAsState(initial = streamingInitial)
    val llmEdit by vm.llmEditState.collectAsState()
    val llmModels by vm.llmModelsState.collectAsState()
    val bookSearch by vm.bookSearchState.collectAsState()
    val context = LocalContext.current
    val density = LocalDensity.current
    val settings = state.readingSettings
    val backgroundValue = if (state.nightMode) ReaderBgPresets.DarkNight
    else ReaderBgPresets.all.getOrElse(settings.bgColorIndex) { ReaderBgPresets.WarmCream }
    val background by rememberUpdatedState(backgroundValue)
    val isDark = state.nightMode || ReaderBgPresets.isDark(settings.bgColorIndex)
    val paletteValue = remember(isDark) { ReaderPalette.of(isDark) }
    val palette by rememberUpdatedState(paletteValue)
    // 阅读器 chrome 强调色取自阅读器色板，不随全局主题 accent 变化（独立视觉世界）
    val accent by rememberUpdatedState(paletteValue.accent)
    // 底栏四按钮/中英切换/章节滑块这类交互强调控件跟随外部主题色（用户选的个性化色），
    // 与固定的 chrome 表面形成「纸面稳定、强调个性化」的分工
    val themeAccent = MaterialTheme.colorScheme.primary
    val isPagerMode = settings.pageFlipMode != ReadingSettings.FLIP_SCROLL
    val anyOverlayVisible = state.toolbarVisible || state.catalogVisible ||
        state.settingsVisible || state.llmSettingsVisible ||
        bookSearch.barVisible || bookSearch.sheetVisible

    val measurer = rememberTextMeasurer()
    val backgroundMeasurer = rememberTextMeasurer(cacheSize = 8)
    val (cnFont, enFont) = remember(
        settings.customFontUri, settings.enCustomFontUri, settings.fontId, settings.enFontId
    ) { ReaderFonts.readerFontFamilies(context, settings) }
    val pageStyle = remember(settings, density, state.mode, cnFont, enFont) {
        PageStyle.of(settings, density, state.mode, cnFont, enFont)
    }
    val layout = rememberReaderLayoutSpec(settings, pageStyle, palette, viewportSize)
    // 替换净化规则只改展示文本；scope 按书名匹配，规则集变更时指纹变化触发滚动/分页缓存重建。
    val ruleFingerprint = remember(state.bookTitle, state.replaceRules) {
        TextPurifier.fingerprint(state.replaceRules, state.bookTitle)
    }
    val purifier = remember(ruleFingerprint) {
        if (state.replaceRules.isEmpty()) null else TextPurifier(state.replaceRules, state.bookTitle)
    }
    // 分页指纹只含**影响排版**的字段：当前章的 id 与译文长度。不含 status/errorMessage——
    // 翻译状态变化（IN_PROGRESS→DONE）若重建窗口，pagerState.pageCount 会在程序化跳章后突变，
    // 表现为「下一章跳到最后一页」；后台预译下一章写库也不会改当前章指纹，画面不跳动，
    // 邻居译文由切章时的 recenterSync 重新排版取得。
    val paginationFingerprint = remember(state.chapters, ruleFingerprint) {
        val chapterPart = state.chapters.find { it.id == state.activeChapterId }
            ?.let { "${it.id}:${it.translatedContent?.length ?: -1}" }.orEmpty()
        "$chapterPart|$ruleFingerprint"
    }
    val window = remember(measurer, state.mode, state.sourceLanguage, paginationFingerprint, isPagerMode) {
        BookWindow(
            chapters = state.chapters,
            style = pageStyle,
            mode = state.mode,
            sourceLanguage = state.sourceLanguage,
            contentWidthPx = layout.geometry.contentWidthPx,
            contentHeightPx = layout.geometry.contentHeightPx,
            measurer = measurer,
            backgroundMeasurer = { backgroundMeasurer },
            displayDensity = density.density,
            displayFontScale = density.fontScale,
            purifier = purifier
        )
    }
    SideEffect { window.updateChapterSource(state.chapters) }

    val pagerState = androidx.compose.runtime.key(readerProcessGeneration) {
        rememberPagerState(initialPage = 0) { window.pageCount }
    }
    val scope = rememberCoroutineScope()
    val simFlip = remember { SimFlipState() }
    val curlController = remember(scope, simFlip) { ReaderCurlController(simFlip, scope) }
    val selectionState = remember { TextSelectionState() }
    val overlayRuntime = rememberReaderOverlayRuntime()
    val pagerSession = rememberReaderPagerSession(
        pagerState, scope, window, pageStyle, layout.geometry.contentWidthPx,
        layout.geometry.contentHeightPx, isPagerMode, state,
        vm::updateProgress, { id, offset -> vm.navigateTo(id, offset) }
    )
    val scrollSession = rememberReaderScrollSession(
        isPagerMode, state, pageStyle.titleMode, purifier, ruleFingerprint, vm::updateProgress
    )

    SideEffect {
        curlController.update(
            ReaderCurlController.Config(
                pagerState, window, state.mode, layout, density,
                background.toArgb(), measurer
            )
        )
    }
    LaunchedEffect(state.mode, viewportSize) { curlController.cancelAndCleanup() }

    val bookHasNoChapters = state.chaptersLoaded && state.chapters.isEmpty()
    val opening = !bookHasNoChapters && (
        !state.restoreReady || (isPagerMode && window.pageCount == 0) ||
            (isPagerMode && pagerSession.isRestyling) ||
            (!isPagerMode && state.chapters.isNotEmpty() && scrollSession.chunks.isEmpty())
        )
    LaunchedEffect(opening) {
        if (!opening) {
            withFrameNanos { }
            vm.onFirstContentReady()
        }
    }

    LaunchedEffect(isPagerMode, scrollSession.listState, pagerState) {
        val scrolling = if (isPagerMode) snapshotFlow { pagerState.isScrollInProgress }
        else snapshotFlow { scrollSession.listState.isScrollInProgress }
        scrolling.collect { inProgress ->
            if (inProgress) {
                selectionState.clear()
                vm.dismissDictPopup()
                vm.dismissExplainPopup()
            }
        }
    }
    LaunchedEffect(pagerState.currentPage, state.mode, state.activeChapterId, state.chapters) {
        selectionState.clear()
        vm.dismissExplainPopup()
    }
    LaunchedEffect(
        state.toolbarVisible, state.catalogVisible, state.settingsVisible, state.llmSettingsVisible
    ) {
        if (anyOverlayVisible) {
            selectionState.clear()
            vm.dismissExplainPopup()
        }
    }

    val leaveReader = ReaderSystemUiEffects(
        toolbarHidden = !anyOverlayVisible,
        hideStatusBar = settings.hideStatusBar,
        hideNavigationBar = settings.hideNavigationBar,
        isDark = isDark,
        background = background,
        scope = scope,
        syncProgress = {
            pagerSession.syncProgressBeforeFlush(isPagerMode, window, vm::updateProgress)
        },
        flushProgress = vm::flushProgress,
        onBack = onBack,
        resumeReadingTime = vm::resumeReadingTime,
        pauseReadingTime = vm::pauseReadingTime,
        flushReadingTime = vm::flushReadingTime,
        interceptLeave = { vm.handleBookSearchBack() }
    )

    val overlayVisibleState = rememberUpdatedState(anyOverlayVisible)
    val popupVisibleState = rememberUpdatedState(state.dictQueryWord != null || state.explainWord != null)
    val oneHandModeState = rememberUpdatedState(settings.oneHandMode)
    val gestureState = remember {
        ReaderGestureState(
            overlayVisible = { overlayVisibleState.value },
            popupVisible = { popupVisibleState.value },
            oneHandMode = { oneHandModeState.value }
        )
    }
    // adapter 只持有稳定引用（vm/session），每次重组刷新其中读取最新 state 的闭包：
    // 刷新是副作用而非组合计算结果，放 SideEffect，避免在组合期写可变字段。
    val screenActions = remember(vm) { ReaderScreenActions(vm) }
    SideEffect {
        screenActions.update(
            leaveReader = leaveReader,
            goPage = { page ->
                pagerSession.goPage(
                    page, window, settings.pageFlipMode, state.chapters, state.activeChapterId,
                    curlController, { id, offset -> vm.navigateTo(id, offset) }
                )
            },
            jumpTo = { id ->
                if (isPagerMode) pagerSession.jumpTo(id) { chapterId, offset -> vm.navigateTo(chapterId, offset) }
                else scrollSession.jumpTo(id) { chapterId, offset -> vm.navigateTo(chapterId, offset) }
            },
            jumpBy = { delta ->
                val index = state.chapters.indexOfFirst { it.id == state.activeChapterId }
                val target = when {
                    delta < 0 && index > 0 -> state.chapters[index - 1].id
                    delta > 0 && index in 0 until state.chapters.lastIndex -> state.chapters[index + 1].id
                    else -> null
                }
                if (target != null) {
                    if (isPagerMode) pagerSession.jumpTo(target) { id, offset -> vm.navigateTo(id, offset) }
                    else scrollSession.jumpTo(target) { id, offset -> vm.navigateTo(id, offset) }
                }
            },
            openTextRules = onOpenTextReplaceRules
        )
        // 书内搜索跳转通道：与目录跳转同一对 session 入口（分页带 offset、滚动带 offset），
        // 注册到 VM 供控制器跳命中/恢复位置时调用（SideEffect 每组合刷新闭包，与 screenActions 同模式）
        vm.searchJumpToPosition = { id, offset ->
            if (isPagerMode) {
                pagerSession.jumpTo(id, offset) { chapterId, chapterOffset -> vm.navigateTo(chapterId, chapterOffset) }
            } else {
                scrollSession.jumpTo(id, offset) { chapterId, chapterOffset -> vm.navigateTo(chapterId, chapterOffset) }
            }
        }
    }

    // 搜索高亮门控：会话活跃且展示净化指纹未变才渲染命中区间（指纹变化时只导航不高亮）
    val currentPurifierFingerprint = if (purifier == null) "" else ruleFingerprint
    val searchHitForRender = if (
        bookSearch.active && bookSearch.purifierFingerprint == currentPurifierFingerprint
    ) {
        bookSearch.currentHit()
    } else {
        null
    }
    val contentInteractions = remember(
        anyOverlayVisible, simFlip.isRunning, overlayRuntime, searchHitForRender, state.sourceLanguage
    ) {
        ReaderContentInteractions(
            selectionState = if (anyOverlayVisible || simFlip.isRunning) null else selectionState,
            bubbleEnabled = !anyOverlayVisible,
            onIllustrationClick = { overlayRuntime.previewIllustrationPath = it },
            searchHit = searchHitForRender,
            searchSourceLanguage = state.sourceLanguage
        )
    }
    val catalogGroups = remember(state.chapters) { buildCatalogGroups(state.chapters) }
    val overlayModel = ReaderOverlayModel(
        state, layout, window, pagerState, catalogGroups, opening, isPagerMode, isDark,
        background, accent, themeAccent, llmEdit, llmModels, purifier, bookSearch
    )
    val gestureKey = ReaderGestureLayoutKey(
        settings.paddingH, settings.paddingV, layout.geometry.statusBarPx, layout.geometry.navBarPx,
        viewportSize
    )

    Box(
        Modifier.fillMaxSize().background(background)
            .onGloballyPositioned { overlayRuntime.containerWindowOffset = it.positionInWindow() }
            .readingTimeInteractions(vm::onReadingInteraction)
            .readerContentGestures(
                isPagerMode, settings.pageFlipMode, pagerState, window, selectionState,
                curlController, gestureState, screenActions, gestureKey
            )
    ) {
        CompositionLocalProvider(LocalParagraphTextMeasurer provides measurer) {
            ReaderContentSurface(
                state, isPagerMode, window, pagerState, scrollSession, layout,
                contentInteractions, simFlip, background, accent, isDark
            )
        }
        ReaderContentOverlays(
            overlayModel, overlayRuntime, selectionState, density, screenActions, streamingTextState
        )
    }
    ReaderModalOverlays(overlayModel, screenActions)
}

/**
 * 阅读时长交互信号：Initial 隧道观察根布局的全部指针事件（按下/移动/滚轮），
 * 只观察不消费，不影响任何现有手势。目录/设置等弹层是独立窗口、其中触摸不经此，
 * 由打开按钮的触摸与章节跳转事件兜底重置（口径：任何交互后 2 分钟无操作即暂停计时）。
 * key 用 Unit：闭包只会捕获首个 lambda 实例，vm 与其方法在整个屏幕存续期内不变。
 */
private fun Modifier.readingTimeInteractions(onInteract: () -> Unit): Modifier =
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Press ||
                    event.type == PointerEventType.Move ||
                    event.type == PointerEventType.Scroll ||
                    event.type == PointerEventType.PanMove
                ) {
                    onInteract()
                }
            }
        }
    }
