package com.vibereading.app.data.repository

import com.vibereading.app.data.local.AppDatabase
import com.vibereading.app.newInMemoryDb
import com.vibereading.app.seedBookAndChapters
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 书架数据层的定向更新契约：修正总章数与替换/移除封面只改目标列，
 * 不能像旧实现那样用 stale Book 整行覆盖（会清掉并发写入的 coverPath / languageMode）。
 */
@RunWith(RobolectricTestRunner::class)
class BookRepositoryTargetedUpdateTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: BookRepository

    @Before
    fun setUp() {
        db = newInMemoryDb()
        repo = BookRepository(db.bookDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `updateTotalChapters only changes totalChapters`() = runBlocking {
        seedBookAndChapters(db, bookId = 1L, chapterCount = 3, bookTitle = "保留书名")
        repo.updateCoverPath(1L, "covers/1_embedded.jpg")
        repo.updateLanguageMode(1L, "en")

        assertTrue(repo.updateTotalChapters(1L, 2))

        val book = repo.getBookByIdOnce(1L)!!
        assertEquals(2, book.totalChapters)
        assertEquals("保留书名", book.title)
        assertEquals("covers/1_embedded.jpg", book.coverPath)
        assertEquals("en", book.languageMode)
        assertFalse(repo.updateTotalChapters(999L, 1))
    }

    @Test
    fun `updateCoverPath only changes coverPath and supports clearing`() = runBlocking {
        seedBookAndChapters(db, bookId = 1L, chapterCount = 4, bookTitle = "保留书名")
        repo.updateTotalChapters(1L, 4)
        repo.updateSourceLanguage(1L, "en")
        repo.updateLanguageMode(1L, "en")

        assertTrue(repo.updateCoverPath(1L, "covers/1_hash.jpg"))
        val withCover = repo.getBookByIdOnce(1L)!!
        assertEquals("covers/1_hash.jpg", withCover.coverPath)
        assertEquals(4, withCover.totalChapters)
        assertEquals("保留书名", withCover.title)
        assertEquals("en", withCover.sourceLanguage)
        assertEquals("en", withCover.languageMode)

        assertTrue(repo.updateCoverPath(1L, null))
        val cleared = repo.getBookByIdOnce(1L)!!
        assertNull(cleared.coverPath)
        assertEquals(4, cleared.totalChapters)
        assertEquals("保留书名", cleared.title)
        assertFalse(repo.updateCoverPath(999L, "covers/999_hash.jpg"))
    }
}
