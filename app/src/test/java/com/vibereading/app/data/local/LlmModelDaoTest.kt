package com.vibereading.app.data.local

import com.vibereading.app.data.local.entity.LlmProviderModelEntity
import com.vibereading.app.newInMemoryDb
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 模型缓存 DAO：按服务商 + Base 隔离、sortIndex 排序、整体替换（含空列表清空）。 */
@RunWith(RobolectricTestRunner::class)
class LlmModelDaoTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = newInMemoryDb()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun entity(provider: String, base: String, id: String, index: Int) =
        LlmProviderModelEntity(
            providerId = provider,
            apiBase = base,
            modelId = id,
            name = "Name $id",
            contextWindow = 128_000,
            maxOutputTokens = 32_000,
            reasoningSupported = true,
            reasoningToggle = false,
            efforts = "low,high",
            supportsTemperature = true,
            supportsTopP = false,
            sortIndex = index
        )

    @Test
    fun `replaceModels isolates provider base and preserves sort order`() = runBlocking {
        val dao = db.llmModelDao()
        dao.replaceModels("deepseek", "https://api.deepseek.com", listOf(
            entity("deepseek", "https://api.deepseek.com", "b", 1),
            entity("deepseek", "https://api.deepseek.com", "a", 0)
        ))
        dao.replaceModels("openai", "https://api.deepseek.com", listOf(
            entity("openai", "https://api.deepseek.com", "o", 0)
        ))

        assertEquals(
            listOf("a", "b"),
            dao.getModels("deepseek", "https://api.deepseek.com").map { it.modelId }
        )
        assertTrue(dao.getModels("deepseek", "https://api.openai.com/v1").isEmpty())
        assertEquals(listOf("o"), dao.getModels("openai", "https://api.deepseek.com").map { it.modelId })

        // 整体替换：旧条目移除、顺序按新列表 sortIndex
        dao.replaceModels("deepseek", "https://api.deepseek.com", listOf(
            entity("deepseek", "https://api.deepseek.com", "c", 0)
        ))
        assertEquals(
            listOf("c"),
            dao.getModels("deepseek", "https://api.deepseek.com").map { it.modelId }
        )
        // 传空列表清空该组合，不影响其他服务商
        dao.replaceModels("deepseek", "https://api.deepseek.com", emptyList())
        assertTrue(dao.getModels("deepseek", "https://api.deepseek.com").isEmpty())
        assertEquals(1, dao.getAll().size)
    }
}
