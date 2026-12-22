package com.vibereading.app.ui.bookshelf

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vibereading.app.data.image.BookImageStore
import com.vibereading.app.data.repository.BookGroupRepository
import com.vibereading.app.data.repository.BookRepository
import com.vibereading.app.data.repository.ChapterRepository
import com.vibereading.app.data.repository.SettingsRepository
import com.vibereading.app.domain.model.Book
import com.vibereading.app.domain.model.BookGroup
import com.vibereading.app.domain.model.BookShelfItem
import com.vibereading.app.domain.model.ShelfGroupFilter
import com.vibereading.app.domain.parser.EpubParser
import com.vibereading.app.domain.parser.SourceLanguageDetector
import com.vibereading.app.domain.parser.TxtParser
import com.vibereading.app.log.AppLog
import com.vibereading.app.ui.reader.TranslationCoordinator
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 书架排序方式。 */
object ShelfSort {
    const val RECENT = "recent"   // 最近阅读
    const val TITLE = "title"     // 书名
    const val CREATED = "created" // 上传时间
}

/** 排序方向。 */
object SortOrder {
    const val ASC = "asc"
    const val DESC = "desc"
}

/** 书架操作横幅消息；[isError] 决定错误/普通底色，不再从文案里猜「失败」二字。 */
data class ShelfMessage(val text: String, val isError: Boolean = false)

data class BookshelfUiState(
    val items: List<BookShelfItem> = emptyList(),
    val filteredItems: List<BookShelfItem> = emptyList(),
    val isLoading: Boolean = false,
    /** 首次数据到达前为 true：书架首帧显示骨架屏，避免品牌页淡出后先闪一下「书架空空如也」。 */
    val isInitialLoading: Boolean = true,
    /** 书架操作提示（导入结果 / 封面设置结果）。 */
    val shelfMessage: ShelfMessage? = null,
    /** "list" | "grid" —— 默认值与 [BookshelfPrefsStore] 的持久化默认值保持一致（都是 grid） */
    val layout: String = "grid",
    val sort: String = ShelfSort.RECENT,
    val sortOrder: String = SortOrder.DESC,
    /** 书名搜索关键词；与过滤结果同源，避免 UI 本地状态与 VM 过滤状态脱节。 */
    val searchQuery: String = "",
    /** 书架分组列表（按展示顺序）；一本书最多属于一个分组。 */
    val groups: List<BookGroup> = emptyList(),
    /** 当前分组筛选：0 = 全部分组，-1 = 未分组，正数 = 分组 id。 */
    val groupFilter: Long = ShelfGroupFilter.ALL,
    /** 外部应用「打开方式 / 分享」导入成功、待自动打开的新书 id（一次性事件）。 */
    val pendingOpenBookId: Long? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class BookshelfViewModel(
    private val bookRepo: BookRepository,
    private val chapterRepo: ChapterRepository,
    private val groupRepo: BookGroupRepository,
    private val settingsRepo: SettingsRepository,
    private val translationCoordinator: TranslationCoordinator,
    /** 测试可关闭横幅自动收起，避免虚拟时间自动推进把待断言的瞬时消息清掉。 */
    private val autoDismissMessages: Boolean = true
) : ViewModel() {

    private val _uiState = MutableStateFlow(BookshelfUiState())
    val uiState: StateFlow<BookshelfUiState> = _uiState.asStateFlow()

    private val searchQuery = MutableStateFlow("")
    private var messageJob: Job? = null

    /**
     * 书架数据流是否订阅中。默认 true 兼容未接入页面生命周期的测试；
     * 真实界面由 [onScreenActive] / [onScreenInactive] 与 AppShell 可见性对齐。
     */
    private val screenActive = MutableStateFlow(true)

    /**
     * 书架页可见时恢复 Room / DataStore 订阅。离开书架、切到其它 Tab、进入阅读器或
     * App 退后台时由 [onScreenInactive] 取消订阅，避免后台因进度/译文写库反复查库与排序。
     */
    fun onScreenActive() {
        screenActive.value = true
    }

    /** 书架页不可见时暂停数据订阅；已缓存的 [_uiState] 保留，返回后立即呈现并刷新。 */
    fun onScreenInactive() {
        screenActive.value = false
    }

    // 排序方式 + 排序方向合成流
    private val sortPref = combine(settingsRepo.bookshelf.sort, settingsRepo.bookshelf.sortOrder) { sort, order -> sort to order }

    private data class ShelfPrefs(
        val layout: String,
        val sort: String,
        val sortOrder: String,
        val query: String
    )

    private data class ShelfSnapshot(
        val items: List<BookShelfItem>,
        val filteredItems: List<BookShelfItem>,
        val groups: List<BookGroup>,
        val groupFilter: Long,
        val prefs: ShelfPrefs
    )

    // 与书架列表无关的偏好合成流：布局 / 排序 / 搜索（主题色走 MaterialTheme，不在此重算）
    private val shelfPrefs = combine(
        settingsRepo.bookshelf.layout,
        sortPref,
        searchQuery
    ) { layout, (sort, sortOrder), query ->
        ShelfPrefs(layout, sort, sortOrder, query)
    }

    init {
        viewModelScope.launch {
            // 只在书架页可见时订阅 Room/偏好流：阅读器进度回写与翻译落库会高频失效
            // getShelfItems()，后台常驻收集会把每次写库都变成整本书架查询 + 排序 + 过滤。
            screenActive.flatMapLatest { active ->
                if (!active) {
                    emptyFlow<ShelfSnapshot>()
                } else {
                    combine(
                        bookRepo.getShelfItems(),
                        groupRepo.groups,
                        settingsRepo.bookshelf.groupFilter,
                        shelfPrefs
                    ) { items, groups, groupFilter, prefs ->
                        val sorted = sortItems(items, prefs.sort, prefs.sortOrder)
                        // 「全部」之外先按分组过滤，再叠加书名搜索；items 保留全量供空书架/分组计数使用
                        val inGroup = sorted.filter {
                            ShelfGroupFilter.matches(it.book.groupId, groupFilter)
                        }
                        val filtered = if (prefs.query.isBlank()) {
                            inGroup
                        } else {
                            inGroup.filter { it.book.title.contains(prefs.query.trim(), ignoreCase = true) }
                        }
                        ShelfSnapshot(sorted, filtered, groups, groupFilter, prefs)
                    }
                }
            }.collect { snapshot ->
                // 只更新书架数据字段：整体替换会清掉 isLoading / shelfMessage /
                // pendingOpenBookId 这些与列表发射无关的瞬时状态
                _uiState.update {
                    it.copy(
                        items = snapshot.items,
                        filteredItems = snapshot.filteredItems,
                        groups = snapshot.groups,
                        groupFilter = snapshot.groupFilter,
                        layout = snapshot.prefs.layout,
                        sort = snapshot.prefs.sort,
                        sortOrder = snapshot.prefs.sortOrder,
                        searchQuery = snapshot.prefs.query,
                        isInitialLoading = false
                    )
                }
            }
        }
        // 选中的分组被删除后自动回退「全部」，避免持久化一个不存在的筛选
        viewModelScope.launch {
            screenActive.flatMapLatest { active ->
                if (!active) {
                    emptyFlow<Pair<List<BookGroup>, Long>>()
                } else {
                    combine(groupRepo.groups, settingsRepo.bookshelf.groupFilter) { groups, filter ->
                        groups to filter
                    }
                }
            }.collect { (groups, filter) ->
                if (filter > 0 && groups.none { it.id == filter }) {
                    try {
                        settingsRepo.bookshelf.saveGroupFilter(ShelfGroupFilter.ALL)
                    } catch (e: Exception) {
                        AppLog.put("分组已删除，重置书架筛选失败 groupId=$filter", e)
                    }
                }
            }
        }
    }

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun switchLayout(layout: String) {
        viewModelScope.launch { settingsRepo.bookshelf.saveLayout(layout) }
    }

    fun switchSort(sort: String) {
        viewModelScope.launch { settingsRepo.bookshelf.saveSort(sort) }
    }

    fun switchSortOrder(order: String) {
        viewModelScope.launch { settingsRepo.bookshelf.saveSortOrder(order) }
    }

    /** 切换分组筛选（0=全部，-1=未分组，正数=分组 id）。 */
    fun selectGroupFilter(filter: Long) {
        viewModelScope.launch { settingsRepo.bookshelf.saveGroupFilter(filter) }
    }

    fun createGroup(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            try {
                groupRepo.create(trimmed)
            } catch (e: Exception) {
                AppLog.put("创建书架分组失败 name=$trimmed", e)
                showMessage(ShelfMessage("创建分组失败", isError = true))
            }
        }
    }

    fun renameGroup(id: Long, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            try {
                groupRepo.rename(id, trimmed)
            } catch (e: Exception) {
                AppLog.put("重命名书架分组失败 groupId=$id", e)
                showMessage(ShelfMessage("重命名分组失败", isError = true))
            }
        }
    }

    fun deleteGroup(id: Long) {
        viewModelScope.launch {
            try {
                groupRepo.delete(id)
            } catch (e: Exception) {
                AppLog.put("删除书架分组失败 groupId=$id", e)
                showMessage(ShelfMessage("删除分组失败", isError = true))
                return@launch
            }
            // 删除的是当前筛选分组时立即回退，不必等 stale 监测流下一轮发射
            if (_uiState.value.groupFilter == id) {
                try {
                    settingsRepo.bookshelf.saveGroupFilter(ShelfGroupFilter.ALL)
                } catch (e: Exception) {
                    AppLog.put("删除分组后重置筛选失败 groupId=$id", e)
                }
            }
        }
    }

    fun moveGroup(id: Long, up: Boolean) {
        viewModelScope.launch {
            try {
                groupRepo.move(id, up)
            } catch (e: Exception) {
                AppLog.put("调整书架分组顺序失败 groupId=$id", e)
                showMessage(ShelfMessage("调整分组顺序失败", isError = true))
            }
        }
    }

    /** 把书移动到指定分组；null = 未分组。 */
    fun assignGroup(bookId: Long, groupId: Long?) {
        viewModelScope.launch {
            try {
                if (!bookRepo.updateGroup(bookId, groupId)) {
                    showMessage(ShelfMessage("移动分组失败：书籍不存在", isError = true))
                }
            } catch (e: Exception) {
                AppLog.put("移动书籍分组失败 bookId=$bookId", e)
                showMessage(ShelfMessage("移动分组失败", isError = true))
            }
        }
    }

    /** 书架排序：最近阅读 / 书名 / 上传时间，支持升序/降序。 */
    private fun sortItems(items: List<BookShelfItem>, sort: String, sortOrder: String): List<BookShelfItem> {
        val ascending = sortOrder == SortOrder.ASC
        return when (sort) {
            ShelfSort.TITLE -> if (ascending) items.sortedBy { it.book.title } else items.sortedByDescending { it.book.title }
            ShelfSort.CREATED -> if (ascending) items.sortedBy { it.book.createdAt } else items.sortedByDescending { it.book.createdAt }
            else -> if (ascending) items.sortedBy { it.book.lastReadAt } else items.sortedByDescending { it.book.lastReadAt }
        }
    }

    /** 展示一条横幅消息，并在 4 秒后自动收起；新消息会顶掉旧消息的定时器。 */
    private fun showMessage(message: ShelfMessage, durationMs: Long = 4000L) {
        messageJob?.cancel()
        _uiState.update { it.copy(shelfMessage = message) }
        if (!autoDismissMessages) return
        messageJob = viewModelScope.launch {
            delay(durationMs)
            if (_uiState.value.shelfMessage === message) {
                _uiState.update { it.copy(shelfMessage = null) }
            }
        }
    }

    /** 导入结果：message 进书架横幅，bookId 供「外部打开」导入后自动跳转阅读器。 */
    private data class ImportResult(val bookId: Long, val message: String)

    /**
     * 上传/外部打开导入书籍。
     *
     * @param autoOpenAfterImport 外部应用「打开方式 / 分享」触发时置 true：
     *   成功后在 [BookshelfUiState.pendingOpenBookId] 标记新书，由书架 UI 自动打开。
     */
    fun uploadBook(context: Context, uri: Uri, autoOpenAfterImport: Boolean = false) {
        // 同一时间只允许一个导入在跑：重复触发（连点／外部打开与手动导入重叠）直接忽略
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            try {
                val fileName = queryFileName(context, uri)
                // 部分 provider 的显示名不带扩展名：用 MIME 兜底识别 EPUB
                val isEpub = fileName.endsWith(".epub", ignoreCase = true) ||
                    context.contentResolver.getType(uri) == "application/epub+zip"
                // 解码/解析/落盘都在 IO 线程；Room suspend DAO 线程安全
                val result = withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw Exception("无法读取文件")
                    if (isEpub) importEpub(bytes, fileName) else importTxt(bytes, fileName)
                }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        pendingOpenBookId = if (autoOpenAfterImport) {
                            result.bookId
                        } else {
                            it.pendingOpenBookId
                        }
                    )
                }
                showMessage(ShelfMessage(result.message))
                // 新书默认未分组；清掉分组筛选，避免「导入成功却不在当前分组视图」。
                // 单独兜住写偏好失败：导入已经成功，不能因此把横幅改成「上传失败」
                if (_uiState.value.groupFilter != ShelfGroupFilter.ALL) {
                    try {
                        settingsRepo.bookshelf.saveGroupFilter(ShelfGroupFilter.ALL)
                    } catch (e: Exception) {
                        AppLog.put("导入后重置书架分组筛选失败", e)
                    }
                }
            } catch (e: Exception) {
                AppLog.put("书籍上传失败", e)
                _uiState.update { it.copy(isLoading = false) }
                showMessage(ShelfMessage("上传失败: ${e.message}", isError = true))
            }
        }
    }

    /** TXT 导入：解码 → 分章 → 判定原文语言 → 入库。 */
    private suspend fun importTxt(bytes: ByteArray, fileName: String): ImportResult {
        val text = TxtParser.decodeBytes(bytes)
        val chapterDicts = TxtParser.parseText(text)
        if (chapterDicts.isEmpty()) throw Exception("未识别到任何章节")

        val title = fileName.removeSuffix(".txt").removeSuffix(".TXT")
            .ifBlank { "未知书名" }
        // 按章过滤空/短章后全书聚合判定（ADR-003）：前置下载站头部不能带偏中文正文
        val sourceLanguage = SourceLanguageDetector.detectBook(chapterDicts.map { it.content })

        val bookId = bookRepo.insert(
            Book(
                title = title,
                totalChapters = chapterDicts.size,
                sourceLanguage = sourceLanguage,
                languageMode = sourceLanguage // 首开即原文模式（ADR-003）
            )
        )
        return try {
            chapterRepo.insertAll(TxtParser.toChapters(bookId, chapterDicts))
            ImportResult(bookId, "「$title」上传成功，共 ${chapterDicts.size} 章")
        } catch (e: Exception) {
            AppLog.put("TXT 导入失败，回滚已写入数据 bookId=$bookId", e)
            cleanupFailedImport(bookId)
            throw e
        }
    }

    /**
     * EPUB 导入（ADR-002 D1）：一次性解包转换为纯文本章节入库，不保留原文件。
     * 图片在导入期落盘私有目录（BookImageStore），封面写入 books.coverPath。
     */
    private suspend fun importEpub(bytes: ByteArray, fileName: String): ImportResult {
        val parsed = EpubParser.parse(bytes) { imageBytes ->
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) opts.outWidth to opts.outHeight else null
        }
        if (parsed.chapters.isEmpty()) throw Exception("EPUB 没有可读章节")

        val title = parsed.meta.title?.takeIf { it.isNotBlank() }
            ?: fileName.removeSuffix(".epub").ifBlank { "未知书名" }
        // 按章过滤空/纯封面章节后全书聚合判定（ADR-003）
        val sourceLanguage = SourceLanguageDetector.detectBook(
            EpubParser.chapterTextsForDetection(parsed)
        )

        val newBook = Book(
            title = title,
            totalChapters = parsed.chapters.size,
            format = "epub",
            sourceLanguage = sourceLanguage,
            languageMode = sourceLanguage // 首开即原文模式（ADR-003）
        )
        val bookId = bookRepo.insert(newBook)
        return try {
            val nameByHref = BookImageStore.saveImages(bookId, parsed.images) { href ->
                val ext = href.substringAfterLast('.', "")
                if (ext.length in 1..5) ".$ext" else ".jpg"
            }
            parsed.coverBytes?.let { BookImageStore.saveEmbeddedCover(bookId, it) }?.let { coverPath ->
                // 定向更新封面列，避免整行覆盖掉刚写入的字段
                bookRepo.updateCoverPath(bookId, coverPath)
            }
            val dicts = EpubParser.toChapterDicts(bookId, parsed, { href -> nameByHref[href] }, sourceLanguage)
            // 空章节（如纯封面页产生的空卷首）剔除后定向修正总章数
            if (dicts.size != newBook.totalChapters) {
                bookRepo.updateTotalChapters(bookId, dicts.size)
            }
            chapterRepo.insertAll(TxtParser.toChapters(bookId, dicts))
            ImportResult(bookId, "「$title」导入成功，共 ${dicts.size} 章")
        } catch (e: Exception) {
            AppLog.put("EPUB 导入失败，回滚已写入数据 bookId=$bookId", e)
            cleanupFailedImport(bookId)
            throw e
        }
    }

    /** 导入中途失败时清掉已插入的书籍记录与落盘的插图/封面，避免留下空书。 */
    private suspend fun cleanupFailedImport(bookId: Long) {
        try {
            BookImageStore.deleteBookFiles(bookId)
        } catch (e: Exception) {
            AppLog.put("导入回滚清理图片失败 bookId=$bookId", e)
        }
        try {
            bookRepo.delete(bookId)
        } catch (e: Exception) {
            AppLog.put("导入回滚删除书籍失败 bookId=$bookId", e)
        }
    }

    fun deleteBook(bookId: Long) {
        viewModelScope.launch {
            translationCoordinator.cancelBook(bookId)
            // 先清插图/封面磁盘文件再删库记录（ADR-002 D3）
            try {
                BookImageStore.deleteBookFiles(bookId)
            } catch (e: Exception) {
                AppLog.put("删书清理图片失败 bookId=$bookId", e)
            }
            bookRepo.delete(bookId)
        }
    }

    /**
     * 设置/更换封面：内容 URI 先流式拷到缓存临时文件（避免整张原图进堆），
     * 由 [BookImageStore.saveUserCover] 降采样 + EXIF 旋正后落盘。
     * 旧用户封面在写库成功后删除；内嵌封面备份保留，供「恢复原封面」。
     */
    fun setCover(context: Context, bookId: Long, uri: Uri) {
        viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                val temp = File(context.cacheDir, "cover_upload_${System.currentTimeMillis()}.tmp")
                var newPath: String? = null
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        temp.outputStream().use { input.copyTo(it) }
                    } ?: throw Exception("无法读取所选图片")
                    val book = bookRepo.getBookByIdOnce(bookId) ?: throw Exception("书籍不存在")
                    val oldPath = book.coverPath
                    newPath = BookImageStore.saveUserCover(bookId, temp)
                        ?: throw Exception("无法识别该图片")
                    if (!bookRepo.updateCoverPath(bookId, newPath)) {
                        throw Exception("书籍不存在")
                    }
                    if (oldPath != null && oldPath != newPath && !BookImageStore.isEmbeddedCover(oldPath)) {
                        BookImageStore.deleteCover(oldPath)
                    }
                    ShelfMessage("封面已更新")
                } catch (e: Exception) {
                    // 写库失败时清掉刚生成的封面文件，避免留下无主文件
                    newPath?.let { BookImageStore.deleteCover(it) }
                    AppLog.put("封面设置失败 bookId=$bookId", e)
                    ShelfMessage("封面保存失败：${e.message ?: "无法识别该图片"}", isError = true)
                } finally {
                    temp.delete()
                }
            }
            showMessage(message)
        }
    }

    /**
     * 移除当前封面：有内嵌备份则回退到出版社原封面，否则回退渐变占位。
     * 只删用户上传的封面文件，内嵌备份永不删除。
     */
    fun removeCover(bookId: Long) {
        viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    val book = bookRepo.getBookByIdOnce(bookId) ?: throw Exception("书籍不存在")
                    val current = book.coverPath
                    val embedded = BookImageStore.embeddedCoverPath(bookId)
                    if (BookImageStore.canRestoreEmbeddedCover(bookId, current)) {
                        if (!bookRepo.updateCoverPath(bookId, embedded)) throw Exception("书籍不存在")
                        current?.let { BookImageStore.deleteCover(it) }
                        ShelfMessage("已恢复原封面")
                    } else {
                        if (!bookRepo.updateCoverPath(bookId, null)) throw Exception("书籍不存在")
                        current?.takeIf { !BookImageStore.isEmbeddedCover(it) }
                            ?.let { BookImageStore.deleteCover(it) }
                        ShelfMessage("封面已移除")
                    }
                } catch (e: Exception) {
                    AppLog.put("移除封面失败 bookId=$bookId", e)
                    ShelfMessage("封面移除失败", isError = true)
                }
            }
            showMessage(message)
        }
    }

    /**
     * 修正书籍原文语言（ADR-003）：清空全部章节译文并重置显示模式为新原文语言。
     * 旧译文按原方向生成，方向反了是垃圾数据，必须清除，用户随后按新方向重新翻译。
     */
    fun correctSourceLanguage(bookId: Long, sourceLanguage: String) {
        viewModelScope.launch {
            try {
                translationCoordinator.cancelBook(bookId)
                chapterRepo.resetAllChapters(bookId)
                bookRepo.updateSourceLanguage(bookId, sourceLanguage)
                bookRepo.updateLanguageMode(bookId, sourceLanguage) // 显示模式重置为新的原文语言
            } catch (e: Exception) {
                AppLog.put("修正书籍原文语言失败 bookId=$bookId", e)
            }
        }
    }

    /** 消费「导入后自动打开」的一次性标记（书架 UI 导航到阅读器后调用）。 */
    fun consumePendingOpenBook() {
        _uiState.update { it.copy(pendingOpenBookId = null) }
    }

    class Factory(
        private val bookRepo: BookRepository,
        private val chapterRepo: ChapterRepository,
        private val groupRepo: BookGroupRepository,
        private val settingsRepo: SettingsRepository,
        private val translationCoordinator: TranslationCoordinator
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BookshelfViewModel(bookRepo, chapterRepo, groupRepo, settingsRepo, translationCoordinator) as T
        }
    }
}

/** Query the display name from a content URI via ContentResolver. */
private fun queryFileName(context: Context, uri: Uri): String {
    return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (cursor.moveToFirst() && nameIndex >= 0) cursor.getString(nameIndex) else ""
    } ?: uri.lastPathSegment?.substringAfterLast("/") ?: ""
}
