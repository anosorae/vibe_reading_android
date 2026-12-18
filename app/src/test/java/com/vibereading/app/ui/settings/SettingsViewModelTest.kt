package com.vibereading.app.ui.settings

import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.vibereading.app.FakeTranslationService
import com.vibereading.app.VibeReadingApp
import com.vibereading.app.data.local.AppDatabase
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.data.repository.SettingsRepository
import com.vibereading.app.domain.model.LlmProfile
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.abs

/** SettingsViewModel 单测：LLM 配置保存校验与翻译参数串行落库。 */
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
        repo = LlmProfileRepository(db.llmProfileDao())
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
        val failed = awaitReal { viewModel.uiState.first { !it.isSaving && it.saveError != null } }

        assertEquals("API Base 需为 http(s) 地址", failed.saveError)
        assertNull(failed.testResult)
        assertEquals("https://a.example.com", repo.getProfile(id)!!.apiBase)
        assertTrue(failed.showApiKey.not())
    }

    @Test
    fun `rapid translation parameter updates serialize without overwriting each other`() = runTest {
        val id = repo.addProfile(LlmProfile(name = "A"))
        repo.setActive(id)
        val viewModel = newVm()
        awaitReal { viewModel.uiState.first { it.activeProfileId == id && it.profiles.any { p -> p.id == id } } }

        // 连续快速调整多项参数：每项都应在锁内基于最新档案整行写回，不能互相覆盖旧快照
        viewModel.updateChapterMaxChars(12345)
        viewModel.updateMaxOutputTokens(2048)
        viewModel.updateTemperature(0.33f)
        viewModel.updateTopP(0.55f)
        viewModel.updateThinking(true)

        val stored = awaitReal {
            var latest: LlmProfile? = repo.getProfile(id)
            while (latest == null ||
                latest.chapterMaxChars != 12345 ||
                latest.maxOutputTokens != 2048 ||
                abs(latest.temperature - 0.33f) > 0.0001f ||
                abs(latest.topP - 0.55f) > 0.0001f ||
                !latest.enableThinking
            ) {
                delay(20)
                latest = repo.getProfile(id)
            }
            latest!!
        }
        assertEquals(12345, stored.chapterMaxChars)
        assertEquals(2048, stored.maxOutputTokens)
        assertEquals(0.33f, stored.temperature, 0.0001f)
        assertEquals(0.55f, stored.topP, 0.0001f)
        assertTrue(stored.enableThinking)

        val state = awaitReal {
            viewModel.uiState.first {
                it.llmSettings.chapterMaxChars == 12345 &&
                    it.llmSettings.maxOutputTokens == 2048 &&
                    abs(it.llmSettings.temperature - 0.33f) <= 0.0001f &&
                    abs(it.llmSettings.topP - 0.55f) <= 0.0001f &&
                    it.llmSettings.enableThinking
            }.llmSettings
        }
        assertEquals(12345, state.chapterMaxChars)
        assertEquals(2048, state.maxOutputTokens)
        assertEquals(0.33f, state.temperature, 0.0001f)
        assertEquals(0.55f, state.topP, 0.0001f)
        assertTrue(state.enableThinking)
    }
}
