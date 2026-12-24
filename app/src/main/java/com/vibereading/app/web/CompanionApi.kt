package com.vibereading.app.web

import com.vibereading.app.data.repository.BookRepository
import com.vibereading.app.data.repository.ChapterRepository
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.data.repository.SettingsRepository
import com.vibereading.app.domain.importer.BookImportUseCase
import com.vibereading.app.domain.model.Book
import com.vibereading.app.domain.model.BookShelfItem
import com.vibereading.app.domain.model.Chapter
import com.vibereading.app.domain.model.ReadingPosition
import com.vibereading.app.domain.model.ReplaceRule
import com.vibereading.app.domain.parser.SourceLanguageDetector
import com.vibereading.app.domain.parser.TextPurifier
import com.vibereading.app.ui.reader.TranslationCoordinator
import com.vibereading.app.ui.reader.TranslationLaunchResult
import com.vibereading.app.ui.reader.TranslationTaskKey
import com.vibereading.app.ui.reader.content.ReadingContent
import com.vibereading.app.log.AppLog
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Web 伴读服务的业务处理层（ADR-005）：纯 suspend 函数，返回可 Gson 序列化的 DTO，
 * 由 [CompanionServer] 的阻塞线程经 runBlocking 桥接调用。
 *
 * 定位边界：读书籍与共享进度、翻译「开始/重试」与网页导入书籍（复用 [BookImportUseCase]）；
 * 不提供删书和 LLM 配置管理。
 */
class CompanionApi(
    private val bookRepo: BookRepository,
    private val chapterRepo: ChapterRepository,
    private val llmProfileRepo: LlmProfileRepository,
    private val coordinatorProvider: () -> TranslationCoordinator,
    private val settingsRepo: SettingsRepository? = null,
    private val bookImport: BookImportUseCase = BookImportUseCase(bookRepo, chapterRepo),
    /** 测试可注入时钟以验证规则缓存 TTL；运行时默认取系统时间。 */
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val rulesCacheTtlMs: Long = DEFAULT_RULES_CACHE_TTL_MS
) {

    private data class CachedRules(val rules: List<ReplaceRule>?, val loadedAt: Long)

    private data class PurifierState(
        val rules: List<ReplaceRule>,
        val purifiers: ConcurrentHashMap<String, TextPurifier>
    )

    private data class ProgressStamp(val chapterId: Long, val offset: Int)

    /**
     * 替换净化规则来自 DataStore，但章节状态轮询每 4s 就会调用；缓存短 TTL
     * 避免每次轮询都读多次 DataStore。规则变更最迟一个 TTL 生效。
     */
    @Volatile
    private var rulesCache: CachedRules? = null

    /** 规则集不变时复用按书名编译好的 [TextPurifier]，避免每次轮询重复编译正则。 */
    @Volatile
    private var purifierState: PurifierState? = null

    /** 每本书上次成功回写的进度；用于跳过同章同 offset 的重复写库与日志落盘。 */
    private val lastSavedProgress = ConcurrentHashMap<Long, ProgressStamp>()
    private val progressMutex = Mutex()

    // ── 书架 ──

    suspend fun books(): List<CompanionBook> {
        val rules = activeRules()
        return bookRepo.getShelfItems().first()
            .sortedByDescending { it.book.lastReadAt }
            .map { item ->
                CompanionBook.from(item, purifierFor(rules, item.book.title))
            }
    }

    suspend fun book(bookId: Long): Book? = bookRepo.getBookByIdOnce(bookId)

    // ── 章节列表（目录 + 状态轮询共用） ──

    suspend fun chapterList(bookId: Long): CompanionChapterList? {
        val book = bookRepo.getBookByIdOnce(bookId) ?: return null
        val purifier = purifierFor(activeRules(), book.title)
        val chapters = chapterRepo.getChaptersByBookList(bookId)
        val lastReadChapter = chapters.find { it.id == book.lastReadChapterId }
        return CompanionChapterList(
            book = CompanionBook.from(
                BookShelfItem(
                    book = book,
                    translatedCount = chapters.count { it.status == Chapter.STATUS_DONE },
                    lastReadChapterTitle = lastReadChapter?.title,
                    progress = BookShelfItem.progressOf(book.totalChapters, lastReadChapter?.chapterIndex)
                ),
                purifier
            ),
            chapters = chapters.sortedBy { it.chapterIndex }
                .map { CompanionChapter.from(it, purifier) }
        )
    }

    // ── 章节正文 ──

    suspend fun chapterContent(bookId: Long, chapterId: Long): CompanionChapterContent? {
        val chapter = chapterRepo.getChapterById(bookId, chapterId) ?: return null
        // 伴读与 App 共用同一组规则；scope 按书名匹配，展示文本净化但 start/end 仍是原文坐标。
        val purifier = purifierForBook(activeRules(), bookId)
        return CompanionChapterContent.from(ReadingContent.fromChapter(chapter, purifier))
    }

    suspend fun chapterStatus(bookId: Long, chapterId: Long): CompanionChapter? {
        val chapter = chapterRepo.getChapterById(bookId, chapterId) ?: return null
        val purifier = purifierForBook(activeRules(), bookId)
        return CompanionChapter.from(chapter, purifier)
    }

    /** 无规则时不查书名（这是状态轮询热路径，避免每 4s 多一次 books 查询）。 */
    private suspend fun purifierForBook(rules: List<ReplaceRule>?, bookId: Long): TextPurifier? {
        if (rules == null) return null
        return purifierFor(rules, bookRepo.getBookByIdOnce(bookId)?.title.orEmpty())
    }

    /**
     * 总开关关闭或未配置时返回 null；规则集只读一次供同一请求内多本书复用。
     * 无规则时先读规则列表即可返回，省掉一次 enabled 读取。
     */
    private suspend fun activeRules(): List<ReplaceRule>? {
        val settings = settingsRepo ?: return null
        val now = nowMs()
        rulesCache?.let { cached ->
            val elapsed = now - cached.loadedAt
            if (elapsed in 0 until rulesCacheTtlMs) return cached.rules
        }
        val rules = settings.textRules.rules.first().takeIf { it.isNotEmpty() }
        val effective = if (rules == null) {
            null
        } else if (!settings.textRules.enabled.first()) {
            null
        } else {
            rules
        }
        rulesCache = CachedRules(effective, now)
        return effective
    }

    private fun purifierFor(rules: List<ReplaceRule>?, bookTitle: String): TextPurifier? {
        if (rules == null) return null
        val state = purifierState
        if (state != null && state.rules == rules) {
            return state.purifiers.computeIfAbsent(bookTitle) { TextPurifier(rules, it) }
        }
        val fresh = PurifierState(rules, ConcurrentHashMap<String, TextPurifier>())
        purifierState = fresh
        return fresh.purifiers.computeIfAbsent(bookTitle) { TextPurifier(rules, it) }
    }

    // ── 网页导入（与 App 共用 BookImportUseCase，ADR-005 修订） ──

    /**
     * 逐本导入网页上传的文件；单本失败不影响同批其它文件，错误原因直接回给前端。
     * 文件为 NanoHTTPD multipart 落盘的临时文件，由 [CompanionServer] 在请求结束后删除。
     */
    suspend fun importFiles(files: List<Pair<File, String>>): List<CompanionImportItem> =
        files.map { (file, fileName) ->
            val ext = fileName.substringAfterLast('.', "").lowercase()
            if (ext.isNotEmpty() && ext != "txt" && ext != "epub") {
                CompanionImportItem(fileName, ok = false, error = "仅支持 .txt / .epub 书籍")
            } else if (file.length() == 0L) {
                CompanionImportItem(fileName, ok = false, error = "文件为空")
            } else {
                try {
                    val imported = bookImport.importFile(file, fileName)
                    CompanionImportItem(
                        fileName = fileName,
                        ok = true,
                        bookId = imported.bookId,
                        title = imported.title,
                        chapterCount = imported.chapterCount,
                        sourceLanguage = imported.sourceLanguage,
                        format = imported.format
                    )
                } catch (e: Exception) {
                    AppLog.put("Web 伴读导入失败: $fileName", e)
                    CompanionImportItem(fileName, ok = false, error = e.message ?: "导入失败")
                }
            }
        }

    // ── 进度（伴读进度共享：后写覆盖，ADR-005） ──

    /**
     * 回写阅读进度：offset 以「视口顶部段落 startOffset」上报，此处按章节内容长度
     * 规范化后走与 App 相同的进度入口。落一条日志：浏览器端停驻的旧标签页在
     * visibilitychange/pagehide 时会回写其旧位置（后写覆盖），若手机侧随后被系统
     * 冻结杀进程，重开即表现为「回到章节首页」——日志用于事后指认这类回写。
     *
     * 去重：同书上一次已成功保存且数据库中仍是同章同 offset 时直接返回成功，
     * 不再写 Room 也不重复落盘日志；首次、位置变化、或 App 端已把进度改到别处
     * 时仍照常写库并记录日志，保证真实进度变化可追溯。
     */
    suspend fun saveProgress(bookId: Long, chapterId: Long, offset: Int): Boolean =
        progressMutex.withLock {
            val chapter = chapterRepo.getChapterById(bookId, chapterId) ?: return@withLock false
            val normalized = ReadingPosition.clampOffset(offset, chapter.content.length)
            val stamp = ProgressStamp(chapterId, normalized)
            if (lastSavedProgress[bookId] == stamp) {
                val current = bookRepo.getBookByIdOnce(bookId)
                if (current != null &&
                    current.lastReadChapterId == chapterId &&
                    current.lastReadOffset == normalized
                ) {
                    return@withLock true
                }
            }
            val ok = bookRepo.updateLastReadProgress(bookId, chapterId, normalized)
            if (ok) {
                lastSavedProgress[bookId] = stamp
                AppLog.put("Web 伴读回写进度：书 $bookId 章 $chapterId offset $normalized")
            }
            ok
        }

    // ── 显示模式 ──

    suspend fun setLanguageMode(bookId: Long, mode: String): Boolean {
        if (mode != SourceLanguageDetector.ZH && mode != SourceLanguageDetector.EN) return false
        return bookRepo.updateLanguageMode(bookId, mode)
    }

    // ── 翻译联动（仅开始/重试，ADR-005） ──

    /**
     * 对章节发起翻译（ADR-005：Web 只提供开始/重试）。同章活动任务幂等，
     * 不同章节可并行；数据库遗留 IN_PROGRESS 但内存无任务时按重试恢复。
     */
    suspend fun startTranslation(bookId: Long, chapterId: Long): TranslationStartResult {
        val book = bookRepo.getBookByIdOnce(bookId) ?: return TranslationStartResult(error = "书籍不存在")
        val chapter = chapterRepo.getChapterById(bookId, chapterId)
            ?: return TranslationStartResult(error = "章节不存在")
        if (chapter.status == Chapter.STATUS_DONE) {
            return TranslationStartResult(error = "该章已翻译完成，重译请在手机 App 内操作")
        }
        val settings = llmProfileRepo.activeLlmSettings.first()
        if (settings.apiKey.isBlank()) {
            return TranslationStartResult(error = "请先在手机 App 内配置 API Key")
        }

        val coordinator = coordinatorProvider()
        val key = TranslationTaskKey(bookId, chapterId)
        val launch = when {
            coordinator.isRunning(key) ->
                TranslationLaunchResult.AlreadyRunning(
                    key,
                    coordinator.stateOf(key)?.runId ?: 0L
                )
            chapter.status == Chapter.STATUS_PENDING ->
                coordinator.start(bookId, chapterId, settings, book.sourceLanguage)
            else ->
                coordinator.retry(bookId, chapterId, settings, book.sourceLanguage)
        }
        return when (launch) {
            is TranslationLaunchResult.Started -> {
                AppLog.put("Web 伴读触发翻译：书 $bookId 章 $chapterId")
                TranslationStartResult(started = true)
            }
            is TranslationLaunchResult.AlreadyRunning ->
                TranslationStartResult(alreadyRunning = true)
            is TranslationLaunchResult.Rejected ->
                TranslationStartResult(error = launch.reason)
            TranslationLaunchResult.NotFound ->
                TranslationStartResult(error = "章节不存在")
        }
    }

    companion object {
        /** 规则缓存默认 TTL：规则变更最迟约 5 秒在伴读端生效。 */
        private const val DEFAULT_RULES_CACHE_TTL_MS = 5_000L
    }
}

/** [CompanionApi.startTranslation] 的结果描述。 */
data class TranslationStartResult(
    val started: Boolean = false,
    val alreadyRunning: Boolean = false,
    val error: String? = null
)
