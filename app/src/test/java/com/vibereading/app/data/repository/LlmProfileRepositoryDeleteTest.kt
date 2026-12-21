package com.vibereading.app.data.repository

import com.vibereading.app.data.local.AppDatabase
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.newInMemoryDb
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** LlmProfileRepository 删除活跃配置自愈与单条读取测试（真实 Room 内存库）。 */
@RunWith(RobolectricTestRunner::class)
class LlmProfileRepositoryDeleteTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: LlmProfileRepository

    @Before
    fun setUp() {
        db = newInMemoryDb()
        repo = LlmProfileRepository(db.llmProfileDao(), db.llmCredentialDao(), db.llmModelDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun insertProfile(name: String, isActive: Boolean): Long =
        db.llmProfileDao().insert(LlmProfile(name = name).toEntity(isActive))

    @Test
    fun `getProfile reads the persisted row`() = runBlocking {
        val id = insertProfile("A", isActive = true)
        val loaded = repo.getProfile(id)
        assertNotNull(loaded)
        assertEquals(id, loaded!!.id)
        assertEquals("A", loaded.name)
        assertNull(repo.getProfile(id + 999))
    }

    @Test
    fun `deleteProfile keeps active unchanged when deleting inactive profile`() = runBlocking {
        val activeId = insertProfile("A", isActive = true)
        val inactiveId = insertProfile("B", isActive = false)

        repo.deleteProfile(inactiveId)

        assertEquals(activeId, repo.activeProfile.first()?.id)
        assertNull(db.llmProfileDao().getById(inactiveId))
    }

    @Test
    fun `deleteProfile activates first remaining profile when deleting active`() = runBlocking {
        val activeId = insertProfile("A", isActive = true)
        val secondId = insertProfile("B", isActive = false)
        val thirdId = insertProfile("C", isActive = false)

        repo.deleteProfile(activeId)

        assertEquals(secondId, repo.activeProfile.first()?.id)
        assertFalse(db.llmProfileDao().getById(thirdId)!!.isActive)
        assertNull(db.llmProfileDao().getById(activeId))
    }

    @Test
    fun `deleteProfile of last remaining profile leaves no active`() = runBlocking {
        val onlyId = insertProfile("A", isActive = true)

        repo.deleteProfile(onlyId)

        assertNull(repo.activeProfile.first())
        assertEquals(0, db.llmProfileDao().count())
    }
}
