package com.vibereading.app.data.local.dao

import androidx.room.*
import com.vibereading.app.data.local.entity.ChapterEntity
import com.vibereading.app.domain.model.Chapter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 单次读取的原文/译文字符上限（SQLite 字符数）。10 万字符最坏 400KB，远低于 CursorWindow 的 2MB 上限。 */
private const val CONTENT_CHUNK_CHARS = 100_000

/** 章节行投影：正文只取前缀并附全长，避免 SELECT * 把超大章节整行塞进 CursorWindow。 */
private const val CHAPTER_ROW_COLUMNS =
    "id, bookId, title, section, chapterIndex, status, errorMessage, translationRunId, " +
        "substr(content, 1, $CONTENT_CHUNK_CHARS) AS content, " +
        "substr(translatedContent, 1, $CONTENT_CHUNK_CHARS) AS translatedContent, " +
        "length(content) AS contentLength, length(translatedContent) AS translatedLength"

/**
 * 章节投影行：正文/译文只含前 [CONTENT_CHUNK_CHARS] 个字符，[contentLength]/[translatedLength]
 * 是 SQLite `length()` 得到的完整字符数，用于判断是否需要继续分片读取。
 */
data class ChapterRow(
    val id: Long,
    val bookId: Long,
    val title: String,
    val section: String?,
    val chapterIndex: Int,
    val content: String,
    val translatedContent: String?,
    val status: Int,
    val errorMessage: String?,
    val translationRunId: Long,
    val contentLength: Int,
    val translatedLength: Int?
)

/** 按 SQLite 字符位置分片拼接；prefix 与 slice 都来自同一列，无需换算 UTF-16 偏移。 */
private suspend fun stitchContent(
    prefix: String,
    totalLength: Int,
    readSlice: suspend (Int) -> String?
): String {
    if (totalLength <= CONTENT_CHUNK_CHARS) return prefix
    val result = StringBuilder(prefix)
    var start = CONTENT_CHUNK_CHARS + 1
    while (start <= totalLength) {
        result.append(readSlice(start).orEmpty())
        start += CONTENT_CHUNK_CHARS
    }
    return result.toString()
}

private suspend fun ChapterRow.toEntity(dao: ChapterDao) = ChapterEntity(
    id = id,
    bookId = bookId,
    title = title,
    section = section,
    chapterIndex = chapterIndex,
    content = stitchContent(content, contentLength) { dao.readContentSlice(id, it) },
    translatedContent = translatedContent?.let { prefix ->
        stitchContent(prefix, translatedLength ?: 0) { dao.readTranslatedContentSlice(id, it) }
    },
    status = status,
    errorMessage = errorMessage,
    translationRunId = translationRunId
)

@Dao
interface ChapterDao {

    // ── 受限投影查询：正文最多一页，超长部分按需分片 ──

    @Query("SELECT $CHAPTER_ROW_COLUMNS FROM chapters WHERE bookId = :bookId ORDER BY chapterIndex")
    fun getChapterRowsByBook(bookId: Long): Flow<List<ChapterRow>>

    @Query("SELECT $CHAPTER_ROW_COLUMNS FROM chapters WHERE id = :chapterId AND bookId = :bookId")
    suspend fun getChapterRowById(bookId: Long, chapterId: Long): ChapterRow?

    @Query("SELECT $CHAPTER_ROW_COLUMNS FROM chapters WHERE bookId = :bookId ORDER BY chapterIndex LIMIT 1")
    suspend fun getFirstChapterRow(bookId: Long): ChapterRow?

    @Query("SELECT $CHAPTER_ROW_COLUMNS FROM chapters WHERE id = :chapterId AND bookId = :bookId")
    fun getChapterRowByIdFlow(bookId: Long, chapterId: Long): Flow<ChapterRow?>

    @Query("SELECT $CHAPTER_ROW_COLUMNS FROM chapters WHERE bookId = :bookId ORDER BY chapterIndex")
    suspend fun getChapterRowsByBookList(bookId: Long): List<ChapterRow>

    @Query("SELECT substr(content, :start, $CONTENT_CHUNK_CHARS) FROM chapters WHERE id = :chapterId")
    suspend fun readContentSlice(chapterId: Long, start: Int): String?

    @Query("SELECT substr(translatedContent, :start, $CONTENT_CHUNK_CHARS) FROM chapters WHERE id = :chapterId")
    suspend fun readTranslatedContentSlice(chapterId: Long, start: Int): String?

    // ── 对上原有 API：调用方无需感知分页读取 ──

    fun getChaptersByBook(bookId: Long): Flow<List<ChapterEntity>> =
        getChapterRowsByBook(bookId).map { rows -> rows.map { it.toEntity(this) } }

    suspend fun getChapterById(bookId: Long, chapterId: Long): ChapterEntity? =
        getChapterRowById(bookId, chapterId)?.toEntity(this)

    suspend fun getFirstChapter(bookId: Long): ChapterEntity? =
        getFirstChapterRow(bookId)?.toEntity(this)

    fun getChapterByIdFlow(bookId: Long, chapterId: Long): Flow<ChapterEntity?> =
        getChapterRowByIdFlow(bookId, chapterId).map { it?.toEntity(this) }

    suspend fun getChaptersByBookList(bookId: Long): List<ChapterEntity> =
        getChapterRowsByBookList(bookId).map { it.toEntity(this) }

    @Insert
    suspend fun insertAll(chapters: List<ChapterEntity>): List<Long>

    @Update
    suspend fun update(chapter: ChapterEntity)

    // ── 翻译任务状态机（数据库级 stale 防护） ──
    // 每个任务持有自增 runId：开始翻译时写入，完成/失败/取消必须带同一 runId 才生效。
    // 旧任务即使绕过内存代际判断，也会被 WHERE translationRunId = :runId 拒绝写入。

    /** 开始翻译：标记 IN_PROGRESS 并登记 runId（归零旧 errorMessage）；返回更新行数。 */
    @Query("""
        UPDATE chapters
        SET status = :status, translationRunId = :runId, errorMessage = NULL
        WHERE id = :chapterId AND bookId = :bookId
    """)
    suspend fun startTranslationRun(bookId: Long, chapterId: Long, runId: Long, status: Int): Int

    /** 完成翻译：仅当 runId 匹配才写译文；返回更新行数（0=任务已失效）。 */
    @Query("""
        UPDATE chapters
        SET translatedContent = :content, status = :status, errorMessage = NULL, translationRunId = 0
        WHERE id = :chapterId AND bookId = :bookId AND translationRunId = :runId
    """)
    suspend fun completeTranslationRun(bookId: Long, chapterId: Long, runId: Long, content: String, status: Int): Int

    /** 翻译失败：仅当 runId 匹配才写错误；返回更新行数（0=任务已失效）。 */
    @Query("""
        UPDATE chapters
        SET status = :status, errorMessage = :errorMessage, translationRunId = 0
        WHERE id = :chapterId AND bookId = :bookId AND translationRunId = :runId
    """)
    suspend fun failTranslationRun(bookId: Long, chapterId: Long, runId: Long, status: Int, errorMessage: String?): Int

    /** 取消翻译：仅当 runId 匹配才恢复 PENDING；返回更新行数（0=任务已失效）。 */
    @Query("""
        UPDATE chapters
        SET status = :status, errorMessage = NULL, translationRunId = 0
        WHERE id = :chapterId AND bookId = :bookId AND translationRunId = :runId
    """)
    suspend fun cancelTranslationRun(bookId: Long, chapterId: Long, runId: Long, status: Int): Int

    /** 一般状态写入（不涉及翻译 run，如章节过长等一次性判定）。 */
    @Query("UPDATE chapters SET status = :status, errorMessage = :errorMessage WHERE id = :chapterId AND bookId = :bookId")
    suspend fun updateStatusWithError(bookId: Long, chapterId: Long, status: Int, errorMessage: String?): Int

    /** 用户重置翻译：无条件清译文、错误和 runId，恢复 PENDING。 */
    @Query(
        "UPDATE chapters SET status = " + Chapter.STATUS_PENDING +
            ", translatedContent = NULL, errorMessage = NULL, translationRunId = 0 " +
            "WHERE id = :chapterId AND bookId = :bookId"
    )
    suspend fun resetChapter(bookId: Long, chapterId: Long): Int

    /** 整书重置翻译：更正书籍原文语言后清空全部章节译文并恢复 PENDING（ADR-003）。 */
    @Query(
        "UPDATE chapters SET status = " + Chapter.STATUS_PENDING +
            ", translatedContent = NULL, errorMessage = NULL, translationRunId = 0 " +
            "WHERE bookId = :bookId"
    )
    suspend fun resetAllChaptersForBook(bookId: Long): Int
}
