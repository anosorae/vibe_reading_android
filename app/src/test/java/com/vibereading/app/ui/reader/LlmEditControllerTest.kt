package com.vibereading.app.ui.reader

import com.vibereading.app.data.local.AppDatabase
import com.vibereading.app.data.local.dao.LlmCredentialDao
import com.vibereading.app.data.local.entity.LlmCredentialEntity
import com.vibereading.app.data.remote.TranslationEvent
import com.vibereading.app.data.remote.TranslationService
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.domain.model.LlmModelInfo
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.domain.model.toLlmSettings
import com.vibereading.app.newInMemoryDb
import com.vibereading.app.teardownRoomAndMain
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
 * LlmEditController 单测：真实 Room 内存库验证编辑会话隔离、完整草稿保存、服务商/模型元数据回填、
 * 模型列表拉取（手动/防抖自动）与保存/测试 busy 互斥。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class LlmEditControllerTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: LlmProfileRepository
    private lateinit var scope: CoroutineScope
    private lateinit var host: TestHost
    private lateinit var service: TestTranslationService

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = newInMemoryDb()
        repo = LlmProfileRepository(db.llmProfileDao(), db.llmCredentialDao(), db.llmModelDao())
        scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        host = TestHost()
        service = TestTranslationService()
    }

    @After
    fun tearDown() {
        teardownRoomAndMain(db, scope)
    }

    private fun controller(
        debounceMs: Long = 700L,
        credentialDebounceMs: Long = 350L
    ) = LlmEditController(scope, repo, service, host, debounceMs, credentialDebounceMs)

    private suspend fun awaitState(
        controller: LlmEditController,
        predicate: (LlmEditState) -> Boolean
    ): LlmEditState = withContext(Dispatchers.Default) {
        withTimeout(5_000) { controller.state.first(predicate) }
    }

    private suspend fun awaitActiveModels(
        controller: LlmEditController,
        predicate: (LlmProviderModelsState) -> Boolean
    ): LlmProviderModelsState = withContext(Dispatchers.Default) {
        withTimeout(5_000) { controller.activeModels.first(predicate) }
    }

    private suspend fun awaitCredential(
        providerId: String,
        apiBase: String,
        expected: String
    ): Unit = withContext(Dispatchers.Default) {
        withTimeout(5_000) {
            while (repo.savedApiKey(providerId, apiBase) != expected) {
                delay(10)
            }
        }
    }

    private suspend fun seedSingleProfile(profile: LlmProfile): Long {
        val id = repo.addProfile(profile)
        repo.setActive(id)
        val saved = repo.getProfile(id)!!
        host.currentProfiles = listOf(saved)
        host.currentActiveProfileId = id
        host.currentLlmSettings = saved.toLlmSettings()
        return id
    }

    private fun profileA() = LlmProfile(
        name = "活跃A",
        providerId = "deepseek",
        apiKey = "key-a",
        apiBase = "https://a.example.com",
        model = "model-a",
        contextWindow = 64000,
        chapterMaxChars = 11111,
        maxOutputTokens = 1234,
        reasoningEffort = ReasoningEffort.HIGH,
        explainReasoningEffort = ReasoningEffort.HIGH,
        autoTranslateNext = false,
        temperature = 0.9f,
        topP = 0.7f
    )

    private fun profileB() = LlmProfile(
        name = "备用B",
        providerId = "deepseek",
        apiKey = "key-b",
        apiBase = "https://b.example.com",
        model = "model-b",
        contextWindow = 32000,
        chapterMaxChars = 22222,
        maxOutputTokens = 4321,
        reasoningEffort = ReasoningEffort.OFF,
        explainReasoningEffort = ReasoningEffort.HIGH,
        autoTranslateNext = true,
        temperature = 0.2f,
        topP = 0.4f
    )

    /** 落库 A（活跃）与 B（非活跃），并把当前快照交给 host。 */
    private suspend fun seedProfiles(): Pair<Long, Long> {
        val aId = repo.addProfile(profileA())
        val bId = repo.addProfile(profileB())
        repo.setActive(aId)
        val a = repo.getProfile(aId)!!
        val b = repo.getProfile(bId)!!
        host.currentProfiles = listOf(a, b)
        host.currentActiveProfileId = aId
        host.currentLlmSettings = a.toLlmSettings()
        return aId to bId
    }

    @Test
    fun `saving inactive profile keeps its own params and leaves active runtime untouched`() = runBlocking {
        val (aId, bId) = seedProfiles()
        val activeBefore = host.currentLlmSettings
        val controller = controller()

        controller.editProfile(bId)
        controller.updateName("备用B2")
        controller.updateApiKey("  key-b-new  ")
        controller.updateApiBase(" https://new.example.com  ")
        controller.updateModel(" model-b-new ")
        controller.updateContextWindow(96000)
        controller.updateReasoningEffortCustom("max")
        controller.updateExplainReasoningEffortCustom("low")
        controller.save()
        val saved = awaitState(controller) { !it.isSaving && !it.isEditing }

        assertTrue("编辑非活跃档案保存不应更新活跃运行时", host.updates.isEmpty())
        assertEquals(activeBefore, host.currentLlmSettings)
        val stored = repo.getProfile(bId)!!
        assertEquals("DeepSeek", stored.name)
        assertEquals("deepseek", stored.providerId)
        assertEquals("key-b-new", stored.apiKey)
        assertEquals("https://new.example.com", stored.apiBase)
        assertEquals("model-b-new", stored.model)
        assertEquals(96000, stored.contextWindow)
        // 非活跃档案自身参数必须保留，不能被活跃档案的温度/TopP/字符上限污染
        assertEquals(profileB().chapterMaxChars, stored.chapterMaxChars)
        assertEquals(profileB().maxOutputTokens, stored.maxOutputTokens)
        assertEquals(profileB().temperature, stored.temperature, 0.0001f)
        assertEquals(profileB().topP, stored.topP, 0.0001f)
        assertEquals(ReasoningEffort.DEFAULT, stored.reasoningEffort)
        assertEquals(ReasoningEffort.DEFAULT, stored.explainReasoningEffort)
        assertEquals("max", stored.reasoningEffortCustom)
        assertEquals("low", stored.explainReasoningEffortCustom)
        assertEquals(profileB().autoTranslateNext, stored.autoTranslateNext)
        assertFalse(db.llmProfileDao().getById(bId)!!.isActive)
        assertEquals(aId, repo.activeProfile.first()?.id)
        // 草稿回填当前活跃配置，不残留非活跃档案输入
        assertEquals(host.currentLlmSettings.apiKey, saved.draft.apiKey)
        assertEquals(host.currentLlmSettings.apiBase, saved.draft.apiBase)
        assertEquals(host.currentLlmSettings.model, saved.draft.model)
    }

    @Test
    fun `saving edited active profile updates runtime with its own params`() = runBlocking {
        val (aId, _) = seedProfiles()
        val controller = controller()

        controller.editProfile(aId)
        controller.updateApiKey("key-a-new")
        controller.updateApiBase("https://a2.example.com")
        controller.updateModel("model-a-new")
        controller.updateContextWindow(128000)
        controller.save()
        val saved = awaitState(controller) { !it.isSaving && !it.isEditing }

        val updated = host.updates.single()
        assertEquals("key-a-new", updated.apiKey)
        assertEquals("https://a2.example.com", updated.apiBase)
        assertEquals("model-a-new", updated.model)
        assertEquals(128000, updated.contextWindow)
        assertEquals(profileA().chapterMaxChars, updated.chapterMaxChars)
        assertEquals(profileA().maxOutputTokens, updated.maxOutputTokens)
        assertEquals(profileA().temperature, updated.temperature, 0.0001f)
        assertEquals(profileA().topP, updated.topP, 0.0001f)
        // 未知模型原枚举档位迁移为手动原值，保存后继续保持
        assertEquals(ReasoningEffort.DEFAULT, updated.reasoningEffort)
        assertEquals("high", updated.reasoningEffortCustom)
        assertEquals("model-a-new", saved.draft.model)
        val stored = repo.getProfile(aId)!!
        assertEquals("model-a-new", stored.model)
        assertEquals(128000, stored.contextWindow)
        assertEquals(profileA().chapterMaxChars, stored.chapterMaxChars)
        assertTrue(db.llmProfileDao().getById(aId)!!.isActive)
    }

    @Test
    fun `saving invalid api base reports saveError without writing or updating runtime`() = runBlocking {
        val (_, bId) = seedProfiles()
        val before = repo.getProfile(bId)!!
        val controller = controller()

        controller.editProfile(bId)
        controller.updateApiBase("not-a-url")
        controller.save()
        val failed = awaitState(controller) { !it.isSaving && it.saveError != null }

        assertEquals("API Base 需为 http(s) 地址", failed.saveError)
        assertNull(failed.testResult)
        assertEquals(before, repo.getProfile(bId))
        assertTrue(host.updates.isEmpty())
        assertTrue("校验失败仍停留在编辑态", failed.isEditing)
    }

    @Test
    fun `saving blank model reports validation error`() = runBlocking {
        val (_, bId) = seedProfiles()
        val controller = controller()

        controller.editProfile(bId)
        controller.updateModel("   ")
        controller.save()
        val failed = awaitState(controller) { !it.isSaving && it.saveError != null }

        assertEquals("请填写模型名称", failed.saveError)
        assertEquals(profileB().model, repo.getProfile(bId)!!.model)
    }

    @Test
    fun `testing invalid api base reports saveError without saving or calling service`() = runBlocking {
        val (_, bId) = seedProfiles()
        val before = repo.getProfile(bId)!!
        val controller = controller()

        controller.editProfile(bId)
        controller.updateApiBase("ftp://example.com")
        controller.testConnection()
        val failed = awaitState(controller) { !it.isTesting && it.saveError != null }

        assertEquals("API Base 需为 http(s) 地址", failed.saveError)
        assertNull(failed.testResult)
        assertEquals(before, repo.getProfile(bId))
        assertTrue(service.testedSettings.isEmpty())
        assertTrue(host.updates.isEmpty())
    }

    @Test
    fun `editing a field clears previous test result and save error`() = runBlocking {
        val (_, bId) = seedProfiles()
        val controller = controller()

        controller.editProfile(bId)
        controller.testConnection()
        var state = awaitState(controller) { !it.isTesting && it.testResult != null }
        assertEquals("ok", state.testResult)
        assertEquals(true, state.testSuccess)

        controller.updateApiKey("new-key")
        state = controller.state.value
        assertNull(state.testResult)
        assertNull(state.testSuccess)
        assertNull(state.saveError)

        // 失败消息为空时回退非空文案；测试失败只走 testResult，不写 saveError
        service.result = Result.failure(IllegalStateException(""))
        controller.updateApiBase("https://b.example.com")
        controller.testConnection()
        state = awaitState(controller) { !it.isTesting && it.testResult != null }
        assertEquals("连接测试失败", state.testResult)
        assertEquals(false, state.testSuccess)
        assertNull(state.saveError)

        controller.updateModel("new-model")
        state = controller.state.value
        assertNull(state.testResult)
        assertNull(state.testSuccess)
        assertNull(state.saveError)
    }

    @Test
    fun `testing inactive profile saves it with its own params and keeps editing session`() = runBlocking {
        val (_, bId) = seedProfiles()
        val controller = controller()

        controller.editProfile(bId)
        controller.updateApiKey("test-key")
        controller.updateApiBase("https://test.example.com")
        controller.updateModel("test-model")
        controller.testConnection()
        val done = awaitState(controller) { !it.isTesting && it.testResult != null }

        assertEquals("ok", done.testResult)
        assertEquals(true, done.testSuccess)
        assertEquals("测试后仍停留在编辑态", bId, done.editingProfileId)
        assertFalse(done.isNewProfile)
        assertTrue("测试非活跃档案不应更新活跃运行时", host.updates.isEmpty())

        val sent = service.testedSettings.single()
        assertEquals("test-key", sent.apiKey)
        assertEquals("https://test.example.com", sent.apiBase)
        assertEquals("test-model", sent.model)
        assertEquals(profileB().chapterMaxChars, sent.chapterMaxChars)
        assertEquals(profileB().temperature, sent.temperature, 0.0001f)
        assertEquals(profileB().contextWindow, sent.contextWindow)

        val stored = repo.getProfile(bId)!!
        assertEquals("test-model", stored.model)
        assertEquals(profileB().chapterMaxChars, stored.chapterMaxChars)
        assertEquals(profileB().temperature, stored.temperature, 0.0001f)
        assertFalse(db.llmProfileDao().getById(bId)!!.isActive)
    }

    @Test
    fun `save and test are mutually exclusive while one operation is in flight`() = runBlocking {
        val (_, bId) = seedProfiles()
        val controller = controller()
        controller.editProfile(bId)
        controller.updateApiBase("https://b.example.com")

        val gate = CompletableDeferred<Unit>()
        service.gate = gate
        controller.testConnection()
        awaitState(controller) { it.isTesting }

        controller.save()
        controller.testConnection()
        assertTrue(controller.state.value.isTesting)
        assertFalse(controller.state.value.isSaving)

        gate.complete(Unit)
        val done = awaitState(controller) { !it.isTesting && it.testResult != null }
        assertEquals("ok", done.testResult)
        assertEquals("并发入口必须被拒绝", 1, service.testedSettings.size)
    }

    @Test
    fun `selecting another model keeps provider api key`() = runBlocking {
        val id = seedSingleProfile(
            LlmProfile(
                name = "DeepSeek",
                providerId = "deepseek",
                apiKey = "sk-deepseek-key",
                apiBase = "https://api.deepseek.com",
                model = "deepseek-v4-flash"
            )
        )
        val controller = controller()
        controller.editProfile(id)
        awaitState(controller) { it.editingProfileId == id }

        controller.selectModel("deepseek-v4-pro")
        var draft = controller.state.value.draft
        assertEquals("切换模型不应清空 API Key", "sk-deepseek-key", draft.apiKey)
        assertEquals("deepseek-v4-pro", draft.model)

        controller.selectModel("deepseek-v4-flash")
        draft = controller.state.value.draft
        assertEquals("再次切换模型仍保留 API Key", "sk-deepseek-key", draft.apiKey)
        assertEquals("deepseek-v4-flash", draft.model)
    }

    @Test
    fun `switching provider remembers key and restores it per provider`() = runBlocking {
        val id = seedSingleProfile(
            LlmProfile(
                name = "A",
                providerId = "deepseek",
                apiKey = "key-a",
                apiBase = "https://api.deepseek.com",
                model = "deepseek-v4-flash"
            )
        )
        val controller = controller(credentialDebounceMs = 20L)
        controller.editProfile(id)
        awaitState(controller) { it.editingProfileId == id }

        controller.selectProvider("opencode-go")
        var state = awaitState(controller) { it.draft.providerId == "opencode-go" }
        assertEquals("切换服务商不得把旧 Key 带到新主机", "", state.draft.apiKey)

        // 输入新服务商 Key 后立刻切回（不等防抖写入），应记住新 Key 并恢复旧服务商 Key
        controller.updateApiKey("sk-go-key")
        controller.selectProvider("deepseek")
        state = awaitState(controller) {
            it.draft.providerId == "deepseek" && it.draft.apiKey == "key-a"
        }
        assertEquals("切回旧服务商应回填之前填过的 Key", "key-a", state.draft.apiKey)
        assertEquals("https://api.deepseek.com", state.draft.apiBase)

        controller.selectProvider("opencode-go")
        state = awaitState(controller) {
            it.draft.providerId == "opencode-go" && it.draft.apiKey == "sk-go-key"
        }
        assertEquals("再次切到 OpenCode Go 应恢复它的 Key", "sk-go-key", state.draft.apiKey)
        assertEquals("https://opencode.ai/inference/go/openai/v1", state.draft.apiBase)

        awaitCredential("deepseek", "https://api.deepseek.com", "key-a")
        awaitCredential("opencode-go", "https://opencode.ai/inference/go/openai/v1", "sk-go-key")
    }

    @Test
    fun `switching provider without saved key never reuses or sends old key`() = runBlocking {
        val id = seedSingleProfile(
            LlmProfile(
                name = "A",
                providerId = "deepseek",
                apiKey = "sk-only-deepseek",
                apiBase = "https://api.deepseek.com",
                model = "deepseek-v4-flash"
            )
        )
        val controller = controller(debounceMs = 20L, credentialDebounceMs = 20L)
        controller.editProfile(id)
        awaitState(controller) { it.editingProfileId == id }

        controller.selectProvider("openai")
        val state = awaitState(controller) { it.draft.providerId == "openai" }
        assertEquals("", state.draft.apiKey)
        assertEquals("https://api.openai.com/v1", state.draft.apiBase)
        delay(120)
        assertEquals("没有 Key 时不应自动拉模型", 0, service.fetchedSettings.size)
        assertEquals("新服务商不应拿到旧 Key", "", controller.state.value.draft.apiKey)
        // 旧服务商自己的 Key 仍被记住
        awaitCredential("deepseek", "https://api.deepseek.com", "sk-only-deepseek")
    }

    @Test
    fun `new profile reuses provider key saved by another profile`() = runBlocking {
        val controller1 = controller(debounceMs = 20L, credentialDebounceMs = 20L)
        controller1.startNewProfile()
        controller1.selectProvider("opencode-go")
        awaitState(controller1) { it.draft.providerId == "opencode-go" }
        controller1.updateName("Go 订阅")
        controller1.updateApiKey("sk-go-remembered")
        awaitState(controller1) { it.draft.apiKey == "sk-go-remembered" }

        controller1.selectModel("deepseek-v4.1-pro")
        assertEquals("sk-go-remembered", controller1.state.value.draft.apiKey)
        controller1.save()
        awaitState(controller1) { !it.isSaving && !it.isEditing }
        awaitCredential("opencode-go", "https://opencode.ai/inference/go/openai/v1", "sk-go-remembered")

        // 新控制器（无内存缓存）新建配置并选同一服务商：从持久化凭据自动回填 Key
        val controller2 = controller()
        controller2.startNewProfile()
        controller2.selectProvider("opencode-go")
        val filled = awaitState(controller2) {
            it.draft.providerId == "opencode-go" && it.draft.apiKey == "sk-go-remembered"
        }
        assertEquals("sk-go-remembered", filled.draft.apiKey)
        assertEquals("https://opencode.ai/inference/go/openai/v1", filled.draft.apiBase)
        assertEquals("glm-5.3", filled.draft.model)
    }

    @Test
    fun `editing another profile of same provider loads shared saved key`() = runBlocking {
        val activeId = repo.addProfile(
            LlmProfile(
                name = "A",
                providerId = "deepseek",
                apiKey = "sk-deepseek",
                apiBase = "https://api.deepseek.com",
                model = "deepseek-v4-flash"
            )
        )
        val otherId = repo.addProfile(
            LlmProfile(
                name = "B",
                providerId = "deepseek",
                apiKey = "",
                apiBase = "https://api.deepseek.com",
                model = "deepseek-v4-flash"
            )
        )
        repo.setActive(activeId)
        repo.rememberApiKey("deepseek", "https://api.deepseek.com", "sk-deepseek")
        val profiles = repo.profiles.first()
        host.currentProfiles = profiles
        host.currentActiveProfileId = activeId
        host.currentLlmSettings = profiles.first { it.id == activeId }.toLlmSettings()

        val controller = controller()
        controller.editProfile(otherId)
        val state = awaitState(controller) { it.editingProfileId == otherId && it.draft.apiKey == "sk-deepseek" }
        assertEquals("sk-deepseek", state.draft.apiKey)
        assertEquals("https://api.deepseek.com", state.draft.apiBase)
    }

    @Test
    fun `editing profile prefers latest provider credential over stale profile key`() = runBlocking {
        val id = seedSingleProfile(
            LlmProfile(
                name = "A",
                providerId = "deepseek",
                apiKey = "old-profile-key",
                apiBase = "https://api.deepseek.com",
                model = "deepseek-v4-flash"
            )
        )
        repo.rememberApiKey("deepseek", "https://api.deepseek.com", "latest-saved-key")
        val controller = controller()
        controller.editProfile(id)
        val state = awaitState(controller) { it.draft.apiKey == "latest-saved-key" }
        assertEquals("latest-saved-key", state.draft.apiKey)

        controller.selectModel("deepseek-v4-pro")
        assertEquals("latest-saved-key", controller.state.value.draft.apiKey)
    }

    @Test
    fun `typed key is remembered on cancel and clearing deletes credential`() = runBlocking {
        val controller = controller(debounceMs = 20L, credentialDebounceMs = 20L)
        controller.startNewProfile()
        controller.selectProvider("zhipu-coding-plan")
        awaitState(controller) { it.draft.providerId == "zhipu-coding-plan" }
        controller.updateApiKey("  zhipu-key  ")
        controller.cancelEdit()
        awaitCredential("zhipu-coding-plan", "https://open.bigmodel.cn/api/coding/paas/v4", "zhipu-key")

        // 取消后重新进入编辑：刚填的 Key 会被记住；清空 Key 后防抖删除凭据
        val controller2 = controller(debounceMs = 20L, credentialDebounceMs = 20L)
        controller2.startNewProfile()
        controller2.selectProvider("zhipu-coding-plan")
        awaitState(controller2) {
            it.draft.providerId == "zhipu-coding-plan" && it.draft.apiKey == "zhipu-key"
        }
        controller2.updateApiKey("")
        awaitCredential("zhipu-coding-plan", "https://open.bigmodel.cn/api/coding/paas/v4", "")
    }

    @Test
    fun `saving profile persists key under provider and normalized base`() = runBlocking {
        val controller = controller(credentialDebounceMs = 1_000L)
        controller.startNewProfile()
        controller.selectProvider("opencode-go")
        awaitState(controller) { it.draft.providerId == "opencode-go" }
        controller.updateName("Go")
        controller.updateApiKey("sk-go-save")
        controller.save()
        awaitState(controller) { !it.isSaving && !it.isEditing }
        awaitCredential("opencode-go", "https://opencode.ai/inference/go/openai/v1/", "sk-go-save")
    }

    @Test
    fun `fresh lookups see credentials saved by another controller without stale negative cache`() = runBlocking {
        val controller = controller(debounceMs = 20L, credentialDebounceMs = 20L)
        controller.startNewProfile()
        delay(80)
        assertEquals("初始无记忆 Key 为空", "", controller.state.value.draft.apiKey)

        // 另一个控制器（如设置页/阅读器另一实例）保存了 DeepSeek Key
        repo.rememberApiKey("deepseek", "https://api.deepseek.com", "sk-from-settings")

        controller.startNewProfile()
        val filled = awaitState(controller) { it.draft.apiKey == "sk-from-settings" }
        assertEquals("sk-from-settings", filled.draft.apiKey)
    }

    @Test
    fun `changing api base with blank key loads remembered key for new base`() = runBlocking {
        val proxyBase = "https://proxy.example.com/v1"
        repo.rememberApiKey("custom-openai", proxyBase, "sk-proxy-key")
        val controller = controller(debounceMs = 20L, credentialDebounceMs = 20L)
        controller.startNewProfile()
        controller.selectProvider("custom-openai")
        awaitState(controller) { it.draft.providerId == "custom-openai" }
        assertEquals("https://api.openai.com/v1", controller.state.value.draft.apiBase)

        controller.updateApiBase(proxyBase)
        val state = awaitState(controller) { it.draft.apiKey == "sk-proxy-key" }
        assertEquals("sk-proxy-key", state.draft.apiKey)
        assertEquals(proxyBase, state.draft.apiBase)
        // 新 Base 记忆没被误删
        awaitCredential("custom-openai", proxyBase, "sk-proxy-key")
    }

    @Test
    fun `changing api base does not bind or delete key before explicit save`() = runBlocking {
        val originalBase = "https://api.deepseek.com"
        val otherBase = "https://other.example.com/v1"
        repo.rememberApiKey("deepseek", originalBase, "sk-original")
        val id = seedSingleProfile(
            LlmProfile(
                name = "A",
                providerId = "deepseek",
                apiKey = "sk-original",
                apiBase = originalBase,
                model = "deepseek-v4-flash"
            )
        )
        val controller = controller(debounceMs = 20L, credentialDebounceMs = 20L)
        controller.editProfile(id)
        awaitState(controller) { it.editingProfileId == id && it.draft.apiKey == "sk-original" }

        controller.updateApiBase(otherBase)
        awaitState(controller) { it.draft.apiBase == otherBase }
        // 未改 Key，仅改 Base：不改写 Key，也不把旧 Key 绑定到新主机
        controller.cancelEdit()
        delay(120)
        assertEquals("旧 Base 记忆保持", "sk-original", repo.savedApiKey("deepseek", originalBase))
        assertEquals("取消编辑不应把 Key 写到新 Base", "", repo.savedApiKey("deepseek", otherBase))
    }

    @Test
    fun `saving after api base change binds key to new base explicitly`() = runBlocking {
        val originalBase = "https://api.deepseek.com"
        val otherBase = "https://other.example.com/v1"
        val id = seedSingleProfile(
            LlmProfile(
                name = "A",
                providerId = "deepseek",
                apiKey = "sk-original",
                apiBase = originalBase,
                model = "deepseek-v4-flash"
            )
        )
        val controller = controller(debounceMs = 20L, credentialDebounceMs = 20L)
        controller.editProfile(id)
        awaitState(controller) { it.editingProfileId == id }
        controller.updateApiBase(otherBase)
        controller.save()
        awaitState(controller) { !it.isSaving && !it.isEditing }
        awaitCredential("deepseek", otherBase, "sk-original")
    }

    @Test
    fun `typing key while saved key load is in flight keeps user input`() = runBlocking {
        val id = seedSingleProfile(
            LlmProfile(
                name = "A",
                providerId = "deepseek",
                apiKey = "",
                apiBase = "https://api.deepseek.com",
                model = "deepseek-v4-flash"
            )
        )
        repo.rememberApiKey("deepseek", "https://api.deepseek.com", "sk-old-saved")
        val gatedDao = GatedCredentialDao(db.llmCredentialDao())
        val gatedRepo = LlmProfileRepository(db.llmProfileDao(), gatedDao, db.llmModelDao())
        val gated = LlmEditController(scope, gatedRepo, service, host, 700L, 20L)

        gated.editProfile(id)
        withContext(Dispatchers.Default) {
            withTimeout(5_000) { gatedDao.started.await() }
        }
        gated.updateApiKey("sk-typed-by-user")
        gatedDao.release.complete(Unit)
        delay(80)
        assertEquals("用户已输入的新 Key 不得被迟到的凭据查询覆盖", "sk-typed-by-user", gated.state.value.draft.apiKey)
    }

    @Test
    fun `late saved key load after cancel edit does not overwrite new session`() = runBlocking {
        val id = seedSingleProfile(
            LlmProfile(
                name = "A",
                providerId = "deepseek",
                apiKey = "",
                apiBase = "https://api.deepseek.com",
                model = "deepseek-v4-flash"
            )
        )
        repo.rememberApiKey("deepseek", "https://api.deepseek.com", "sk-old-saved")
        val gatedDao = GatedCredentialDao(db.llmCredentialDao())
        val gatedRepo = LlmProfileRepository(db.llmProfileDao(), gatedDao, db.llmModelDao())
        val gated = LlmEditController(scope, gatedRepo, service, host, 700L, 20L)

        gated.editProfile(id)
        withContext(Dispatchers.Default) {
            withTimeout(5_000) { gatedDao.started.await() }
        }
        gated.cancelEdit()
        gatedDao.release.complete(Unit)
        delay(80)
        assertFalse(gated.state.value.isEditing)
        assertEquals("", gated.state.value.draft.apiKey)
    }

    @Test
    fun `active provider models load cached list and fallback to preset`() = runBlocking {
        val settings = LlmSettings(
            providerId = "deepseek",
            apiBase = "https://api.deepseek.com",
            apiKey = "sk-active",
            model = "deepseek-v4-flash"
        )
        host.currentLlmSettings = settings
        val controller = controller()
        controller.onActiveSettingsChanged(settings)
        assertEquals(
            "先立即展示内置目录模型",
            com.vibereading.app.domain.model.LlmProviderCatalog.provider("deepseek").models.size,
            controller.activeModels.value.models.size
        )
        assertFalse(controller.activeModels.value.hasRemoteModels)

        val cached = listOf(
            LlmModelInfo(id = "deepseek-custom-cached", name = "Cached", contextWindow = 256_000)
        )
        repo.saveCachedModels("deepseek", "https://api.deepseek.com", cached)
        controller.reloadActiveModels()
        val loaded = awaitActiveModels(controller) { it.hasRemoteModels && it.models == cached }
        assertEquals("deepseek", loaded.providerId)
        assertEquals("cachedModels 归一化 base 后可直接切换", cached, loaded.models)
    }

    @Test
    fun `fetchActiveModels persists cache and updates active list`() = runBlocking {
        val settings = LlmSettings(
            providerId = "openai",
            apiBase = "https://api.openai.com/v1",
            apiKey = "sk-openai",
            model = "gpt-5.4-mini"
        )
        host.currentLlmSettings = settings
        val remote = listOf(
            LlmModelInfo(id = "gpt-remote-1", name = "Remote One", contextWindow = 999_000),
            LlmModelInfo(id = "gpt-remote-2", name = "Remote Two", contextWindow = 128_000)
        )
        service.modelsResult = Result.success(remote)
        val controller = controller()
        controller.onActiveSettingsChanged(settings)
        controller.fetchActiveModels()
        val state = awaitActiveModels(controller) { !it.isFetching && it.models == remote }
        assertTrue(state.hasRemoteModels)
        assertEquals("sk-openai", service.fetchedSettings.single().apiKey)
        assertEquals("https://api.openai.com/v1", service.fetchedSettings.single().apiBase)
        assertEquals(remote, repo.cachedModels("openai", "https://api.openai.com/v1"))
    }

    @Test
    fun `fetchActiveModels reports missing key and failure without dropping current models`() = runBlocking {
        val noKey = LlmSettings(
            providerId = "deepseek",
            apiBase = "https://api.deepseek.com",
            apiKey = "",
            model = "deepseek-v4-flash"
        )
        host.currentLlmSettings = noKey
        val controller = controller()
        controller.onActiveSettingsChanged(noKey)
        controller.fetchActiveModels()
        val missingKey = awaitActiveModels(controller) { it.error == "请先填写 API Key" }
        assertTrue(missingKey.models.isNotEmpty())
        assertTrue(service.fetchedSettings.isEmpty())

        val withKey = noKey.copy(apiKey = "sk-bad")
        service.modelsResult = Result.failure(IllegalStateException("API 错误 401: bad key"))
        host.currentLlmSettings = withKey
        controller.onActiveSettingsChanged(withKey)
        controller.fetchActiveModels()
        val failed = awaitActiveModels(controller) { !it.isFetching && it.error != null }
        assertTrue(failed.error!!.contains("401"))
        assertTrue("失败后继续保留目录模型", failed.models.isNotEmpty())
        assertFalse(failed.hasRemoteModels)
    }

    @Test
    fun `edit session preloads cached models and edit fetch refreshes cache and active list`() = runBlocking {
        val cached = listOf(LlmModelInfo(id = "deepseek-cached", name = "Cached"))
        repo.saveCachedModels("deepseek", "https://api.deepseek.com", cached)
        val id = seedSingleProfile(
            LlmProfile(
                name = "A",
                providerId = "deepseek",
                apiKey = "sk-edit",
                apiBase = "https://api.deepseek.com",
                model = "deepseek-v4-flash"
            )
        )
        val controller = controller()
        controller.onActiveSettingsChanged(host.currentLlmSettings)
        controller.reloadActiveModels()
        awaitActiveModels(controller) { it.hasRemoteModels && it.models == cached }

        controller.editProfile(id)
        val editing = awaitState(controller) {
            it.editingProfileId == id && it.remoteModels == cached
        }
        assertEquals(cached, editing.remoteModels)

        val remote = listOf(LlmModelInfo(id = "deepseek-remote-new", name = "Remote New"))
        service.modelsResult = Result.success(remote)
        controller.fetchModels()
        val fetched = awaitState(controller) { !it.isFetchingModels && it.remoteModels == remote }
        assertEquals(remote, fetched.remoteModels)
        assertEquals(remote, repo.cachedModels("deepseek", "https://api.deepseek.com"))
        val active = awaitActiveModels(controller) { it.hasRemoteModels && it.models == remote }
        assertEquals(remote, active.models)
    }

    @Test
    fun `selectActiveModel persists model and metadata and updates runtime without touching key`() = runBlocking {
        val id = seedSingleProfile(
            LlmProfile(
                name = "A",
                providerId = "deepseek",
                apiKey = "sk-active-key",
                apiBase = "https://api.deepseek.com",
                model = "deepseek-v4-flash"
            )
        )
        val controller = controller()
        controller.onActiveSettingsChanged(host.currentLlmSettings)
        val target = LlmModelInfo(
            id = "deepseek-v4-pro",
            name = "DeepSeek V4 Pro",
            contextWindow = 1_048_576,
            maxOutputTokens = 65_536,
            reasoningSupported = true,
            reasoningToggle = true,
            efforts = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX)
        )
        controller.selectActiveModel(target)

        val stored = withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                var profile = repo.getProfile(id)
                while (profile?.model != "deepseek-v4-pro" || host.currentLlmSettings.model != "deepseek-v4-pro") {
                    delay(10)
                    profile = repo.getProfile(id)
                }
                profile!!
            }
        }
        assertEquals("deepseek-v4-pro", stored.model)
        assertEquals("sk-active-key", stored.apiKey)
        assertEquals("deepseek", stored.providerId)
        assertEquals("https://api.deepseek.com", stored.apiBase)
        assertEquals(1_048_576, stored.contextWindow)
        assertEquals(32_768, stored.maxOutputTokens)
        assertTrue(db.llmProfileDao().getById(id)!!.isActive)
        val runtime = host.updates.last()
        assertEquals("deepseek-v4-pro", runtime.model)
        assertEquals("sk-active-key", runtime.apiKey)
        assertEquals("deepseek-v4-pro", controller.state.value.draft.model)
    }

    @Test
    fun `new profile test connection keeps new-config session flag after converting to edit`() = runBlocking {
        val controller = controller(debounceMs = 5_000L, credentialDebounceMs = 20L)
        controller.startNewProfile()
        assertTrue(controller.state.value.startedAsNew)
        controller.selectProvider("zhipu-coding-plan")
        awaitState(controller) { it.draft.providerId == "zhipu-coding-plan" }
        controller.updateApiKey("zhipu-test-key")
        controller.testConnection()
        val tested = awaitState(controller) { !it.isTesting && it.testResult != null }
        assertEquals("ok", tested.testResult)
        assertTrue("新建配置测试连接后仍保持新建页展示口径", tested.startedAsNew)
        assertFalse(tested.isNewProfile)
        assertNotNull(tested.editingProfileId)
        assertEquals(1, repo.profileCount())
    }

    @Test
    fun `selecting provider fills preset endpoint model and clears old api key`() = runBlocking {
        val (_, bId) = seedProfiles()
        val controller = controller()
        controller.editProfile(bId)

        controller.selectProvider("opencode-go")
        val draft = controller.state.value.draft
        assertEquals("opencode-go", draft.providerId)
        assertEquals("https://opencode.ai/inference/go/openai/v1", draft.apiBase)
        assertEquals("glm-5.3", draft.model)
        assertEquals("切换服务商必须清空旧 Key，避免发往新主机", "", draft.apiKey)
        assertEquals(1_000_000, draft.contextWindow)
        // 切服务商清空旧服务商手动推理强度；glm-5.3 强制思考无关闭档位，档位回退默认
        assertEquals(ReasoningEffort.DEFAULT, draft.reasoningEffort)
        assertEquals(ReasoningEffort.DEFAULT, draft.explainReasoningEffort)
        assertEquals("", draft.reasoningEffortCustom)
        assertEquals("", draft.explainReasoningEffortCustom)
    }

    @Test
    fun `selecting model applies metadata and clamps output tokens`() = runBlocking {
        val (aId, _) = seedProfiles()
        val controller = controller()
        controller.editProfile(aId)

        controller.updateContextWindow(4096)
        controller.updateMaxOutputTokens(500_000)
        controller.updateReasoningEffort(ReasoningEffort.MEDIUM)
        controller.selectModel("deepseek-v4-flash")
        val draft = controller.state.value.draft
        assertEquals("deepseek-v4-flash", draft.model)
        assertEquals("模型元数据回填上下文窗口", 1_048_576, draft.contextWindow)
        assertEquals("输出上限被夹取到模型最大输出", 393_216, draft.maxOutputTokens)
        // deepseek-v4-flash 支持 low/high/max，不支持的 MEDIUM 回退默认
        assertEquals(ReasoningEffort.DEFAULT, draft.reasoningEffort)
    }

    @Test
    fun `manual fetch models stores remote list and auto-selects first model when blank`() = runBlocking {
        val (_, bId) = seedProfiles()
        service.modelsResult = Result.success(
            listOf(
                LlmModelInfo(
                    id = "remote-model-1",
                    name = "Remote One",
                    contextWindow = 200_000,
                    maxOutputTokens = 64_000,
                    reasoningSupported = true,
                    reasoningToggle = true
                ),
                LlmModelInfo(id = "remote-model-2", name = "Remote Two", contextWindow = 128_000)
            )
        )
        val controller = controller()
        controller.editProfile(bId)
        controller.updateApiKey("sk-remote-key")
        controller.updateApiBase("https://remote.example.com/v1")
        controller.updateModel("")
        controller.fetchModels()
        val state = awaitState(controller) { it.remoteModels.isNotEmpty() && !it.isFetchingModels }

        assertEquals(2, state.remoteModels.size)
        assertNull(state.modelsError)
        assertEquals("模型为空时自动选中首个模型", "remote-model-1", state.draft.model)
        assertEquals(200_000, state.draft.contextWindow)
        assertEquals("remote-model-1", state.draft.model)
        assertEquals("sk-remote-key", service.fetchedSettings.single().apiKey)
        assertEquals("https://remote.example.com/v1", service.fetchedSettings.single().apiBase)
    }

    @Test
    fun `fetch models failure exposes modelsError`() = runBlocking {
        val (_, bId) = seedProfiles()
        service.modelsResult = Result.failure(IllegalStateException("API 错误 401: bad key"))
        val controller = controller()
        controller.editProfile(bId)
        controller.fetchModels()
        val state = awaitState(controller) { !it.isFetchingModels && it.modelsError != null }

        assertTrue(state.modelsError!!.contains("401"))
        assertTrue(state.remoteModels.isEmpty())
        assertTrue(state.isEditing)
    }

    @Test
    fun `typing api key triggers debounced auto fetch models once`() = runBlocking {
        val (_, bId) = seedProfiles()
        service.modelsResult = Result.success(listOf(LlmModelInfo(id = "auto-model", name = "Auto")))
        val controller = controller(debounceMs = 20L)
        controller.editProfile(bId)
        controller.updateApiBase("https://auto.example.com/v1")
        controller.updateApiKey("sk-auto-fetch-key")
        val state = awaitState(controller) { it.remoteModels.isNotEmpty() && !it.isFetchingModels }

        assertEquals("auto-model", state.remoteModels.single().id)
        assertEquals(1, service.fetchedSettings.size)
        // 同签名再次触发不应重复请求
        controller.updateApiKey("sk-auto-fetch-key")
        delay(120)
        assertEquals(1, service.fetchedSettings.size)
    }

    @Test
    fun `new profile save persists all draft fields and activates first profile`() = runBlocking {
        val controller = controller()
        controller.startNewProfile()
        assertTrue(controller.state.value.isNewProfile)

        controller.selectProvider("zhipu-coding-plan")
        controller.updateName("智谱订阅")
        controller.updateApiKey("zhipu-key")
        controller.updateReasoningEffort(ReasoningEffort.LOW)
        controller.updateExplainReasoningEffort(ReasoningEffort.HIGH)
        controller.updateAutoTranslateNext(true)
        controller.updateTemperature(0.4f)
        controller.updateTopP(0.8f)
        controller.updateContextWindow(512_000)
        controller.save()
        val saved = awaitState(controller) { !it.isSaving && !it.isEditing }

        assertEquals("智谱 Coding Plan", saved.draft.name)
        assertEquals("zhipu-key", saved.draft.apiKey)
        val stored = repo.profiles.first().single()
        assertEquals("智谱 Coding Plan", stored.name)
        assertEquals("zhipu-coding-plan", stored.providerId)
        assertEquals("https://open.bigmodel.cn/api/coding/paas/v4", stored.apiBase)
        assertEquals("glm-5.3", stored.model)
        assertEquals("zhipu-key", stored.apiKey)
        assertEquals(512_000, stored.contextWindow)
        assertEquals(ReasoningEffort.LOW, stored.reasoningEffort)
        assertEquals(ReasoningEffort.HIGH, stored.explainReasoningEffort)
        assertTrue(stored.autoTranslateNext)
        assertEquals(0.4f, stored.temperature, 0.0001f)
        assertEquals(0.8f, stored.topP, 0.0001f)
        assertTrue("首个配置自动激活", db.llmProfileDao().getById(stored.id)!!.isActive)
        assertEquals("zhipu-key", host.currentLlmSettings.apiKey)
        assertEquals("zhipu-coding-plan", host.currentLlmSettings.providerId)
    }

    /** 可阻塞 getApiKey 的凭据 DAO，用于验证异步读取期间的用户输入/会话切换防护。 */
    private class GatedCredentialDao(
        private val delegate: LlmCredentialDao
    ) : LlmCredentialDao {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        override suspend fun getApiKey(providerId: String, apiBase: String): String? {
            started.complete(Unit)
            release.await()
            return delegate.getApiKey(providerId, apiBase)
        }

        override suspend fun upsert(credential: LlmCredentialEntity) = delegate.upsert(credential)
        override suspend fun delete(providerId: String, apiBase: String) = delegate.delete(providerId, apiBase)
        override suspend fun getAll(): List<LlmCredentialEntity> = delegate.getAll()
        override fun observeAll(): Flow<List<LlmCredentialEntity>> = delegate.observeAll()
        override suspend fun clear() = delegate.clear()
    }

    private class TestHost : LlmEditHost {
        override var currentProfiles: List<LlmProfile> = emptyList()
        override var currentActiveProfileId: Long? = null
        override var currentLlmSettings: LlmSettings = LlmSettings()
        val updates = mutableListOf<LlmSettings>()
        override fun onActiveLlmSettingsUpdated(newSettings: LlmSettings) {
            updates += newSettings
            currentLlmSettings = newSettings
        }
    }

    private class TestTranslationService : TranslationService {
        var result: Result<String> = Result.success("ok")
        var modelsResult: Result<List<LlmModelInfo>> = Result.success(emptyList())
        var gate: CompletableDeferred<Unit>? = null
        val testedSettings = mutableListOf<LlmSettings>()
        val fetchedSettings = mutableListOf<LlmSettings>()
        override fun translateStream(
            settings: LlmSettings,
            chapterTitle: String,
            chapterContent: String,
            sourceLanguage: String
        ): Flow<TranslationEvent> = flow { }

        override suspend fun testConnection(settings: LlmSettings): Result<String> {
            testedSettings += settings
            gate?.await()
            return result
        }

        override suspend fun fetchModels(settings: LlmSettings): Result<List<LlmModelInfo>> {
            fetchedSettings += settings
            return modelsResult
        }
    }
}
