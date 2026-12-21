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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * LlmProfileRepository 单测：真实 Room 内存库验证 isActive 语义与默认档案创建。
 */
@RunWith(RobolectricTestRunner::class)
class LlmProfileRepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: LlmProfileRepository

    @Before
    fun setUp() {
        db = newInMemoryDb()
        repo = LlmProfileRepository(db.llmProfileDao(), db.llmCredentialDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    /** 直接落库一个档案（复用生产的 [toEntity] 映射，避免手抄字段导致漏测）。 */
    private suspend fun insertProfile(name: String, isActive: Boolean): Long =
        db.llmProfileDao().insert(LlmProfile(name = name).toEntity(isActive))

    @Test
    fun `updateProfile keeps isActive unchanged`() = runBlocking {
        // 档案 A 活跃、B 非活跃；编辑 A 的模型名不应把 A 打回非活跃（否则翻译管线失去生效配置）
        val activeId = insertProfile("A", isActive = true)
        insertProfile("B", isActive = false)

        val edited = LlmProfile(
            id = activeId, name = "A", apiKey = "k2", model = "model-edited"
        )
        repo.updateProfile(edited)

        val stillActive = repo.activeProfile.first()
        assertNotNull("更新后活跃配置不应丢失", stillActive)
        assertEquals("A", stillActive!!.name)
        assertEquals("model-edited", stillActive.model)

        // 编辑非活跃档案也不应把它变成活跃
        val inactiveId = db.llmProfileDao().getAll().first().first { it.name == "B" }.id
        repo.updateProfile(LlmProfile(id = inactiveId, name = "B", model = "b-model"))
        assertEquals("A", repo.activeProfile.first()!!.name)
        val bRow = db.llmProfileDao().getAll().first().first { it.id == inactiveId }
        assertFalse(bRow.isActive)
        assertEquals("b-model", bRow.model)
    }

    @Test
    fun `ensureDefaultProfile creates default profile once`() = runBlocking {
        assertNull(repo.activeProfile.first())
        repo.ensureDefaultProfile()
        val created = repo.activeProfile.first()
        assertNotNull("空表应创建默认档案", created)
        assertEquals("默认配置", created!!.name)
        assertEquals("deepseek", created.providerId)
        assertEquals("deepseek-v4-flash", created.model)
        assertEquals(1_048_576, created.contextWindow)
        assertEquals(com.vibereading.app.domain.model.ReasoningEffort.OFF, created.reasoningEffort)

        // 表非空时幂等：不再重复创建，也不会清掉已有档案
        repo.ensureDefaultProfile()
        assertEquals(1, db.llmProfileDao().count())
    }

    @Test
    fun `isActive and profileCount reflect persisted rows`() = runBlocking {
        assertEquals(0, repo.profileCount())
        val activeId = insertProfile("A", isActive = true)
        val inactiveId = insertProfile("B", isActive = false)
        assertEquals(2, repo.profileCount())
        assertEquals(true, repo.isActive(activeId))
        assertEquals(false, repo.isActive(inactiveId))
        assertEquals(false, repo.isActive(9999L))
    }


    @Test
    fun `ensureDefaultProfile does not overwrite user key`() = runBlocking {
        val id = insertProfile("默认配置", isActive = true)
        db.llmProfileDao().update(
            db.llmProfileDao().getById(id)!!.copy(apiKey = "user-filled-key")
        )

        repo.ensureDefaultProfile()

        assertEquals("用户手填的 key 不应被覆盖", "user-filled-key", repo.activeProfile.first()!!.apiKey)
    }

    @Test
    fun `rememberApiKey stores trims and reuses by provider and normalized base`() = runBlocking {
        assertEquals("", repo.savedApiKey("deepseek", "https://api.deepseek.com"))

        repo.rememberApiKey("deepseek", " https://api.deepseek.com/ ", "  sk-deepseek  ")
        assertEquals("sk-deepseek", repo.savedApiKey("deepseek", "https://api.deepseek.com"))
        assertEquals("tail slash normalized", "sk-deepseek", repo.savedApiKey("deepseek", "https://api.deepseek.com/"))
        assertEquals("blank base normalized", "sk-deepseek", repo.savedApiKey("deepseek", "  https://api.deepseek.com///  "))

        // 不同服务商或不同 API Base（自定义网关）互不复用，避免把 Key 发往其他主机
        assertEquals("", repo.savedApiKey("openai", "https://api.deepseek.com"))
        assertEquals("", repo.savedApiKey("deepseek", "https://proxy.example.com/v1"))

        repo.rememberApiKey("custom-openai", "https://proxy.example.com/v1", "sk-proxy")
        assertEquals("sk-proxy", repo.savedApiKey("custom-openai", "https://proxy.example.com/v1"))

        // 覆盖更新
        repo.rememberApiKey("deepseek", "https://api.deepseek.com", "sk-deepseek-2")
        assertEquals("sk-deepseek-2", repo.savedApiKey("deepseek", "https://api.deepseek.com"))

        // 清空即删除，不影响同服务商其他 Base
        repo.rememberApiKey("custom-openai", "https://proxy.example.com/v1", "   ")
        assertEquals("", repo.savedApiKey("custom-openai", "https://proxy.example.com/v1"))
        assertEquals("sk-deepseek-2", repo.savedApiKey("deepseek", "https://api.deepseek.com"))
    }

    @Test
    fun `credential operations ignore blank provider or base`() = runBlocking {
        repo.rememberApiKey("", "https://api.deepseek.com", "sk-x")
        repo.rememberApiKey("deepseek", "   ", "sk-x")
        assertTrue(db.llmCredentialDao().getAll().isEmpty())
        assertEquals("", repo.savedApiKey("", "https://api.deepseek.com"))
        assertEquals("", repo.savedApiKey("deepseek", " "))
    }

    @Test
    fun `credential lookup trims provider and canonicalizes known preset id`() = runBlocking {
        repo.rememberApiKey("  deepseek  ", "https://api.deepseek.com/", "sk-x")
        assertEquals("sk-x", repo.savedApiKey("deepseek", "https://api.deepseek.com"))
        assertEquals("sk-x", repo.savedApiKey(" deepseek ", "https://api.deepseek.com/"))

        // 未知自定义 provider 保留 trim 后原值，不误归到 custom-openai
        repo.rememberApiKey(" my-proxy ", "https://proxy.example.com/v1", "sk-y")
        assertEquals("sk-y", repo.savedApiKey("my-proxy", "https://proxy.example.com/v1"))
        assertEquals("", repo.savedApiKey("custom-openai", "https://proxy.example.com/v1"))
    }

    @Test
    fun `activeLlmSettings falls back to remembered credential when active profile key is blank`() = runBlocking {
        val id = insertProfile("A", isActive = false)
        db.llmProfileDao().update(
            db.llmProfileDao().getById(id)!!.copy(
                providerId = "deepseek",
                apiKey = "",
                apiBase = "https://api.deepseek.com",
                model = "deepseek-v4-flash",
                isActive = true
            )
        )
        assertEquals("", repo.activeLlmSettings.first().apiKey)

        repo.rememberApiKey("deepseek", "https://api.deepseek.com", "sk-remembered")
        val settings = repo.activeLlmSettings.first { it.apiKey == "sk-remembered" }
        assertEquals("sk-remembered", settings.apiKey)
        assertEquals("deepseek-v4-flash", settings.model)
        assertEquals("deepseek", settings.providerId)
    }

    @Test
    fun `activeLlmSettings keeps profile key when present and ignores other provider credential`() = runBlocking {
        val id = insertProfile("A", isActive = false)
        db.llmProfileDao().update(
            db.llmProfileDao().getById(id)!!.copy(
                providerId = "deepseek",
                apiKey = "profile-key",
                apiBase = "https://api.deepseek.com",
                isActive = true
            )
        )
        repo.rememberApiKey("deepseek", "https://api.deepseek.com", "other-key")
        assertEquals("profile-key", repo.activeLlmSettings.first().apiKey)

        // 清空 profile Key 后回退到记忆 Key；不同 provider 的 Key 不会被误用
        db.llmProfileDao().update(db.llmProfileDao().getById(id)!!.copy(apiKey = ""))
        repo.rememberApiKey("openai", "https://api.deepseek.com", "wrong-provider")
        assertEquals("other-key", repo.activeLlmSettings.first().apiKey)
    }

    @Test
    fun `ensureDefaultProfile uses remembered key for default provider`() = runBlocking {
        repo.rememberApiKey("deepseek", "https://api.deepseek.com", "sk-default")
        repo.ensureDefaultProfile()
        val created = repo.activeProfile.first()!!
        assertEquals("默认配置", created.name)
        assertEquals("sk-default", created.apiKey)
        assertEquals("sk-default", repo.savedApiKey("deepseek", "https://api.deepseek.com"))
    }
}
