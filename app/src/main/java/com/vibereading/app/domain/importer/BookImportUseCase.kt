package com.vibereading.app.domain.importer

import android.graphics.BitmapFactory
import com.vibereading.app.data.image.BookImageStore
import com.vibereading.app.data.repository.BookRepository
import com.vibereading.app.data.repository.ChapterRepository
import com.vibereading.app.domain.model.Book
import com.vibereading.app.domain.parser.EpubParser
import com.vibereading.app.domain.parser.SourceLanguageDetector
import com.vibereading.app.domain.parser.TxtParser
import com.vibereading.app.log.AppLog
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 导入结果：书架「＋」/ 外部打开 / Web 伴读三条渠道共用的唯一契约。 */
data class ImportedBook(
    val bookId: Long,
    val title: String,
    val chapterCount: Int,
    val sourceLanguage: String,
    val format: String // "txt" | "epub"
) {
    val message: String
        get() = "「$title」${if (format == "epub") "导入成功" else "上传成功"}，共 $chapterCount 章"
}

/**
 * 书籍导入唯一入口（ADR-002 / ADR-003）：解码、分章、原文语言判定、插图/封面落盘与入库，
 * 中途失败清理已写入的书籍与图片文件，不留空书。
 *
 * 全链路流式读入：输入先落到临时文件，TXT 流式解码、EPUB 经 ZipFile 按需读取条目，
 * 内存占用随单章/单张图片走，而不是随整本书大小走。因此不设单本容量上限，
 * 手机与网页走同一口径。
 */
class BookImportUseCase(
    private val bookRepo: BookRepository,
    private val chapterRepo: ChapterRepository
) {
    /** 从输入流导入（书架「＋」与「外部打开」入口）。 */
    suspend fun importStream(
        input: InputStream,
        fileName: String,
        isEpubHint: Boolean = false
    ): ImportedBook = withContext(Dispatchers.IO) {
        val suffix = if (isEpub(fileName, isEpubHint)) ".epub" else ".txt"
        val temp = File.createTempFile("vr-import-", suffix)
        try {
            input.use { src -> FileOutputStream(temp).use { dst -> src.copyTo(dst, BUFFER_SIZE) } }
            importFile(temp, fileName, isEpubHint)
        } finally {
            temp.delete()
        }
    }

    /** 从已有本地文件导入（Web multipart 临时文件直接走这里，避免二次拷贝）。 */
    suspend fun importFile(
        file: File,
        fileName: String,
        isEpubHint: Boolean = false
    ): ImportedBook = withContext(Dispatchers.IO) {
        if (isEpub(fileName, isEpubHint)) importEpub(file, fileName) else importTxt(file, fileName)
    }

    private suspend fun importTxt(file: File, fileName: String): ImportedBook {
        val text = TxtParser.decodeFile(file)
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
            ImportedBook(bookId, title, chapterDicts.size, sourceLanguage, "txt")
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
    private suspend fun importEpub(file: File, fileName: String): ImportedBook {
        val parsed = EpubParser.parse(file) { imageBytes ->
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
            ImportedBook(bookId, title, dicts.size, sourceLanguage, "epub")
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

    private fun isEpub(fileName: String, isEpubHint: Boolean): Boolean =
        isEpubHint || fileName.endsWith(".epub", ignoreCase = true)

    companion object {
        private const val BUFFER_SIZE = 64 * 1024
    }
}
