package com.vibereading.app.ui.reader

import com.vibereading.app.data.local.AppDatabase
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
        repo = LlmProfileRepository(db.llmProfileDao())
        scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        host = TestHost()
        service = TestTranslationService()
    }

    @After
    fun tearDown() {
        teardownRoomAndMain(db, scope)
    }

    private fun controller(debounceMs: Long = 700L) =
        LlmEditController(scope, repo, service, host, debounceMs)

    private suspend fun awaitState(
        controller: LlmEditController,
        predicate: (LlmEditState) -> Boolean
    ): LlmEditState = withContext(Dispatchers.Default) {
        withTimeout(5_000) { controller.state.first(predicate) }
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
        controller.updateReasoningEffort(ReasoningEffort.MAX)
        controller.updateExplainReasoningEffort(ReasoningEffort.LOW)
        controller.save()
        val saved = awaitState(controller) { !it.isSaving && !it.isEditing }

        assertTrue("编辑非活跃档案保存不应更新活跃运行时", host.updates.isEmpty())
        assertEquals(activeBefore, host.currentLlmSettings)
        val stored = repo.getProfile(bId)!!
        assertEquals("备用B2", stored.name)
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
        assertEquals(ReasoningEffort.MAX, stored.reasoningEffort)
        assertEquals(ReasoningEffort.LOW, stored.explainReasoningEffort)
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
        assertEquals(profileA().reasoningEffort, updated.reasoningEffort)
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
        // glm-5.3 不支持关闭推理，原 OFF 档位被校准为默认；HIGH 仍在可选档位内
        assertEquals(ReasoningEffort.DEFAULT, draft.reasoningEffort)
        assertEquals(ReasoningEffort.HIGH, draft.explainReasoningEffort)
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

        assertEquals("智谱订阅", saved.draft.name)
        assertEquals("zhipu-key", saved.draft.apiKey)
        val stored = repo.profiles.first().single()
        assertEquals("智谱订阅", stored.name)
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
