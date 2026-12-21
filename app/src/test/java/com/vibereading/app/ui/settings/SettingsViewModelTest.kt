package com.vibereading.app.ui.settings

import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.vibereading.app.FakeTranslationService
import com.vibereading.app.VibeReadingApp
import com.vibereading.app.data.local.AppDatabase
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.data.repository.SettingsRepository
import com.vibereading.app.domain.model.LlmModelInfo
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.inMemoryPreferenceStore
import com.vibereading.app.newInMemoryDb
import com.vibereading.app.teardownRoomAndMain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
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
import kotlin.math.abs

/** SettingsViewModel 单测：LLM 配置保存校验、服务商/模型预设与翻译参数串行落库。 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SettingsViewModelTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: LlmProfileRepository
    private lateinit var settings: SettingsRepository
    private var vm: SettingsViewModel? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val app = ApplicationProvider.getApplicationContext<VibeReadingApp>()
        db = newInMemoryDb()
        repo = LlmProfileRepository(db.llmProfileDao(), db.llmCredentialDao(), db.llmModelDao())
        settings = SettingsRepository(app, inMemoryPreferenceStore())
    }

    @After
    fun tearDown() {
        teardownRoomAndMain(db, vm?.viewModelScope)
    }

    private fun newVm(): SettingsViewModel {
        val app = ApplicationProvider.getApplicationContext<VibeReadingApp>()
        return SettingsViewModel(settings, repo, FakeTranslationService(), app).also { vm = it }
    }

    private suspend fun <T> awaitReal(block: suspend () -> T): T =
        withContext(Dispatchers.Default) { withTimeout(5_000) { block() } }

    @Test
    fun `saveProfile rejects invalid api base without persisting`() = runTest {
        val id = repo.addProfile(LlmProfile(name = "A", apiBase = "https://a.example.com"))
        repo.setActive(id)
        val viewModel = newVm()
        awaitReal { viewModel.uiState.first { it.activeProfileId == id && it.profiles.any { p -> p.id == id } } }

        viewModel.editProfile(id)
        viewModel.updateEditApiBase("not-a-url")
        viewModel.saveProfile()
        val failed = awaitReal { viewModel.uiState.first { !it.llmEdit.isSaving && it.llmEdit.saveError != null } }

        assertEquals("API Base 需为 http(s) 地址", failed.llmEdit.saveError)
        assertNull(failed.llmEdit.testResult)
        assertEquals("https://a.example.com", repo.getProfile(id)!!.apiBase)
        assertTrue(failed.llmEdit.isEditing)
    }

    @Test
    fun `rapid translation parameter updates serialize without overwriting each other`() = runTest {
        val id = repo.addProfile(LlmProfile(name = "A"))
        repo.setActive(id)
        val viewModel = newVm()
        awaitReal { viewModel.uiState.first { it.activeProfileId == id && it.profiles.any { p -> p.id == id } } }

        // 连续快速调整多项参数：每项都应在锁内基于最新档案整行写回，不能互相覆盖旧快照
        viewModel.updateContextWindow(512000)
        viewModel.updateChapterMaxChars(12345)
        viewModel.updateMaxOutputTokens(2048)
        viewModel.updateTemperature(0.33f)
        viewModel.updateTopP(0.55f)
        viewModel.updateReasoningEffort(ReasoningEffort.HIGH)
        viewModel.updateExplainReasoningEffort(ReasoningEffort.LOW)
        viewModel.updateAutoTranslateNext(true)

        val stored = awaitReal {
            var latest: LlmProfile? = repo.getProfile(id)
            while (latest == null ||
                latest.contextWindow != 512000 ||
                latest.chapterMaxChars != 12345 ||
                latest.maxOutputTokens != 2048 ||
                abs(latest.temperature - 0.33f) > 0.0001f ||
                abs(latest.topP - 0.55f) > 0.0001f ||
                latest.reasoningEffort != ReasoningEffort.HIGH ||
                latest.explainReasoningEffort != ReasoningEffort.LOW ||
                !latest.autoTranslateNext
            ) {
                delay(20)
                latest = repo.getProfile(id)
            }
            latest!!
        }
        assertEquals(512000, stored.contextWindow)
        assertEquals(12345, stored.chapterMaxChars)
        assertEquals(2048, stored.maxOutputTokens)
        assertEquals(0.33f, stored.temperature, 0.0001f)
        assertEquals(0.55f, stored.topP, 0.0001f)
        assertEquals(ReasoningEffort.HIGH, stored.reasoningEffort)
        assertEquals(ReasoningEffort.LOW, stored.explainReasoningEffort)
        assertTrue(stored.autoTranslateNext)

        val state = awaitReal {
            viewModel.uiState.first {
                it.llmSettings.contextWindow == 512000 &&
                    it.llmSettings.chapterMaxChars == 12345 &&
                    it.llmSettings.maxOutputTokens == 2048 &&
                    abs(it.llmSettings.temperature - 0.33f) <= 0.0001f &&
                    abs(it.llmSettings.topP - 0.55f) <= 0.0001f &&
                    it.llmSettings.reasoningEffort == ReasoningEffort.HIGH &&
                    it.llmSettings.explainReasoningEffort == ReasoningEffort.LOW &&
                    it.llmSettings.autoTranslateNext
            }.llmSettings
        }
        assertEquals(512000, state.contextWindow)
        assertEquals(12345, state.chapterMaxChars)
        assertEquals(2048, state.maxOutputTokens)
        assertEquals(0.33f, state.temperature, 0.0001f)
        assertEquals(0.55f, state.topP, 0.0001f)
        assertEquals(ReasoningEffort.HIGH, state.reasoningEffort)
        assertEquals(ReasoningEffort.LOW, state.explainReasoningEffort)
        assertTrue(state.autoTranslateNext)
    }

    @Test
    fun `addProfile starts new draft with DeepSeek defaults and saves active profile`() = runTest {
        val viewModel = newVm()
        viewModel.addProfile()
        val draft = viewModel.uiState.value.llmEdit.draft
        assertTrue(viewModel.uiState.value.llmEdit.isNewProfile)
        assertEquals("deepseek", draft.providerId)
        assertEquals("https://api.deepseek.com", draft.apiBase)
        assertEquals("deepseek-v4-flash", draft.model)
        assertEquals(1_048_576, draft.contextWindow)

        viewModel.updateEditName("我的配置")
        viewModel.updateEditApiKey("sk-new-key")
        viewModel.saveProfile()
        val saved = awaitReal {
            viewModel.uiState.first {
                !it.llmEdit.isSaving && !it.llmEdit.isEditing &&
                    it.profiles.size == 1 && it.activeProfileId == it.profiles.first().id
            }
        }

        val stored = repo.profiles.first().single()
        assertEquals("DeepSeek", stored.name)
        assertEquals("deepseek", stored.providerId)
        assertEquals("sk-new-key", stored.apiKey)
        assertEquals("deepseek-v4-flash", stored.model)
        assertTrue(db.llmProfileDao().getById(stored.id)!!.isActive)
        assertEquals(stored.id, saved.activeProfileId)
        assertEquals("sk-new-key", saved.llmSettings.apiKey)
        assertEquals("sk-new-key", repo.savedApiKey("deepseek", "https://api.deepseek.com"))
    }

    @Test
    fun `selectEditProvider clears old key and fills subscription preset`() = runTest {
        val id = repo.addProfile(
            LlmProfile(name = "A", providerId = "deepseek", apiKey = "old-key", model = "deepseek-v4-flash")
        )
        repo.setActive(id)
        val viewModel = newVm()
        awaitReal { viewModel.uiState.first { it.profiles.any { p -> p.id == id } } }

        viewModel.editProfile(id)
        viewModel.selectEditProvider("qwen-coding-plan")
        val draft = viewModel.uiState.value.llmEdit.draft
        assertEquals("qwen-coding-plan", draft.providerId)
        assertEquals("https://coding.dashscope.aliyuncs.com/v1", draft.apiBase)
        assertEquals("qwen3.7-plus", draft.model)
        assertEquals("", draft.apiKey)
        assertEquals(1_000_000, draft.contextWindow)
        assertFalse(viewModel.uiState.value.llmEdit.isNewProfile)
    }

    @Test
    fun `selectEditProvider restores remembered key for target provider and model switches keep it`() = runTest {
        val id = repo.addProfile(
            LlmProfile(
                name = "A",
                providerId = "deepseek",
                apiKey = "old-key",
                apiBase = "https://api.deepseek.com",
                model = "deepseek-v4-flash"
            )
        )
        repo.setActive(id)
        repo.rememberApiKey("qwen-coding-plan", "https://coding.dashscope.aliyuncs.com/v1", "qwen-remembered")
        val viewModel = newVm()
        awaitReal { viewModel.uiState.first { it.profiles.any { p -> p.id == id } && it.activeProfileId == id } }

        viewModel.editProfile(id)
        viewModel.selectEditProvider("qwen-coding-plan")
        val restored = awaitReal {
            viewModel.uiState.first {
                it.llmEdit.draft.providerId == "qwen-coding-plan" &&
                    it.llmEdit.draft.apiKey == "qwen-remembered"
            }
        }
        assertEquals("qwen-remembered", restored.llmEdit.draft.apiKey)
        assertEquals("https://coding.dashscope.aliyuncs.com/v1", restored.llmEdit.draft.apiBase)
        assertEquals("qwen3.7-plus", restored.llmEdit.draft.model)

        viewModel.selectEditModel("qwen3.7-plus")
        assertEquals("qwen-remembered", viewModel.uiState.value.llmEdit.draft.apiKey)
        viewModel.updateEditModel("qwen3.7-plus")
        assertEquals("qwen-remembered", viewModel.uiState.value.llmEdit.draft.apiKey)
    }

    @Test
    fun `active model quick switch uses cached provider models and persists without editing profile`() = runTest {
        val id = repo.addProfile(
            LlmProfile(
                name = "A",
                providerId = "deepseek",
                apiKey = "sk-keep",
                apiBase = "https://api.deepseek.com",
                model = "deepseek-v4-flash",
                contextWindow = 128_000,
                maxOutputTokens = 32_768
            )
        )
        repo.setActive(id)
        repo.saveCachedModels(
            "deepseek",
            "https://api.deepseek.com",
            listOf(
                LlmModelInfo(id = "deepseek-v4-flash", name = "DeepSeek V4 Flash"),
                LlmModelInfo(
                    id = "deepseek-v4-pro",
                    name = "DeepSeek V4 Pro",
                    contextWindow = 1_048_576,
                    maxOutputTokens = 65_536,
                    reasoningSupported = true,
                    reasoningToggle = true,
                    efforts = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX)
                )
            )
        )
        val viewModel = newVm()
        val loaded = awaitReal {
            viewModel.uiState.first {
                it.activeProfileId == id && it.llmModels.hasRemoteModels &&
                    it.llmModels.models.size == 2
            }
        }
        assertFalse("读取缓存模型不应进入配置编辑态", loaded.llmEdit.isEditing)

        val target = loaded.llmModels.models.first { it.id == "deepseek-v4-pro" }
        viewModel.selectActiveModel(target)
        val switched = awaitReal {
            viewModel.uiState.first {
                it.llmSettings.model == "deepseek-v4-pro" &&
                    it.profiles.any { p -> p.id == id && p.model == "deepseek-v4-pro" }
            }
        }
        assertEquals("deepseek-v4-pro", switched.llmSettings.model)
        assertEquals("sk-keep", switched.llmSettings.apiKey)
        assertEquals(1_048_576, switched.llmSettings.contextWindow)
        assertFalse("快捷切换模型不需要打开编辑页", switched.llmEdit.isEditing)

        val stored = repo.getProfile(id)!!
        assertEquals("deepseek-v4-pro", stored.model)
        assertEquals("sk-keep", stored.apiKey)
        assertEquals("deepseek", stored.providerId)
        assertEquals(1_048_576, stored.contextWindow)
    }
}
