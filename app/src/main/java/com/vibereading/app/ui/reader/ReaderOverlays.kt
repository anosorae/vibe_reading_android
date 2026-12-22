package com.vibereading.app.ui.reader

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.toSize
import com.vibereading.app.domain.model.Chapter
import com.vibereading.app.domain.model.ReadingSettings
import com.vibereading.app.domain.parser.SourceLanguageDetector
import com.vibereading.app.domain.parser.TextPurifier
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.vibereading.app.ui.reader.components.BookSearchSheet
import com.vibereading.app.ui.reader.components.CatalogBottomSheet
import com.vibereading.app.ui.reader.components.CatalogGroup
import com.vibereading.app.ui.reader.components.DictPopup
import com.vibereading.app.ui.reader.components.ExplainPopup
import com.vibereading.app.ui.reader.components.IllustrationPreviewOverlay
import com.vibereading.app.ui.reader.components.LlmSettingsSheet
import com.vibereading.app.ui.reader.components.LlmSettingsSheetActions
import com.vibereading.app.ui.reader.components.LlmSettingsSheetUiState
import com.vibereading.app.ui.reader.components.PageInfoOverlays
import com.vibereading.app.ui.reader.components.ReaderSettingsSheet
import com.vibereading.app.ui.reader.components.SelectionHandles
import com.vibereading.app.ui.reader.components.SelectionToolbar
import com.vibereading.app.ui.reader.components.TextSelectionState
import com.vibereading.app.ui.reader.pagination.BookWindow
import com.vibereading.app.ui.theme.ReaderSheetTheme
import androidx.compose.foundation.pager.PagerState
import kotlinx.coroutines.flow.StateFlow

@Stable
class ReaderOverlayRuntime {
    var previewIllustrationPath by mutableStateOf<String?>(null)
    var dictAnchor by mutableStateOf(Offset.Zero)
    var containerWindowOffset by mutableStateOf(Offset.Zero)
    var bottomBarHeightDp by mutableFloatStateOf(0f)
}

@Composable
fun rememberReaderOverlayRuntime(): ReaderOverlayRuntime = remember { ReaderOverlayRuntime() }

data class ReaderOverlayModel(
    val state: ReaderUiState,
    val layout: ReaderLayoutSpec,
    val window: BookWindow,
    val pagerState: PagerState,
    val catalogGroups: List<CatalogGroup>,
    val opening: Boolean,
    val isPagerMode: Boolean,
    val isDark: Boolean,
    val background: Color,
    /** 阅读器固定强调色（目录/弹窗/打开过渡），不随全局主题 */
    val accent: Color,
    /** 外部主题强调色：底栏四按钮、中英切换、章节滑块这类交互控件用 */
    val themeAccent: Color,
    /** LLM 配置编辑会话状态（编辑草稿/测试结果），来自 LlmEditController */
    val llmEdit: LlmEditState,
    /** 活跃服务商的全部可用模型（缓存 + 目录兜底） */
    val llmModels: LlmProviderModelsState = LlmProviderModelsState(),
    /** 替换净化规则：标题在页眉/目录也要与正文展示一致 */
    val purifier: TextPurifier? = null,
    /** 书内搜索会话状态（结果页/搜索条/恢复弹窗共用） */
    val bookSearch: BookSearchUiState = BookSearchUiState()
)

interface ReaderOverlayActions : LlmSettingsSheetActions {
    fun leaveReader()
    fun switchMode(mode: String)
    fun jumpChapterBy(delta: Int)
    fun jumpToChapter(id: Long)
    fun toggleCatalog()
    fun openLlmSettings()
    fun retryTranslation(id: Long)
    fun toggleSettings()
    fun dismissCatalog()
    fun updateReadingSettings(settings: ReadingSettings)
    fun dismissSettings()
    fun lookupWord(word: String)
    fun explainWord(word: String, paragraph: String)
    fun openTextReplaceRules()
    fun dismissDictPopup()
    fun dismissExplainPopup()
    // 书内搜索
    fun openBookSearch()
    fun searchInBook(word: String)
    fun dismissBookSearchSheet()
    fun submitBookSearch(query: String, isRegex: Boolean, usePurifiedText: Boolean)
    fun stopBookSearch()
    fun setBookSearchOptions(isRegex: Boolean, usePurifiedText: Boolean)
    fun jumpToBookSearchHit(index: Int)
    fun prevBookSearchHit()
    fun nextBookSearchHit()
    fun showBookSearchMainMenu()
    fun exitBookSearch()
    fun confirmBookSearchRestore()
    fun declineBookSearchRestore()
}

/** 内容内覆盖层与 modal 的唯一 z-order。 */
@Composable
fun BoxScope.ReaderContentOverlays(
    model: ReaderOverlayModel,
    runtime: ReaderOverlayRuntime,
    selectionState: TextSelectionState,
    density: Density,
    actions: ReaderOverlayActions,
    streamingTextState: State<ReaderStreamingTextState>
) {
    val state = model.state
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    AnimatedVisibility(
        visible = model.opening,
        enter = EnterTransition.None,
        exit = fadeOut(tween(280)),
        modifier = Modifier.fillMaxSize()
    ) {
        ReaderOpeningShade(
            state.bookTitle.ifEmpty { "正在打开" }, model.background,
            model.layout.palette.titleText, model.accent
        )
    }
    if (model.isPagerMode && model.window.pageCount > 0 && !state.toolbarVisible && !model.bookSearch.barVisible) {
        PageInfoOverlays(model.window, state.chapters, state.activeChapterId, model.pagerState, model.layout, model.purifier)
    }
    AnimatedVisibility(
        state.toolbarVisible,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = Modifier.align(Alignment.TopCenter)
    ) {
        ReaderTopToolbar(
            state.bookTitle, state.mode, state.activeChapter?.status, model.background,
            model.themeAccent, model.isDark,
            actions::leaveReader, actions::switchMode,
            onSearchClick = actions::openBookSearch
        )
    }

    val activeNeedsTranslation = state.mode == "en" || state.sourceLanguage == SourceLanguageDetector.EN
    AnimatedVisibility(
        state.toolbarVisible,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = Modifier.align(Alignment.BottomCenter).onGloballyPositioned {
            runtime.bottomBarHeightDp = with(density) { it.size.height.toDp() }.value
        }
    ) {
        ReaderBottomBar(
            chapters = state.chapters,
            activeChapterId = state.activeChapterId,
            barColor = model.background,
            isDark = model.isDark,
            isRetryEnabled = activeNeedsTranslation && !state.isStreaming && state.activeChapter?.status in setOf(
                Chapter.STATUS_DONE, Chapter.STATUS_FAILED, Chapter.STATUS_IN_PROGRESS
            ),
            onPrev = { actions.jumpChapterBy(-1) },
            onNext = { actions.jumpChapterBy(1) },
            onChapterJump = actions::jumpToChapter,
            onToggleCatalog = actions::toggleCatalog,
            onOpenLlmSettings = actions::openLlmSettings,
            onRetry = { state.activeChapterId?.let(actions::retryTranslation) },
            onOpenSettings = actions::toggleSettings
        )
    }
    AnimatedVisibility(
        model.bookSearch.active && model.bookSearch.barVisible,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = Modifier.align(Alignment.BottomCenter).onGloballyPositioned {
            runtime.bottomBarHeightDp = with(density) { it.size.height.toDp() }.value
        }
    ) {
        ReaderSearchBar(
            hitCount = model.bookSearch.hits.size,
            currentIndex = model.bookSearch.currentIndex,
            currentChapterTitle = model.bookSearch.currentHit()?.chapterTitle,
            barColor = model.background,
            isDark = model.isDark,
            onPrev = actions::prevBookSearchHit,
            onNext = actions::nextBookSearchHit,
            onOpenResults = actions::openBookSearch,
            onMainMenu = actions::showBookSearchMainMenu,
            onExit = actions::exitBookSearch
        )
    }
    val activeChapter = state.activeChapter
    val showStatusPanel = state.isStreaming || (
        activeNeedsTranslation && activeChapter != null && activeChapter.status != Chapter.STATUS_DONE &&
            !state.catalogVisible && !state.settingsVisible && !state.llmSettingsVisible &&
            !model.bookSearch.barVisible
        )
    TranslationStatusPanel(
        state, streamingTextState, model.layout.pageStyle, model.isDark, runtime.bottomBarHeightDp,
        model.layout.geometry.navBarPx, showStatusPanel
    )
    if (selectionState.isSelecting && selectionState.showToolbar) {
        SelectionToolbar(
            selectionState,
            model.layout.palette,
            onLookup = { word ->
                runtime.dictAnchor = selectionState.popupPosition
                selectionState.clear()
                actions.lookupWord(word)
            },
            onExplain = { word ->
                runtime.dictAnchor = selectionState.popupPosition
                val paragraph = selectionState.paragraphText
                selectionState.clear()
                actions.explainWord(word, paragraph)
            },
            onCopy = { word ->
                clipboard.setText(AnnotatedString(word))
                Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                selectionState.clear()
            },
            onDismissRequest = selectionState::dismissToolbar,
            onSearchInBook = { word ->
                selectionState.clear()
                actions.searchInBook(word)
            }
        )
    }
    SelectionHandles(
        selectionState, model.layout.palette, density, runtime.containerWindowOffset
    )
    state.dictQueryWord?.let { word ->
        DictPopup(
            word, state.dictEntry, state.dictLoading, runtime.dictAnchor,
            model.layout.palette, model.layout.pageStyle, actions::dismissDictPopup
        )
    }
    state.explainWord?.let { word ->
        ExplainPopup(
            word, state.explainResult, state.explainLoading, state.explainError,
            runtime.dictAnchor, model.layout.palette, model.layout.pageStyle, actions::dismissExplainPopup
        )
    }
    runtime.previewIllustrationPath?.let { path ->
        IllustrationPreviewOverlay(path) { runtime.previewIllustrationPath = null }
    }
}

/** Modal 保持在内容 Box 之后，位于所有内容内覆盖层之上。 */
@Composable
fun ReaderModalOverlays(model: ReaderOverlayModel, actions: ReaderOverlayActions) {
    val state = model.state
    // 阅读页内的弹窗全部包在固定的 ReaderSheetTheme 里：容器与内部 M3 控件都是
    // 阅读器自己的暖纸配色，不随全局主题 accent 变化（与目录抽屉同一口径）
    ReaderSheetTheme(isDark = model.isDark) {
        if (state.catalogVisible) {
            CatalogBottomSheet(
                model.catalogGroups, state.activeChapterId,
                accentColor = model.accent, isDark = model.isDark,
                actions::jumpToChapter, actions::dismissCatalog, purifier = model.purifier
            )
        }
        if (state.settingsVisible) {
            ReaderSettingsSheet(
                state.readingSettings, model.accent, actions::updateReadingSettings, actions::dismissSettings,
                onOpenTextRules = {
                    actions.dismissSettings()
                    actions.openTextReplaceRules()
                },
                activeRuleCount = state.replaceRules.count { it.isEnabled },
                textRulesEnabled = state.replaceRulesEnabled
            )
        }
        if (state.llmSettingsVisible) {
            val sheetState = remember(
                state.llmSettings, state.profiles, state.activeProfileId, model.llmEdit, model.llmModels
            ) {
                LlmSettingsSheetUiState(
                    llmSettings = state.llmSettings,
                    profiles = state.profiles,
                    activeProfileId = state.activeProfileId,
                    edit = model.llmEdit,
                    models = model.llmModels
                )
            }
            LlmSettingsSheet(sheetState, actions, model.isDark)
        }
        if (model.bookSearch.sheetVisible) {
            BookSearchSheet(
                state = model.bookSearch,
                accentColor = model.accent,
                isDark = model.isDark,
                onDismiss = actions::dismissBookSearchSheet,
                onSubmit = actions::submitBookSearch,
                onStop = actions::stopBookSearch,
                onOptionsChanged = actions::setBookSearchOptions,
                onHitClick = actions::jumpToBookSearchHit
            )
        }
        if (model.bookSearch.restorePromptVisible) {
            AlertDialog(
                onDismissRequest = actions::declineBookSearchRestore,
                title = { Text("恢复搜索前的位置") },
                text = { Text("是否回到搜索前的阅读位置？") },
                confirmButton = {
                    TextButton(onClick = actions::confirmBookSearchRestore) { Text("恢复") }
                },
                dismissButton = {
                    TextButton(onClick = actions::declineBookSearchRestore) { Text("留在当前位置") }
                }
            )
        }
    }
}
