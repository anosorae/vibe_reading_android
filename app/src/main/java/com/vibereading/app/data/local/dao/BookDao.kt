package com.vibereading.app.data.local.dao

import androidx.room.*
import com.vibereading.app.data.local.entity.BookEntity
import com.vibereading.app.domain.model.Chapter
import kotlinx.coroutines.flow.Flow

/**
 * 书架条目：书 + 派生译文数 + 最后阅读章节的标题与章序。
 * translatedCount 由 chapters 表的 DONE 状态实时统计，避免手动维护缓存字段。
 * 最后阅读章节用标量子查询取标题与章序，不能走 @Relation 关联整章——
 * 超大章节的 content 会撑爆 CursorWindow，让书架直接崩掉。
 */
data class BookWithProgress(
    @Embedded val book: BookEntity,
    val translatedCount: Int,
    val lastReadChapterTitle: String?,
    val lastReadChapterIndex: Int?
)

@Dao
interface BookDao {

    @Query("SELECT * FROM books ORDER BY createdAt DESC")
    fun getAllBooks(): Flow<List<BookEntity>>

    /** 书架查询：派生译文数与最后阅读章节的标题/章序，均用标量子查询，不读正文列。 */
    @Query(
        // 状态值拼接 Chapter.STATUS_DONE：注解参数须为编译期常量，字符串模板不允许
        "SELECT books.*, (SELECT COUNT(*) FROM chapters " +
            "WHERE chapters.bookId = books.id AND chapters.status = " + Chapter.STATUS_DONE + ") " +
            "AS translatedCount, " +
            "(SELECT title FROM chapters WHERE id = books.lastReadChapterId) AS lastReadChapterTitle, " +
            "(SELECT chapterIndex FROM chapters WHERE id = books.lastReadChapterId) AS lastReadChapterIndex " +
            "FROM books"
    )
    fun getBooksWithProgress(): Flow<List<BookWithProgress>>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun getBookById(id: Long): BookEntity?

    @Query("SELECT * FROM books WHERE id = :id")
    fun getBookByIdFlow(id: Long): Flow<BookEntity?>

    @Insert
    suspend fun insert(book: BookEntity): Long

    @Update
    suspend fun update(book: BookEntity)

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("""
        UPDATE books
        SET lastReadChapterId = :chapterId, lastReadOffset = :offset, lastReadAt = :readAt
        WHERE id = :bookId
          AND EXISTS (
              SELECT 1 FROM chapters
              WHERE chapters.id = :chapterId AND chapters.bookId = :bookId
          )
    """)
    suspend fun updateLastReadProgress(bookId: Long, chapterId: Long, offset: Int, readAt: Long): Int

    /** 保存本书阅读语言模式（"zh" 或 "en"），按书绑定。 */
    @Query("UPDATE books SET languageMode = :mode WHERE id = :bookId")
    suspend fun updateLanguageMode(bookId: Long, mode: String): Int

    /** 更正本书原文语言（"zh" 或 "en"）；译文清空由 ChaptersDao.resetAllChaptersForBook 负责。 */
    @Query("UPDATE books SET sourceLanguage = :sourceLanguage WHERE id = :bookId")
    suspend fun updateSourceLanguage(bookId: Long, sourceLanguage: String): Int

    /** 把书移动到指定分组（null = 未分组）；删除分组时的回落由外键 SET NULL 负责。 */
    @Query("UPDATE books SET groupId = :groupId WHERE id = :bookId")
    suspend fun updateGroup(bookId: Long, groupId: Long?): Int

    /** 定向修正总章数（EPUB 剔除空章后更新），不整行覆盖其他字段。 */
    @Query("UPDATE books SET totalChapters = :totalChapters WHERE id = :bookId")
    suspend fun updateTotalChapters(bookId: Long, totalChapters: Int): Int

    /** 定向更新封面路径（null = 无封面），避免整行覆盖与并发写竞态。 */
    @Query("UPDATE books SET coverPath = :coverPath WHERE id = :bookId")
    suspend fun updateCoverPath(bookId: Long, coverPath: String?): Int
}
