package com.vibereading.app.data.local

import com.vibereading.app.data.local.entity.LlmCredentialEntity
import com.vibereading.app.newInMemoryDb
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 凭据表 DAO：复合主键 REPLACE、组合隔离、删除与 observeAll 排序。 */
@RunWith(RobolectricTestRunner::class)
class LlmCredentialDaoTest {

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
    fun `upsert replaces same provider and base pair`() = runBlocking {
        val dao = db.llmCredentialDao()
        dao.upsert(LlmCredentialEntity("deepseek", "https://api.deepseek.com", "sk-1"))
        dao.upsert(LlmCredentialEntity("deepseek", "https://api.deepseek.com", "sk-2"))
        val all = dao.getAll()
        assertEquals(1, all.size)
        assertEquals("sk-2", all.single().apiKey)
        assertEquals("sk-2", dao.getApiKey("deepseek", "https://api.deepseek.com"))
    }

    @Test
    fun `provider and base combinations are isolated and delete only removes target`() = runBlocking {
        val dao = db.llmCredentialDao()
        dao.upsert(LlmCredentialEntity("deepseek", "https://api.deepseek.com", "sk-a"))
        dao.upsert(LlmCredentialEntity("deepseek", "https://proxy.example.com/v1", "sk-b"))
        dao.upsert(LlmCredentialEntity("openai", "https://api.deepseek.com", "sk-c"))

        dao.delete("deepseek", "https://api.deepseek.com")
        assertNull(dao.getApiKey("deepseek", "https://api.deepseek.com"))
        assertEquals("sk-b", dao.getApiKey("deepseek", "https://proxy.example.com/v1"))
        assertEquals("sk-c", dao.getApiKey("openai", "https://api.deepseek.com"))

        dao.clear()
        assertTrue(dao.getAll().isEmpty())
    }

    @Test
    fun `observeAll emits stable provider then base order`() = runBlocking {
        val dao = db.llmCredentialDao()
        dao.upsert(LlmCredentialEntity("openai", "https://api.openai.com/v1", "sk-o"))
        dao.upsert(LlmCredentialEntity("deepseek", "https://z.example.com/v1", "sk-z"))
        dao.upsert(LlmCredentialEntity("deepseek", "https://a.example.com/v1", "sk-a"))

        val all = dao.observeAll().first()
        assertEquals(
            listOf(
                "deepseek|https://a.example.com/v1",
                "deepseek|https://z.example.com/v1",
                "openai|https://api.openai.com/v1"
            ),
            all.map { "${it.providerId}|${it.apiBase}" }
        )
    }
}
