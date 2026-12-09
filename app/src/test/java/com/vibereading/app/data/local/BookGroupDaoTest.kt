package com.vibereading.app.data.local

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vibereading.app.data.local.entity.BookGroupEntity
import com.vibereading.app.newInMemoryDb
import com.vibereading.app.seedBookAndChapters
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * 书架分组 DAO 回归测试：展示顺序、重命名、整表重排，
 * 以及删除分组时 books.groupId 经外键 SET NULL 回落到未分组。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BookGroupDaoTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = newInMemoryDb()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `groups observe in order and reorder rewrites indices`() = runBlocking {
        val dao = db.bookGroupDao()
        val first = dao.insert(BookGroupEntity(name = "甲", orderIndex = 0))
        val second = dao.insert(BookGroupEntity(name = "乙", orderIndex = 1))

        val initial = dao.observeAll().first()
        assertEquals(listOf(first, second), initial.map { it.id })
        assertEquals(listOf(0, 1), initial.map { it.orderIndex })

        dao.reorder(listOf(second, first))
        val reordered = dao.observeAll().first()
        assertEquals(listOf(second, first), reordered.map { it.id })
        assertEquals(listOf(0, 1), reordered.map { it.orderIndex })
    }

    @Test
    fun `rename only changes name`() = runBlocking {
        val dao = db.bookGroupDao()
        val id = dao.insert(BookGroupEntity(name = "旧名", orderIndex = 3))

        dao.rename(id, "新名")

        val group = dao.getAllOnce().single()
        assertEquals("新名", group.name)
        assertEquals(3, group.orderIndex)
    }

    @Test
    fun `delete group moves its books back to ungrouped`() = runBlocking {
        seedBookAndChapters(db, bookId = 1L, chapterCount = 1)
        val groupId = db.bookGroupDao().insert(BookGroupEntity(name = "甲组", orderIndex = 0))
        assertTrue(db.bookDao().updateGroup(1L, groupId) > 0)
        assertEquals(groupId, db.bookDao().getBookById(1L)!!.groupId)

        db.bookGroupDao().delete(groupId)

        assertNull(db.bookDao().getBookById(1L)!!.groupId)
        assertTrue(db.bookGroupDao().getAllOnce().isEmpty())
    }
}
