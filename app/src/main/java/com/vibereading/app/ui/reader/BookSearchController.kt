package com.vibereading.app.ui.reader

import com.vibereading.app.domain.model.Chapter
import com.vibereading.app.domain.model.ReadingPosition
import com.vibereading.app.domain.model.ReplaceRule
import com.vibereading.app.domain.parser.BookTextSearcher
import com.vibereading.app.domain.parser.SourceLanguageDetector
import com.vibereading.app.domain.parser.TextPurifier
import com.vibereading.app.log.AppLog
import com.vibereading.app.ui.reader.content.ReadingContent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 一条书内搜索命中（只搜原文侧段落，不含译文/插图段/章节标题）。
 *
 * @param sourceOffset 跳转用的章节原文 offset（净化后搜索时按段落区间收口近似，见控制器注释）；
 * @param displayRange 在**展示文本**（当前净化指纹下）中的高亮区间，被净化规则改没时为 null；
 * @param translatedPresent 该段搜索时是否有译文（决定原文是否在当前模式正文中可见，见 [originalInBody]）。
 */
data class BookSearchHit(
    val chapterId: Long,
    val chapterTitle: String,
    val paragraphIndex: Int,
    val paragraphSourceStart: Int,
    val sourceOffset: Int,
    val displayRange: IntRange?,
    val snippet: String,
    val snippetHitStart: Int,
    val snippetHitLength: Int,
    val translatedPresent: Boolean
)

/** 书内搜索会话状态；[active] 为真表示已跳到某个命中并处于搜索态（搜索条可召唤）。 */
data class BookSearchUiState(
    val sheetVisible: Boolean = false,
    val barVisible: Boolean = false,
    val active: Boolean = false,
    val query: String = "",
    val isRegex: Boolean = false,
    val usePurifiedText: Boolean = false,
    val hits: List<BookSearchHit> = emptyList(),
    val currentIndex: Int = -1,
    val isSearching: Boolean = false,
    val errorMessage: String? = null,
    /** 打开结果页时的当前章（结果加粗标记；跳转后不更新，同 Legado 打开时的 durChapterIndex）。 */
    val startChapterId: Long? = null,
    /** 首次跳命中前捕获的阅读位置；退出搜索后保留，直到恢复弹窗答复后才清（同 Legado lastBookProgress）。 */
    val preSearchPosition: ReadingPosition? = null,
    /** 恢复询问三态：null 未询问；true 之后静默恢复；false 之后不再询问（同 Legado confirmRestoreProcess）。 */
    val restoreConfirmed: Boolean? = null,
    val restorePromptVisible: Boolean = false,
    /** 搜索时展示净化指纹；与当前指纹不一致时高亮失效但导航仍可用。 */
    val purifierFingerprint: String = ""
) {
    fun currentHit(): BookSearchHit? = hits.getOrNull(currentIndex)
}

/**
 * 书内搜索的宿主钩子：由 [ReaderViewModel] 实现，只提供书籍上下文与导航出口，
 * 章节加载、语料构建、命中计算都在控制器内完成。
 */
interface BookSearchHost {
    suspend fun loadAllChapters(): List<Chapter>
    fun currentPosition(): ReadingPosition?
    fun currentMode(): String
    fun currentSourceLanguage(): String
    fun bookTitle(): String

    /** 已按全局开关过滤的替换净化规则（停用总开关时为空列表）。 */
    fun replaceRules(): List<ReplaceRule>
    fun navigateToPosition(chapterId: Long, offset: Int)
    fun switchDisplayMode(mode: String)
}

/**
 * 原文侧是否在当前显示模式的正文中（搜索跳转是否需要切模式的唯一判定）。
 * 显模式 = 书籍原文语言决定的模式时原文必在正文；异模式下仅当该段无译文时
 * 正文回退原文。
 */
internal fun originalInBody(sourceLanguage: String, mode: String, translatedPresent: Boolean): Boolean {
    val sourceMode = if (sourceLanguage == SourceLanguageDetector.EN) "en" else "zh"
    return mode == sourceMode || !translatedPresent
}

/**
 * 书内全文搜索控制器（同 [LlmEditController] 先例从 ReaderViewModel 抽出的内聚单元）：
 * 逐章在后台扫描原文段落、增量发布命中、上一个/下一个跳转、搜索前位置快照与恢复询问状态机。
 * 搜索语料按段构建：开关「净化后搜索」决定搜展示文本还是原文文本（见 [submitSearch] 内注释）。
 */
class BookSearchController(
    private val scope: CoroutineScope,
    private val host: BookSearchHost,
    private val searchDispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    private val _state = MutableStateFlow(BookSearchUiState())
    val state: StateFlow<BookSearchUiState> = _state.asStateFlow()

    private var searchJob: Job? = null

    /** 当前展示净化指纹（规则为空即空串），与结果页渲染侧是否还能高亮的门控共用同一口径。 */
    fun currentPurifierFingerprint(): String {
        val rules = host.replaceRules()
        return if (rules.isEmpty()) "" else TextPurifier.fingerprint(rules, host.bookTitle())
    }

    fun open(initialQuery: String?) {
        _state.update { it.copy(sheetVisible = true, startChapterId = it.startChapterId ?: host.currentPosition()?.chapterId) }
        val query = initialQuery?.trim().orEmpty()
        if (query.isNotEmpty()) {
            submitSearch(query, _state.value.isRegex, _state.value.usePurifiedText)
        }
    }

    fun dismissSheet() {
        _state.update { it.copy(sheetVisible = false) }
    }

    /** 切换搜索选项；已有查询时立即用新选项重搜（相对 Legado 等待下次提交的小偏差，换取开关即时反馈）。 */
    fun setOptions(isRegex: Boolean, usePurifiedText: Boolean) {
        val current = _state.value
        if (current.isRegex == isRegex && current.usePurifiedText == usePurifiedText) return
        _state.update { it.copy(isRegex = isRegex, usePurifiedText = usePurifiedText) }
        if (current.query.isNotBlank()) {
            submitSearch(current.query, isRegex, usePurifiedText)
        }
    }

    fun submitSearch(rawQuery: String, isRegex: Boolean, usePurifiedText: Boolean) {
        val query = rawQuery.trim()
        if (query.isEmpty()) return
        if (isRegex) {
            val regexError = runCatching {
                // log-check: ignore 编译异常在下方分支统一 AppLog 落日志并展示错误态
                Regex(query)
            }.exceptionOrNull()
            if (regexError != null) {
                AppLog.put("书内搜索正则表达式无效: $query", regexError)
                _state.update {
                    it.copy(
                        query = query, isRegex = isRegex, usePurifiedText = usePurifiedText,
                        hits = emptyList(), currentIndex = -1, isSearching = false,
                        active = false, barVisible = false, errorMessage = "正则表达式无效"
                    )
                }
                return
            }
        }
        searchJob?.cancel()
        _state.update {
            it.copy(
                query = query, isRegex = isRegex, usePurifiedText = usePurifiedText,
                sheetVisible = true, hits = emptyList(), currentIndex = -1,
                isSearching = true, active = false, barVisible = false, errorMessage = null,
                purifierFingerprint = currentPurifierFingerprint()
            )
        }
        searchJob = scope.launch {
            try {
                val published = withContext(searchDispatcher) {
                    scanAllChapters(query, isRegex, usePurifiedText)
                }
                _state.update { it.copy(hits = published, isSearching = false) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // 取消由 stopSearch()/新提交负责写状态，这里只透传，避免旧 Job 收尾覆盖新搜索的 isSearching
                throw e
            } catch (e: Exception) {
                AppLog.put("书内搜索失败: ${e.message}", e)
                _state.update { it.copy(isSearching = false, errorMessage = "搜索失败") }
            }
        }
    }

    fun stopSearch() {
        searchJob?.cancel()
        searchJob = null
        _state.update { it.copy(isSearching = false) }
    }

    /**
     * 后台逐章扫描并按章发布增量结果。逐段语料：
     * - 原文文本 = `ReadingContent.fromChapter(ch, null)` 的段落 `sourceText`（parser 段落原文，已 trim 不可变）；
     * - 展示文本 = 展示净化器作用后的同段文本（与屏幕渲染逐字一致）；
     * - 「净化后搜索」开时语料即展示文本，命中区间直达高亮，导航 offset 按段落区间收口
     *   （净化改长时近似，与分页器 `sourceEnd(len)` 的既有约定一致）；
     * - 关时语料为原文文本，导航 offset 精确，高亮区间按「段内第 N 次命中」在展示文本中重定位，
     *   被规则改没则为 null（只导航不高亮）。
     * 插图段与无原文范围段跳过。
     */
    private suspend fun scanAllChapters(query: String, isRegex: Boolean, usePurifiedText: Boolean): List<BookSearchHit> {
        val chapters = host.loadAllChapters()
        val rules = host.replaceRules()
        val purifier = if (rules.isEmpty()) null else TextPurifier(rules, host.bookTitle())
        val accumulated = mutableListOf<BookSearchHit>()
        for (chapter in chapters) {
            currentCoroutineContext().ensureActive()
            val content = ReadingContent.fromChapter(chapter, null)
            val chapterHits = mutableListOf<BookSearchHit>()
            val displayTitle by lazy { purifier?.purgeTitle(chapter.title) ?: chapter.title }
            for (paragraph in content.paragraphs) {
                currentCoroutineContext().ensureActive()
                if (paragraph.illustration != null || !paragraph.hasSourceOffset) continue
                val rawText = paragraph.sourceText
                if (rawText.isBlank()) continue
                val displayText = purifier?.purge(rawText) ?: rawText
                val corpusText = if (usePurifiedText) displayText else rawText
                val ranges = BookTextSearcher.findRanges(corpusText, query, isRegex)
                    .getOrElse {
                        // 正则已在提交前预校验，这里失败仅剩极端执行异常，整段跳过并落日志
                        AppLog.put("书内搜索单段匹配失败（章节 ${chapter.id} 段 ${paragraph.index}）", it)
                        return@getOrElse emptyList()
                    }
                for ((occurrence, range) in ranges.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    val (snippetText, snippetStart) = BookTextSearcher.snippet(corpusText, range)
                    chapterHits += BookSearchHit(
                        chapterId = chapter.id,
                        chapterTitle = displayTitle,
                        paragraphIndex = paragraph.index,
                        paragraphSourceStart = paragraph.sourceStartOffset,
                        sourceOffset = (paragraph.sourceStartOffset + range.first)
                            .coerceIn(paragraph.sourceStartOffset, paragraph.sourceEndOffset),
                        displayRange = if (corpusText === displayText) {
                            range
                        } else {
                            BookTextSearcher.findNthRange(displayText, query, isRegex, occurrence)
                        },
                        snippet = snippetText,
                        snippetHitStart = snippetStart,
                        snippetHitLength = (range.last - range.first + 1).coerceAtLeast(0),
                        translatedPresent = paragraph.translatedText?.isNotBlank() == true
                    )
                }
            }
            if (chapterHits.isNotEmpty()) {
                accumulated += chapterHits
                _state.update { it.copy(hits = accumulated.toList()) }
            }
        }
        return accumulated.toList()
    }

    /**
     * 跳到第 [index] 个命中：首次跳转前捕获搜索前位置（已有快照不覆盖）；
     * 命中原文不在当前模式正文中时先切换到原文语言的显示模式，保证高亮可见。
     */
    fun jumpToHit(index: Int) {
        val hit = _state.value.hits.getOrNull(index) ?: return
        val snapshot = _state.value.preSearchPosition
            ?: host.currentPosition()?.takeIf { it.chapterId != null }
        val sourceMode = if (host.currentSourceLanguage() == SourceLanguageDetector.EN) "en" else "zh"
        if (!originalInBody(host.currentSourceLanguage(), host.currentMode(), hit.translatedPresent)) {
            host.switchDisplayMode(sourceMode)
        }
        _state.update {
            it.copy(
                currentIndex = index, active = true,
                preSearchPosition = snapshot,
                sheetVisible = false, barVisible = true, restorePromptVisible = false
            )
        }
        host.navigateToPosition(hit.chapterId, hit.sourceOffset)
    }

    fun prevHit() = moveBy(-1)

    fun nextHit() = moveBy(1)

    private fun moveBy(delta: Int) {
        val current = _state.value
        if (current.hits.isEmpty()) return
        // 回绕（不同于 Legado 的边界 clamp）：首处点上一处到最后一处、末处点下一处回首处
        val size = current.hits.size
        val target = if (current.currentIndex < 0) {
            if (delta < 0) size - 1 else 0
        } else {
            (current.currentIndex + delta).mod(size)
        }
        jumpToHit(target)
    }

    /** 中央点按切换搜索条显隐（仅搜索态）。 */
    fun toggleBarVisibility() {
        if (!_state.value.active) return
        _state.update { it.copy(barVisible = !it.barVisible) }
    }

    fun dismissBar() {
        _state.update { it.copy(barVisible = false) }
    }

    /** 「主菜单」：只收搜索条，普通工具栏由宿主重新唤出；会话保持 active。 */
    fun showMainMenu() {
        _state.update { it.copy(barVisible = false) }
    }

    /** 「退出」：退出搜索态清高亮，但保留搜索前位置快照（同 Legado，之后返回仍会询问恢复）。 */
    fun exitSearch() {
        _state.update { it.copy(active = false, barVisible = false, sheetVisible = false) }
    }

    /**
     * 系统返回拦截（同 Legado onBackPressed 的搜索分支）：无会话/无快照不拦截；
     * 已确认恢复则静默恢复并消费本次返回；未确认则弹窗询问（消费返回）；已确认不恢复则不拦截。
     * 返回 true 表示已消费（留在阅读器）。
     */
    fun handleBack(): Boolean {
        val current = _state.value
        val snapshot = current.preSearchPosition
        if (!current.active && snapshot == null) return false
        if (current.active) {
            _state.update { it.copy(active = false, barVisible = false) }
        }
        if (snapshot == null) return true
        return when (current.restoreConfirmed) {
            true -> {
                _state.update { it.copy(preSearchPosition = null) }
                snapshot.chapterId?.let { host.navigateToPosition(it, snapshot.offset) }
                true
            }
            false -> {
                _state.update { it.copy(preSearchPosition = null) }
                false
            }
            null -> {
                _state.update { it.copy(restorePromptVisible = true) }
                true
            }
        }
    }

    fun confirmRestore() {
        val snapshot = _state.value.preSearchPosition
        _state.update {
            it.copy(restoreConfirmed = true, restorePromptVisible = false, preSearchPosition = null)
        }
        if (snapshot != null) {
            snapshot.chapterId?.let { host.navigateToPosition(it, snapshot.offset) }
        }
    }

    fun declineRestore() {
        _state.update {
            it.copy(restoreConfirmed = false, restorePromptVisible = false, preSearchPosition = null)
        }
    }
}
