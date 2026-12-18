package com.vibereading.app.data.repository

import com.vibereading.app.data.local.dao.BookDao
import com.vibereading.app.data.local.dao.BookWithProgress
import com.vibereading.app.data.local.entity.BookEntity
import com.vibereading.app.domain.model.Book
import com.vibereading.app.domain.model.BookShelfItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class BookRepository(private val bookDao: BookDao) {

    fun getAllBooks(): Flow<List<Book>> =
        bookDao.getAllBooks().map { list -> list.map { it.toDomain() } }

    /** 书架条目流（含派生译文数 + 最后阅读章节标题 + 进度比例）。排序在 ViewModel 内做。 */
    fun getShelfItems(): Flow<List<BookShelfItem>> =
        bookDao.getBooksWithProgress().map { list ->
            list.map { it.toShelfItem() }
        }

    fun getBookById(id: Long): Flow<Book?> =
        bookDao.getBookByIdFlow(id).map { it?.toDomain() }

    suspend fun getBookByIdOnce(id: Long): Book? =
        bookDao.getBookById(id)?.toDomain()

    suspend fun insert(book: Book): Long =
        bookDao.insert(book.toEntity())

    suspend fun update(book: Book) =
        bookDao.update(book.toEntity())

    suspend fun delete(id: Long) =
        bookDao.deleteById(id)

    /**
     * 保存阅读进度：记录章节及原文字符 offset。
     * [offset] 需由调用方按章节内容长度归一化（此处不读章节，无法补上界），
     * 统一用 [ReadingPosition.clampOffset]；本方法只兜底下界。
     */
    suspend fun updateLastReadProgress(bookId: Long, chapterId: Long, offset: Int): Boolean =
        bookDao.updateLastReadProgress(bookId, chapterId, offset.coerceAtLeast(0), System.currentTimeMillis()) > 0

    /** 保存本书阅读语言模式（"zh" 或 "en"）。 */
    suspend fun updateLanguageMode(bookId: Long, mode: String): Boolean =
        bookDao.updateLanguageMode(bookId, mode) > 0

    /** 更正本书原文语言（"zh" 或 "en"）；译文清空由 ChapterRepository.resetAllChapters 负责。 */
    suspend fun updateSourceLanguage(bookId: Long, sourceLanguage: String): Boolean =
        bookDao.updateSourceLanguage(bookId, sourceLanguage) > 0

    /** 把书移动到指定分组（null = 未分组）。 */
    suspend fun updateGroup(bookId: Long, groupId: Long?): Boolean =
        bookDao.updateGroup(bookId, groupId) > 0

    /** 定向修正总章数（EPUB 剔除空章后更新），返回是否命中书籍。 */
    suspend fun updateTotalChapters(bookId: Long, totalChapters: Int): Boolean =
        bookDao.updateTotalChapters(bookId, totalChapters) > 0

    /** 定向更新封面路径（null = 无封面），返回是否命中书籍。 */
    suspend fun updateCoverPath(bookId: Long, coverPath: String?): Boolean =
        bookDao.updateCoverPath(bookId, coverPath) > 0

    private fun BookEntity.toDomain() = Book(
        id = id, title = title, filePath = filePath,
        totalChapters = totalChapters,
        lastReadChapterId = lastReadChapterId, lastReadOffset = lastReadOffset,
        lastReadAt = lastReadAt, languageMode = languageMode,
        sourceLanguage = sourceLanguage,
        format = format, coverPath = coverPath, groupId = groupId, createdAt = createdAt
    )

    private fun Book.toEntity() = BookEntity(
        id = id, title = title, filePath = filePath,
        totalChapters = totalChapters,
        lastReadChapterId = lastReadChapterId, lastReadOffset = lastReadOffset,
        lastReadAt = lastReadAt, languageMode = languageMode,
        sourceLanguage = sourceLanguage,
        format = format, coverPath = coverPath, groupId = groupId, createdAt = createdAt
    )

    private fun BookWithProgress.toShelfItem() = BookShelfItem(
        book = book.toDomain(),
        translatedCount = translatedCount,
        lastReadChapterTitle = lastReadChapterTitle,
        progress = BookShelfItem.progressOf(book.totalChapters, lastReadChapterIndex)
    )
}
