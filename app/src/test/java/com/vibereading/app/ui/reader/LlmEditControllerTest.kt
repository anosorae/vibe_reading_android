package com.vibereading.app.ui.reader

import com.vibereading.app.data.local.AppDatabase
import com.vibereading.app.data.remote.TranslationEvent
import com.vibereading.app.data.remote.TranslationService
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.toLlmSettings
import com.vibereading.app.newInMemoryDb
import com.vibereading.app.teardownRoomAndMain
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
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
 * LlmEditController 单测：用真实 Room 内存库验证编辑会话的隔离性——
 * 编辑非活跃档案不得污染活跃运行时与自身翻译参数，保存/测试的 busy 互斥与错误分离。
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

    private fun controller() = LlmEditController(scope, repo, service, host)

    private suspend fun awaitState(
        controller: LlmEditController,
        predicate: (LlmEditState) -> Boolean
    ): LlmEditState = withContext(Dispatchers.Default) {
        withTimeout(5_000) { controller.state.first(predicate) }
    }

    private fun profileA() = LlmProfile(
        name = "活跃A",
        apiKey = "key-a",
        apiBase = "https://a.example.com",
        model = "model-a",
        chapterMaxChars = 11111,
        maxOutputTokens = 1234,
        enableThinking = true,
        enableExplainThinking = true,
        autoTranslateNext = false,
        temperature = 0.9f,
        topP = 0.7f
    )

    private fun profileB() = LlmProfile(
        name = "备用B",
        apiKey = "key-b",
        apiBase = "https://b.example.com",
        model = "model-b",
        chapterMaxChars = 22222,
        maxOutputTokens = 4321,
        enableThinking = false,
        enableExplainThinking = true,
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
        controller.updateApiKey("  key-b-new  ")
        controller.updateApiBase(" https://new.example.com  ")
        controller.updateModel(" model-b-new ")
        controller.save()
        val saved = awaitState(controller) { !it.isSaving && it.editingProfileId == null }

        assertTrue("编辑非活跃档案保存不应更新活跃运行时", host.updates.isEmpty())
        assertEquals(activeBefore, host.currentLlmSettings)
        val stored = repo.getProfile(bId)!!
        assertEquals("备用B", stored.name)
        assertEquals("key-b-new", stored.apiKey)
        assertEquals("https://new.example.com", stored.apiBase)
        assertEquals("model-b-new", stored.model)
        // 非活跃档案自身参数必须保留，不能被活跃档案的温度/TopP/字符上限污染
        assertEquals(profileB().chapterMaxChars, stored.chapterMaxChars)
        assertEquals(profileB().maxOutputTokens, stored.maxOutputTokens)
        assertEquals(profileB().temperature, stored.temperature, 0.0001f)
        assertEquals(profileB().topP, stored.topP, 0.0001f)
        assertEquals(profileB().enableThinking, stored.enableThinking)
        assertEquals(profileB().enableExplainThinking, stored.enableExplainThinking)
        assertEquals(profileB().autoTranslateNext, stored.autoTranslateNext)
        assertFalse(db.llmProfileDao().getById(bId)!!.isActive)
        assertEquals(aId, repo.activeProfile.first()?.id)
        // 草稿回填当前活跃配置，不残留非活跃档案输入
        assertEquals(host.currentLlmSettings.apiKey, saved.editApiKey)
        assertEquals(host.currentLlmSettings.apiBase, saved.editApiBase)
        assertEquals(host.currentLlmSettings.model, saved.editModel)
    }

    @Test
    fun `saving edited active profile updates runtime with its own params`() = runBlocking {
        val (aId, _) = seedProfiles()
        val controller = controller()

        controller.editProfile(aId)
        controller.updateApiKey("key-a-new")
        controller.updateApiBase("https://a2.example.com")
        controller.updateModel("model-a-new")
        controller.save()
        val saved = awaitState(controller) { !it.isSaving && it.editingProfileId == null }

        val updated = host.updates.single()
        assertEquals("key-a-new", updated.apiKey)
        assertEquals("https://a2.example.com", updated.apiBase)
        assertEquals("model-a-new", updated.model)
        assertEquals(profileA().chapterMaxChars, updated.chapterMaxChars)
        assertEquals(profileA().maxOutputTokens, updated.maxOutputTokens)
        assertEquals(profileA().temperature, updated.temperature, 0.0001f)
        assertEquals(profileA().topP, updated.topP, 0.0001f)
        assertEquals(profileA().enableThinking, updated.enableThinking)
        assertEquals("model-a-new", saved.editModel)
        val stored = repo.getProfile(aId)!!
        assertEquals("model-a-new", stored.model)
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
        assertTrue("测试非活跃档案不应更新活跃运行时", host.updates.isEmpty())

        val sent = service.testedSettings.single()
        assertEquals("test-key", sent.apiKey)
        assertEquals("https://test.example.com", sent.apiBase)
        assertEquals("test-model", sent.model)
        assertEquals(profileB().chapterMaxChars, sent.chapterMaxChars)
        assertEquals(profileB().temperature, sent.temperature, 0.0001f)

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
        var gate: CompletableDeferred<Unit>? = null
        val testedSettings = mutableListOf<LlmSettings>()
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
    }
}
