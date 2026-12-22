package com.vibereading.app.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import android.content.Context
import com.vibereading.app.data.dict.DictDatabase
import com.vibereading.app.data.remote.WordExplainService
import com.vibereading.app.data.remote.TranslationService
import com.vibereading.app.data.repository.BookRepository
import com.vibereading.app.data.repository.ChapterRepository
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.data.repository.ReadingSettingsSaver
import com.vibereading.app.data.repository.ReadingTimeRepository
import com.vibereading.app.data.repository.SettingsRepository
import com.vibereading.app.domain.model.Chapter
import com.vibereading.app.domain.model.DictEntry
import com.vibereading.app.domain.model.WordExplanation
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.domain.model.ReadingSettings
import com.vibereading.app.domain.model.ReadingPosition
import com.vibereading.app.domain.model.ReplaceRule
import com.vibereading.app.domain.model.toLlmProfile
import com.vibereading.app.domain.model.toLlmSettings
import com.vibereading.app.domain.parser.SourceLanguageDetector
import com.vibereading.app.log.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ReaderUiState(
    val bookTitle: String = "",
    val chapters: List<Chapter> = emptyList(),
    val activeChapter: Chapter? = null,
    val activeChapterId: Long? = null,
    val position: ReadingPosition? = null,
    val restoreReady: Boolean = false,
    // 章节列表流是否已首次到达（并行加载下书籍信息可能先到，不能用书名非空推断）
    val chaptersLoaded: Boolean = false,
    val streamingText: String = "",
    val thinkingText: String = "",
    val streamingCharCount: Int = 0,
    val isStreaming: Boolean = false,
    val translationPhase: TranslationPhase = TranslationPhase.IDLE,
    val mode: String = "zh",          // "zh" 或 "en"（显示模式，默认=原文语言，按书绑定）
    val sourceLanguage: String = "zh",  // 书籍原文语言（ADR-003）：决定翻译方向与渲染插槽
    val readingSettings: ReadingSettings = ReadingSettings(),
    val llmSettings: LlmSettings = LlmSettings(),
    val profiles: List<LlmProfile> = emptyList(),
    val activeProfileId: Long? = null,
    val catalogVisible: Boolean = false,
    val toolbarVisible: Boolean = false,
    val settingsVisible: Boolean = false,
    val llmSettingsVisible: Boolean = false,
    val nightMode: Boolean = false,
    // 替换净化规则（仅展示生效，规则变更会作为排版指纹的一部分触发缓存重建）
    val replaceRules: List<ReplaceRule> = emptyList(),
    /** 总开关是否开启；用于阅读器设置面板区分「未配置」与「已停用」。 */
    val replaceRulesEnabled: Boolean = true,
    val errorMessage: String? = null,
    val dictQueryWord: String? = null, // 非空 = 词典弹窗可见
    val dictEntry: DictEntry? = null,
    val dictLoading: Boolean = false,
    val explainWord: String? = null,   // 非空 = 解释弹窗可见
    val explainResult: WordExplanation? = null,
    val explainLoading: Boolean = false,
    val explainError: String? = null
)

/**
 * 流式翻译正文等高频字段的投影：ReaderScreen 主界面不订阅这些字段，
 * 只由翻译状态面板单独订阅，避免每个流式 chunk 触发整屏重组。
 */
data class ReaderStreamingTextState(
    val streamingText: String = "",
    val thinkingText: String = "",
    val streamingCharCount: Int = 0
) {
    companion object {
        fun from(state: ReaderUiState): ReaderStreamingTextState = ReaderStreamingTextState(
            streamingText = state.streamingText,
            thinkingText = state.thinkingText,
            streamingCharCount = state.streamingCharCount
        )
    }
}

/** 去掉高频流式字段后的界面状态视图：这些字段变化不参与主界面状态的相等判定。 */
internal fun ReaderUiState.withoutStreamingText(): ReaderUiState =
    if (streamingText.isEmpty() && thinkingText.isEmpty() && streamingCharCount == 0) this
    else copy(streamingText = "", thinkingText = "", streamingCharCount = 0)

class ReaderViewModel(
    private val bookId: Long,
    private val bookRepo: BookRepository,
    private val chapterRepo: ChapterRepository,
    private val settingsRepo: SettingsRepository,
    private val llmProfileRepo: LlmProfileRepository,
    private val translationService: TranslationService,
    private val dictDatabase: DictDatabase? = null,
    private val wordExplainService: WordExplainService? = null,
    appContext: Context,
    coordinator: TranslationCoordinator? = null,
    readingTimeRepo: ReadingTimeRepository? = null
) : ViewModel(), LlmEditHost {

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    /** 当前阅读章节 ID 的独立流；combine 协调器状态时用它做 active 判定，
     *  避免 navigateTo 改 activeChapterId 但协调器 _state 未变时桥接不重评估。 */
    private val activeChapterIdFlow = MutableStateFlow<Long?>(null)

    // 阅读时长计时器：仓库为 null（旧测试直构）时不计时
    private val readingTime = readingTimeRepo?.let { repo ->
        ReadingTimeTracker(
            bookId = bookId,
            scope = viewModelScope,
            sink = { id, day, delta -> repo.addSeconds(id, day, delta) }
        )
    }

    // 生产环境与 Web 伴读共用进程级协调器；测试可注入独立实例。
    // 同章互斥、异章并行，阅读焦点只决定展示哪个任务状态。
    private val translationCoordinator = coordinator ?: TranslationCoordinatorProvider.get(appContext)
    private val progressMutex = Mutex()
    private var pendingPosition: ReadingPosition? = null
    private var progressWriterJob: Job? = null
    private var restoreCompleted = false

    // Main.immediate 下，缓存设置的 first() 可能在构造期间直接返回。
    // init 中协程使用的状态必须提前初始化，不能依赖首次读取一定会挂起。
    private val readingSettingsLoaded = MutableStateFlow(false)
    private val firstContentReady = MutableStateFlow(false)
    private val settingsSaver = ReadingSettingsSaver(viewModelScope, settingsRepo.reading::saveSettings)

    // ── LLM 配置编辑/连通测试的独立状态单元（编辑草稿跟随活跃配置回填，dirty 期间不被覆盖） ──
    // 必须在 init 之前声明：init 中的 activeLlmSettings 收集会调用 onActiveSettingsChanged。
    private val llmEdit = LlmEditController(
        scope = viewModelScope,
        llmProfileRepo = llmProfileRepo,
        translationService = translationService,
        host = this
    )
    val llmEditState: StateFlow<LlmEditState> = llmEdit.state
    val llmModelsState: StateFlow<LlmProviderModelsState> = llmEdit.activeModels

    // ── 书内搜索控制器（同 LlmEditController 先例：独立状态流，宿主通过 BookSearchHost 读本 VM 上下文） ──
    /** 阅读器屏幕层注册的搜索跳转通道（分页走 pagerSession.jumpTo / 滚动走 scrollSession.jumpTo）；
     *  未注册（组件未组合/单测）时回退 [navigateTo]。 */
    internal var searchJumpToPosition: ((Long, Int) -> Unit)? = null

    private val bookSearch = BookSearchController(
        scope = viewModelScope,
        host = object : BookSearchHost {
            override suspend fun loadAllChapters(): List<Chapter> =
                chapterRepo.getChaptersByBookList(bookId)

            override fun currentPosition(): ReadingPosition? = _uiState.value.position
            override fun currentMode(): String = _uiState.value.mode
            override fun currentSourceLanguage(): String = _uiState.value.sourceLanguage
            override fun bookTitle(): String = _uiState.value.bookTitle
            override fun replaceRules(): List<ReplaceRule> = _uiState.value.replaceRules

            override fun navigateToPosition(chapterId: Long, offset: Int) {
                val handler = searchJumpToPosition
                if (handler != null) handler(chapterId, offset) else navigateTo(chapterId, offset)
            }

            override fun switchDisplayMode(mode: String) {
                if (_uiState.value.mode != mode) switchMode(mode)
            }
        }
    )
    val bookSearchState: StateFlow<BookSearchUiState> = bookSearch.state

    init {
        // 书籍/目标单章与设置并行准备，首屏不再等待整书正文读取。
        viewModelScope.launch {
            val book = bookRepo.getBookByIdOnce(bookId) ?: run {
                _uiState.update { it.copy(chaptersLoaded = true) }
                return@launch
            }
            val savedPosition = ReadingPosition(book.lastReadChapterId, book.lastReadOffset)
            val chapter = chapterRepo.getOpeningChapter(bookId, book.lastReadChapterId)
            readingSettingsLoaded.first { it }
            _uiState.update {
                it.copy(bookTitle = book.title, mode = book.languageMode, sourceLanguage = book.sourceLanguage,
                    chapters = listOfNotNull(chapter), chaptersLoaded = chapter == null)
            }
            tryRestore(listOfNotNull(chapter), savedPosition)
        }
        viewModelScope.launch {
            firstContentReady.first { it }
            chapterRepo.getChaptersByBook(bookId).collect { chapters ->
                _uiState.update { it.copy(chapters = chapters, chaptersLoaded = true) }
                if (restoreCompleted) {
                    val current = _uiState.value.activeChapterId
                    val updated = chapters.find { it.id == current }
                    if (updated != null) _uiState.update { it.copy(activeChapter = updated) }
                }
                prefetchNextChapterIfNeeded()
            }
        }

        // 当前阅读章节 + 按章节任务 Map → UI 实时状态。目标章没有任务时完整归零，
        // 不保留上一章的思考文本/字数；切回仍在运行的章节会立即恢复其独立快照。
        viewModelScope.launch {
            combine(activeChapterIdFlow, translationCoordinator.states) { activeId, taskStates ->
                activeId?.let { taskStates[TranslationTaskKey(bookId, it)] }
            }.collect { task ->
                _uiState.update { ui ->
                    ui.copy(
                        streamingText = task?.streamingText.orEmpty(),
                        thinkingText = task?.thinkingText.orEmpty(),
                        streamingCharCount = task?.streamingCharCount ?: 0,
                        isStreaming = task?.isStreaming == true,
                        translationPhase = task?.phase ?: TranslationPhase.IDLE,
                        errorMessage = task?.errorMessage
                    )
                }
            }
        }

        // 活动章节变化是自动翻译的唯一触发点，覆盖目录/按钮、分页跨章、滚动跨章和恢复。
        viewModelScope.launch {
            firstContentReady.first { it }
            activeChapterIdFlow.filterNotNull().distinctUntilChanged().collect { chapterId ->
                if (needsTranslation()) maybeTranslateChapter(chapterId)
                prefetchNextChapterIfNeeded()
            }
        }

        // Load settings：持久化值一次性载入，此后 UI 状态是唯一事实源。
        // 不能持续 collect settingsRepo.reading.settings：saveReadingSettings 每次写库
        // 都会经 store.data 回流，拖动滑杆时延迟到达的旧值回声会覆盖较新的 UI 状态，
        // 造成滑杆回跳/跳变（全 app 只有本 ViewModel 写阅读设置，无外部变更需要回流）。
        viewModelScope.launch {
            val rs = settingsRepo.reading.settings.first()
            _uiState.update { it.copy(readingSettings = rs) }
            readingSettingsLoaded.value = true
        }
        viewModelScope.launch {
            settingsRepo.reading.nightMode.collect { night ->
                _uiState.update { it.copy(nightMode = night) }
            }
        }
        // 替换净化规则：只读地跟随偏好变化，用户对规则的增删改立即反映到阅读展示。
        // 不在此构造 TextPurifier：它依赖书名，由 ReaderScreen 按需派生并参与排版指纹。
        viewModelScope.launch {
            combine(settingsRepo.textRules.enabled, settingsRepo.textRules.rules) { enabled, rules ->
                enabled to rules
            }.collect { (enabled, rules) ->
                _uiState.update {
                    it.copy(
                        replaceRulesEnabled = enabled,
                        replaceRules = if (enabled) rules else emptyList()
                    )
                }
            }
        }
        // LLM 设置从 llmProfileRepo 读取（替代原 settingsRepo.llmSettings）
        viewModelScope.launch {
            firstContentReady.first { it }
            llmProfileRepo.activeLlmSettings.collect { ls ->
                _uiState.update { it.copy(llmSettings = ls) }
                llmEdit.onActiveSettingsChanged(ls)
                // 配置变更后重新评估当前章节是否需要翻译
                if (needsTranslation()) {
                    _uiState.value.activeChapterId?.let { maybeTranslateChapter(it) }
                }
            }
        }
        viewModelScope.launch {
            firstContentReady.first { it }
            llmProfileRepo.profiles.collect { list ->
                _uiState.update { it.copy(profiles = list) }
            }
        }
        viewModelScope.launch {
            firstContentReady.first { it }
            llmProfileRepo.activeProfile.collect { profile ->
                _uiState.update { it.copy(activeProfileId = profile?.id) }
            }
        }
    }

    /** 首屏可显示后才放行全书读取和非首屏工作；不参与开书动画的启动条件。 */
    fun onFirstContentReady() {
        if (!firstContentReady.value) {
            firstContentReady.value = true
        }
        readingTime?.start()
    }

    // ── 阅读时长计时（口径见 ReadingTimeTracker；交互信号 = 触摸 + 翻页/滚动/跳转） ──

    /** 任何阅读交互：重置空闲计时器。由 ReaderScreen 根级指针观察与位置变化入口调用。 */
    fun onReadingInteraction() {
        readingTime?.onInteraction()
    }

    /** ON_START：恢复计时。 */
    fun resumeReadingTime() {
        readingTime?.onForeground()
    }

    /** ON_STOP / 退出阅读器：先同步停表，不让旧写入覆盖新的前台状态。 */
    fun pauseReadingTime() {
        readingTime?.onBackground()
    }

    /** 暂停后落盘未满心跳的余量；返回导航前等待完成。 */
    suspend fun flushReadingTime() {
        readingTime?.flush()
    }

    /** 一次性原子恢复（书籍信息 + 章节列表双就绪才执行）：先读 Book 位置快照，再恢复章节与偏移。 */
    private fun tryRestore(chapters: List<Chapter>, savedPosition: ReadingPosition?) {
        if (restoreCompleted || savedPosition == null || chapters.isEmpty()) return
        val chapter = chapters.firstOrNull { it.id == savedPosition.chapterId } ?: chapters.first()
        val position = if (chapter.id == savedPosition.chapterId) {
            savedPosition.normalized(chapter.content.length).copy(chapterId = chapter.id)
        } else {
            ReadingPosition(chapter.id, 0)
        }
        restoreCompleted = true
        _uiState.update {
            it.copy(
                activeChapterId = chapter.id,
                activeChapter = chapter,
                position = position,
                restoreReady = true,
                streamingText = "",
                thinkingText = "",
                isStreaming = false,
                translationPhase = TranslationPhase.IDLE,
                errorMessage = null
            )
        }
        activeChapterIdFlow.value = chapter.id
        // 自动翻译由首屏就绪后的配置流启动，不阻塞本次原文位置恢复。
    }

    /** 用户主动跳转；分页位置由当前排版器根据 offset 派生。 */
    fun navigateTo(chapterId: Long, offset: Int = 0, persist: Boolean = true) {
        onReadingInteraction()
        viewModelScope.launch {
            val chapter = chapterRepo.getChapterById(bookId, chapterId) ?: return@launch
            // 切到别的章：由 flow 收集器统一触发；留在同一章（目录点当前章）时再试一次，
            // 保留「重进失败章节会自动重试」的原行为（flow 的 distinctUntilChanged 不重发同值）。
            val reenteringSameChapter = _uiState.value.activeChapterId == chapterId
            val position = ReadingPosition(chapterId, offset.coerceIn(0, chapter.content.length))
            _uiState.update {
                it.copy(
                    activeChapterId = chapterId,
                    activeChapter = chapter,
                    position = position,
                    restoreReady = true
                )
            }
            // 切章与滚动跨章的自动翻译统一由 activeChapterIdFlow 收集器触发，避免多个入口各写一份。
            activeChapterIdFlow.value = chapterId
            if (persist) enqueueProgress(position)
            if (reenteringSameChapter && needsTranslation()) maybeTranslateChapter(chapterId)
        }
    }

    /** 统一记录当前内容位置；分页和滚动都调用同一个入口。翻页/滚动本身就是阅读交互。 */
    fun updateProgress(chapterId: Long, offset: Int) {
        val chapter = _uiState.value.chapters.firstOrNull { it.id == chapterId } ?: return
        val position = ReadingPosition(chapterId, offset.coerceIn(0, chapter.content.length))
        if (position == _uiState.value.position) return
        onReadingInteraction()
        _uiState.update { it.copy(position = position, activeChapterId = chapterId, activeChapter = chapter) }
        activeChapterIdFlow.value = chapterId
        enqueueProgress(position)
    }

    /**
     * 合并写入阅读进度：只保留最新待写位置，单一写协程串行落库。
     * 快速滚动/翻页期间在途写库尚未完成时，多次 updateProgress 合并为下一次写最新的
     * 位置，避免每个可见项变化都启动一个协程串行 UPDATE books 表；写入仍经
     * [progressMutex] 与 [flushProgress] 串行，旧位置不会覆盖新位置。
     */
    private fun enqueueProgress(position: ReadingPosition) {
        pendingPosition = position
        if (progressWriterJob?.isActive == true) return
        progressWriterJob = viewModelScope.launch {
            while (true) {
                val wrote = progressMutex.withLock {
                    val latest = pendingPosition ?: return@withLock false
                    pendingPosition = null
                    if (latest.chapterId != null) {
                        bookRepo.updateLastReadProgress(bookId, latest.chapterId, latest.offset)
                    }
                    true
                }
                if (!wrote || pendingPosition == null) break
            }
        }
    }

    suspend fun flushProgress() {
        progressMutex.withLock {
            val latest = pendingPosition ?: _uiState.value.position ?: return
            pendingPosition = null
            latest.chapterId?.let { bookRepo.updateLastReadProgress(bookId, it, latest.offset) }
        }
    }

    fun nextChapter() {
        val current = _uiState.value.activeChapter ?: return
        val chapters = _uiState.value.chapters
        val idx = chapters.indexOfFirst { it.id == current.id }
        if (idx >= 0 && idx < chapters.size - 1) {
            navigateTo(chapters[idx + 1].id, 0)
        }
    }

    fun prevChapter() {
        val current = _uiState.value.activeChapter ?: return
        val chapters = _uiState.value.chapters
        val idx = chapters.indexOfFirst { it.id == current.id }
        if (idx > 0) {
            val previous = chapters[idx - 1]
            navigateTo(previous.id, previous.content.length)
        }
    }

    fun switchMode(mode: String) {
        _uiState.update { it.copy(mode = mode) }
        viewModelScope.launch { bookRepo.updateLanguageMode(bookId, mode) }
        if (needsTranslation()) {
            _uiState.value.activeChapterId?.let { maybeTranslateChapter(it) }
            prefetchNextChapterIfNeeded()
        }
    }

    /**
     * 打开浮层：浮层与工具栏互斥，本次为首次打开时收起工具栏。
     * [isVisible] 与 [open] 都在 `update` 闭包内求值，保持状态变更的原子性。
     */
    private fun openOverlay(
        isVisible: ReaderUiState.() -> Boolean,
        open: ReaderUiState.() -> ReaderUiState
    ) {
        _uiState.update { state ->
            val opening = !state.isVisible()
            state.open().copy(toolbarVisible = if (opening) false else state.toolbarVisible)
        }
    }

    fun toggleToolbar() {
        // 搜索态下中央点按只切搜索条（同 Legado showActionMenu 的搜索菜单优先），普通工具栏保持收起
        if (bookSearch.state.value.active) {
            bookSearch.toggleBarVisibility()
            _uiState.update { it.copy(toolbarVisible = false) }
            return
        }
        _uiState.update { it.copy(toolbarVisible = !it.toolbarVisible) }
    }

    // ── 书内搜索转发（实现在 BookSearchController） ──

    fun openBookSearch(initialQuery: String?) = bookSearch.open(initialQuery)

    fun dismissBookSearchSheet() = bookSearch.dismissSheet()

    fun submitBookSearch(query: String, isRegex: Boolean, usePurifiedText: Boolean) =
        bookSearch.submitSearch(query, isRegex, usePurifiedText)

    fun stopBookSearch() = bookSearch.stopSearch()

    fun setBookSearchOptions(isRegex: Boolean, usePurifiedText: Boolean) =
        bookSearch.setOptions(isRegex, usePurifiedText)

    fun jumpToBookSearchHit(index: Int) {
        bookSearch.jumpToHit(index)
        // 搜索条接管底栏：普通工具栏同步收起，避免上下两条底栏叠影（顶栏入口打开搜索时 toolbarVisible 仍为 true）
        if (bookSearch.state.value.active) {
            _uiState.update { it.copy(toolbarVisible = false) }
        }
    }

    fun prevBookSearchHit() = bookSearch.prevHit()

    fun nextBookSearchHit() = bookSearch.nextHit()

    fun exitBookSearch() = bookSearch.exitSearch()

    /** 搜索条「主菜单」：收起搜索条并唤出普通工具栏（会话保持，中央点按仍切搜索条）。 */
    fun showBookSearchMainMenu() {
        bookSearch.showMainMenu()
        _uiState.update { it.copy(toolbarVisible = true) }
    }

    fun confirmBookSearchRestore() = bookSearch.confirmRestore()

    fun declineBookSearchRestore() = bookSearch.declineRestore()

    /** 系统返回拦截钩子：true = 已消费（退出搜索/弹窗恢复），由 ReaderSystemUiEffects 调用。 */
    fun handleBookSearchBack(): Boolean = bookSearch.handleBack()

    /** 搜索当前命中的高亮门控指纹是否仍与展示净化一致（会话外/非搜索态恒 false）。 */
    fun bookSearchFingerprintMatches(fingerprint: String): Boolean =
        bookSearch.state.value.purifierFingerprint == fingerprint

    fun toggleCatalog() = openOverlay({ catalogVisible }) { copy(catalogVisible = true) }

    fun dismissCatalog() {
        _uiState.update { it.copy(catalogVisible = false, toolbarVisible = true) }
    }

    fun toggleSettings() = openOverlay({ settingsVisible }) { copy(settingsVisible = true) }

    fun dismissSettings() {
        _uiState.update { it.copy(settingsVisible = false, toolbarVisible = true) }
    }

    fun toggleLlmSettings() {
        if (_uiState.value.llmSettingsVisible) {
            dismissLlmSettings()
            return
        }
        openOverlay({ llmSettingsVisible }) { copy(llmSettingsVisible = true) }
    }

    fun dismissLlmSettings() {
        llmEdit.onSheetDismissed()
        _uiState.update { it.copy(llmSettingsVisible = false, toolbarVisible = true) }
    }

    fun dismissAllOverlays() {
        if (_uiState.value.llmSettingsVisible || llmEdit.state.value.isEditing) {
            llmEdit.onSheetDismissed()
        }
        bookSearch.dismissBar()
        _uiState.update { it.copy(toolbarVisible = false, catalogVisible = false, settingsVisible = false, llmSettingsVisible = false) }
    }

    // ── Reading style updates（UI 状态即时生效；持久化经合并写，见 ReadingSettingsSaver） ──

    /** 载入前的设置改动等待初始值就绪，避免以默认值覆盖持久值。 */
    fun updateReadingSettings(transform: (ReadingSettings) -> ReadingSettings) {
        viewModelScope.launch {
            readingSettingsLoaded.first { it }
            val new = transform(_uiState.value.readingSettings)
            _uiState.update { it.copy(readingSettings = new) }
            settingsSaver.submit(new)
        }
    }

    fun toggleNightMode() {
        val new = !_uiState.value.nightMode
        _uiState.update { it.copy(nightMode = new) }
        viewModelScope.launch { settingsRepo.reading.saveNightMode(new) }
    }

    // ── LlmEditHost：编辑控制器读写本 ViewModel 的 LLM 上下文 ──

    override val currentProfiles: List<LlmProfile> get() = _uiState.value.profiles
    override val currentActiveProfileId: Long? get() = _uiState.value.activeProfileId
    override val currentLlmSettings: LlmSettings get() = _uiState.value.llmSettings

    override fun onActiveLlmSettingsUpdated(newSettings: LlmSettings) {
        _uiState.update { it.copy(llmSettings = newSettings) }
    }

    // ── LLM 配置编辑与连通测试（实现在 LlmEditController，此处仅保留面板 Actions 的转发） ──

    fun switchProfile(id: Long) = llmEdit.switchProfile(id)

    /** 弹层内进入新建配置（与设置页共用同一个 LlmEditController 会话）。 */
    fun addProfileInSheet() = llmEdit.startNewProfile()

    fun editProfileInSheet(id: Long) = llmEdit.editProfile(id)

    fun cancelProfileEditInSheet() = llmEdit.cancelEdit()

    /** 打开面板时从最新持久化值填充；已有草稿则保持不变。 */
    fun initLlmEditFields() = llmEdit.initEditFields()

    fun updateEditName(name: String) = llmEdit.updateName(name)

    fun updateEditApiKey(key: String) = llmEdit.updateApiKey(key)

    fun updateEditApiBase(base: String) = llmEdit.updateApiBase(base)

    fun updateEditModel(model: String) = llmEdit.updateModel(model)

    fun selectEditProvider(providerId: String) = llmEdit.selectProvider(providerId)

    fun selectEditModel(modelId: String) = llmEdit.selectModel(modelId)

    fun fetchEditModels() = llmEdit.fetchModels()

    // ── 当前服务商模型快捷切换（不新建/编辑配置） ──

    fun reloadActiveModels() = llmEdit.reloadActiveModels()

    fun fetchActiveModels() = llmEdit.fetchActiveModels()

    fun selectActiveModel(info: com.vibereading.app.domain.model.LlmModelInfo) =
        llmEdit.selectActiveModel(info)

    fun updateEditContextWindow(value: Int) = llmEdit.updateContextWindow(value)

    fun updateEditChapterMaxChars(value: Int) = llmEdit.updateChapterMaxChars(value)

    fun updateEditMaxOutputTokens(value: Int) = llmEdit.updateMaxOutputTokens(value)

    fun updateEditReasoningEffort(effort: ReasoningEffort) = llmEdit.updateReasoningEffort(effort)

    fun updateEditExplainReasoningEffort(effort: ReasoningEffort) =
        llmEdit.updateExplainReasoningEffort(effort)

    fun updateEditReasoningEffortCustom(value: String) = llmEdit.updateReasoningEffortCustom(value)

    fun updateEditExplainReasoningEffortCustom(value: String) =
        llmEdit.updateExplainReasoningEffortCustom(value)

    fun updateEditAutoTranslateNext(enabled: Boolean) = llmEdit.updateAutoTranslateNext(enabled)

    fun updateEditTemperature(value: Float) = llmEdit.updateTemperature(value)

    fun updateEditTopP(value: Float) = llmEdit.updateTopP(value)

    // ── 翻译参数（解绑自 LLM 配置，即时持久化到活跃 profile） ──

    /** 阅读器参数落库串行化：避免快速调整时各持旧快照互相覆盖。 */
    private val paramUpdateMutex = Mutex()

    /**
     * 更新活跃档案的一组翻译参数：UI 状态即时生效，同一组参数异步落库。
     * 落库时在互斥锁内读取最新档案，只写本次变化的参数字段，绝不复制旧快照的
     * apiKey / providerId / model 等身份字段（避免切换配置后旧 Key 覆盖新档案）。
     */
    private fun updateActiveProfile(transform: (LlmSettings) -> LlmSettings) {
        val previous = _uiState.value.llmSettings
        val updated = transform(previous)
        _uiState.update { it.copy(llmSettings = updated) }
        llmEdit.onActiveSettingsChanged(updated)
        val targetId = _uiState.value.activeProfileId ?: return
        viewModelScope.launch {
            try {
                paramUpdateMutex.withLock {
                    val fresh = llmProfileRepo.getProfile(targetId) ?: return@withLock
                    val patched = fresh.copy(
                        contextWindow = if (updated.contextWindow != previous.contextWindow)
                            updated.contextWindow else fresh.contextWindow,
                        chapterMaxChars = if (updated.chapterMaxChars != previous.chapterMaxChars)
                            updated.chapterMaxChars else fresh.chapterMaxChars,
                        maxOutputTokens = if (updated.maxOutputTokens != previous.maxOutputTokens)
                            updated.maxOutputTokens else fresh.maxOutputTokens,
                        reasoningEffort = if (updated.reasoningEffort != previous.reasoningEffort)
                            updated.reasoningEffort else fresh.reasoningEffort,
                        explainReasoningEffort = if (updated.explainReasoningEffort != previous.explainReasoningEffort)
                            updated.explainReasoningEffort else fresh.explainReasoningEffort,
                        reasoningEffortCustom = if (updated.reasoningEffortCustom != previous.reasoningEffortCustom)
                            updated.reasoningEffortCustom else fresh.reasoningEffortCustom,
                        explainReasoningEffortCustom =
                            if (updated.explainReasoningEffortCustom != previous.explainReasoningEffortCustom)
                                updated.explainReasoningEffortCustom else fresh.explainReasoningEffortCustom,
                        autoTranslateNext = if (updated.autoTranslateNext != previous.autoTranslateNext)
                            updated.autoTranslateNext else fresh.autoTranslateNext,
                        temperature = if (updated.temperature != previous.temperature)
                            updated.temperature else fresh.temperature,
                        topP = if (updated.topP != previous.topP)
                            updated.topP else fresh.topP
                    )
                    llmProfileRepo.updateProfileWithActiveState(patched, isActive = true)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("保存阅读器翻译参数失败", e)
            }
        }
    }

    fun updateLlmContextWindow(value: Int) = updateActiveProfile { it.copy(contextWindow = value.coerceAtLeast(1024)) }
    fun updateLlmChapterMaxChars(value: Int) = updateActiveProfile { it.copy(chapterMaxChars = value) }
    fun updateLlmMaxOutputTokens(value: Int) = updateActiveProfile { it.copy(maxOutputTokens = value) }
    fun updateLlmReasoningEffort(effort: ReasoningEffort) = updateActiveProfile { it.copy(reasoningEffort = effort) }
    fun updateLlmExplainReasoningEffort(effort: ReasoningEffort) =
        updateActiveProfile { it.copy(explainReasoningEffort = effort) }
    fun updateLlmReasoningEffortCustom(value: String) =
        updateActiveProfile { it.copy(reasoningEffortCustom = value) }
    fun updateLlmExplainReasoningEffortCustom(value: String) =
        updateActiveProfile { it.copy(explainReasoningEffortCustom = value) }

    fun updateLlmAutoTranslateNext(enabled: Boolean) {
        updateActiveProfile { it.copy(autoTranslateNext = enabled) }
        // 打开开关时立即预译下一章（无需等到下次切章），并让目录圆点立刻反映
        if (enabled) prefetchNextChapterIfNeeded()
    }

    fun updateLlmTemperature(value: Float) = updateActiveProfile { it.copy(temperature = value.coerceIn(0f, 2f)) }
    fun updateLlmTopP(value: Float) = updateActiveProfile { it.copy(topP = value.coerceIn(0f, 1f)) }

    /** 保存当前编辑的配置 */
    fun saveLlmSettings() = llmEdit.save()

    fun testLlmConnection() = llmEdit.testConnection()

    private fun maybeTranslateChapter(chapterId: Long) {
        val chapter = _uiState.value.chapters.find { it.id == chapterId } ?: return
        val settings = _uiState.value.llmSettings
        if (settings.apiKey.isBlank()) return
        if (chapter.status !in setOf(
                Chapter.STATUS_PENDING,
                Chapter.STATUS_IN_PROGRESS,
                Chapter.STATUS_FAILED,
                Chapter.STATUS_TOO_LONG
            )
        ) return
        viewModelScope.launch {
            translationCoordinator.start(bookId, chapterId, settings, _uiState.value.sourceLanguage)
        }
    }

    /** 当前阅读是否需要译文：英文显示模式，或英文原版书（两种模式都预译，ADR-003）。 */
    private fun needsTranslation(): Boolean {
        val s = _uiState.value
        return firstContentReady.value && (s.mode == "en" || s.sourceLanguage == SourceLanguageDetector.EN)
    }

    /**
     * 提前翻译紧邻下一章；与当前章任务可并行，同章启动由协调器幂等去重。
     *
     * 只自动启动 PENDING：FAILED/TOO_LONG 是真实失败，自动重试会形成
     * 「失败 → 章节表发射 → 再预译 → 再失败」的无上限 API 循环，必须由用户显式重试。
     */
    private fun prefetchNextChapterIfNeeded() {
        val state = _uiState.value
        if (!state.llmSettings.autoTranslateNext || !needsTranslation()) return
        val current = state.activeChapter ?: return
        val index = state.chapters.indexOfFirst { it.id == current.id }
        val next = state.chapters.getOrNull(index + 1) ?: return
        if (next.status == Chapter.STATUS_PENDING) {
            maybeTranslateChapter(next.id)
        }
    }

    /** 用户重译：只替换指定章节任务，其他章节继续运行。 */
    fun retryTranslation(chapterId: Long) {
        viewModelScope.launch {
            translationCoordinator.retry(
                bookId = bookId,
                chapterId = chapterId,
                settings = _uiState.value.llmSettings,
                sourceLanguage = _uiState.value.sourceLanguage
            )
        }
    }

    // ── 离线词典查词（内嵌 ECDICT，读 IO 线程，毫秒级返回） ──

    fun lookupDictWord(word: String) {
        _uiState.update {
            it.copy(dictQueryWord = word, dictEntry = null, dictLoading = true)
        }
        viewModelScope.launch {
            val entry = withContext(Dispatchers.IO) { dictDatabase?.lookup(word) }
            _uiState.update {
                it.copy(dictEntry = entry, dictLoading = false)
            }
        }
    }

    fun dismissDictPopup() {
        _uiState.update {
            it.copy(dictQueryWord = null, dictEntry = null, dictLoading = false)
        }
    }

    // ── LLM 词语解释（选词「解释」按钮） ──

    fun explainWord(word: String, paragraphText: String) {
        val service = wordExplainService
        if (service == null) {
            _uiState.update {
                it.copy(explainWord = word, explainResult = null, explainLoading = false,
                    explainError = "LLM 服务不可用")
            }
            return
        }
        val settings = _uiState.value.llmSettings
        if (settings.apiKey.isBlank()) {
            _uiState.update {
                it.copy(explainWord = word, explainResult = null, explainLoading = false,
                    explainError = "请先配置 API Key")
            }
            return
        }
        _uiState.update {
            it.copy(explainWord = word, explainResult = null, explainLoading = true, explainError = null)
        }
        viewModelScope.launch {
            val result = service.explainWord(settings, word, paragraphText)
            _uiState.update {
                if (result.isSuccess) {
                    it.copy(explainResult = result.getOrNull(), explainLoading = false, explainError = null)
                } else {
                    val ex = result.exceptionOrNull()
                    AppLog.put("单词解释失败：$word", ex)
                    it.copy(explainResult = null, explainLoading = false,
                        explainError = ex?.message ?: "解释失败")
                }
            }
        }
    }

    fun dismissExplainPopup() {
        _uiState.update {
            it.copy(explainWord = null, explainResult = null, explainLoading = false, explainError = null)
        }
    }

    override fun onCleared() {
        // 翻译运行在 appScope，退出阅读器后继续在后台完成，不在此取消；
        // 重译只替换指定章节，切换阅读章节不影响任何后台任务。
        super.onCleared()
    }

    class Factory(
        private val bookId: Long,
        private val bookRepo: BookRepository,
        private val chapterRepo: ChapterRepository,
        private val settingsRepo: SettingsRepository,
        private val llmProfileRepo: LlmProfileRepository,
        private val translationService: TranslationService,
        private val dictDatabase: DictDatabase? = null,
        private val wordExplainService: WordExplainService? = null,
        private val appContext: Context,
        private val coordinator: TranslationCoordinator? = null,
        private val readingTimeRepo: ReadingTimeRepository? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ReaderViewModel(
                bookId,
                bookRepo,
                chapterRepo,
                settingsRepo,
                llmProfileRepo,
                translationService,
                dictDatabase,
                wordExplainService,
                appContext,
                coordinator,
                readingTimeRepo
            ) as T
        }
    }
}
