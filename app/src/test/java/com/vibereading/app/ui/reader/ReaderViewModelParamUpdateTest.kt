package com.vibereading.app.ui.reader

import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.vibereading.app.FakeTranslationService
import com.vibereading.app.VibeReadingApp
import com.vibereading.app.data.repository.BookRepository
import com.vibereading.app.data.repository.ChapterRepository
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.data.repository.SettingsRepository
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.inMemoryPreferenceStore
import com.vibereading.app.newInMemoryDb
import com.vibereading.app.seedBookAndChapters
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 阅读器翻译参数即时落库回归：串行 + 仅写变化字段，
 * 快速调整参数或切换活跃配置后都不得用旧快照覆盖 profile 的 API Key/服务商/模型。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ReaderViewModelParamUpdateTest {

    @Test
    fun `rapid parameter updates serialize and preserve api keys across active profile switch`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val app = ApplicationProvider.getApplicationContext<VibeReadingApp>()
        val db = newInMemoryDb()
        val settingsRepo = SettingsRepository(app, inMemoryPreferenceStore())
        val profileRepo = LlmProfileRepository(db.llmProfileDao(), db.llmCredentialDao(), db.llmModelDao())
        val aId = profileRepo.addProfile(
            LlmProfile(
                name = "A",
                providerId = "deepseek",
                apiKey = "sk-a-key",
                apiBase = "https://api.deepseek.com",
                model = "deepseek-v4-flash",
                contextWindow = 128_000,
                chapterMaxChars = 60_000,
                maxOutputTokens = 32_768,
                reasoningEffort = ReasoningEffort.OFF,
                explainReasoningEffort = ReasoningEffort.OFF,
                autoTranslateNext = false,
                temperature = 0.6f,
                topP = 1f
            )
        )
        profileRepo.setActive(aId)
        val bId = profileRepo.addProfile(
            LlmProfile(
                name = "B",
                providerId = "opencode-go",
                apiKey = "sk-b-key",
                apiBase = "https://opencode.ai/inference/go/openai/v1",
                model = "glm-5.3",
                contextWindow = 1_000_000,
                chapterMaxChars = 60_000,
                maxOutputTokens = 32_768,
                reasoningEffort = ReasoningEffort.DEFAULT,
                explainReasoningEffort = ReasoningEffort.DEFAULT,
                autoTranslateNext = false,
                temperature = 0.6f,
                topP = 1f
            )
        )
        seedBookAndChapters(db, bookId = 1L, chapterCount = 1, chapterContent = { "正文" })
        var vm: ReaderViewModel? = null
        try {
            val reader = ReaderViewModel(
                bookId = 1L,
                bookRepo = BookRepository(db.bookDao()),
                chapterRepo = ChapterRepository(db.chapterDao()),
                settingsRepo = settingsRepo,
                llmProfileRepo = profileRepo,
                translationService = FakeTranslationService(),
                appContext = app
            )
            vm = reader
            withContext(Dispatchers.Default) {
                withTimeout(5_000) {
                    reader.uiState.first { it.restoreReady }
                }
            }
            reader.onFirstContentReady()
            withContext(Dispatchers.Default) {
                withTimeout(5_000) {
                    reader.uiState.first {
                        it.activeProfileId == aId && it.llmSettings.apiKey == "sk-a-key"
                    }
                }
            }

            reader.updateLlmContextWindow(512_000)
            reader.updateLlmChapterMaxChars(12_345)
            reader.updateLlmMaxOutputTokens(2048)
            reader.updateLlmTemperature(0.33f)
            reader.updateLlmTopP(0.55f)
            reader.updateLlmReasoningEffort(ReasoningEffort.HIGH)
            reader.updateLlmExplainReasoningEffort(ReasoningEffort.LOW)
            reader.updateLlmAutoTranslateNext(true)

            val savedA = withContext(Dispatchers.Default) {
                withTimeout(5_000) {
                    var profile = profileRepo.getProfile(aId)
                    while (profile == null ||
                        profile.contextWindow != 512_000 ||
                        profile.chapterMaxChars != 12_345 ||
                        profile.maxOutputTokens != 2048 ||
                        profile.temperature != 0.33f ||
                        profile.topP != 0.55f ||
                        profile.reasoningEffort != ReasoningEffort.HIGH ||
                        profile.explainReasoningEffort != ReasoningEffort.LOW ||
                        !profile.autoTranslateNext
                    ) {
                        delay(10)
                        profile = profileRepo.getProfile(aId)
                    }
                    profile!!
                }
            }
            assertEquals("串行保存不得覆盖活跃配置 API Key", "sk-a-key", savedA.apiKey)
            assertEquals("deepseek", savedA.providerId)
            assertEquals("deepseek-v4-flash", savedA.model)

            // 切到 B 后立即调参数：只更新本次变化字段，绝不把 A 的 Key/模型写进 B
            reader.switchProfile(bId)
            withContext(Dispatchers.Default) {
                withTimeout(5_000) {
                    reader.uiState.first {
                        it.activeProfileId == bId && it.llmSettings.providerId == "opencode-go"
                    }
                }
            }
            reader.updateLlmTemperature(0.7f)
            val savedB = withContext(Dispatchers.Default) {
                withTimeout(5_000) {
                    var profile = profileRepo.getProfile(bId)
                    while (profile == null || profile.temperature != 0.7f) {
                        delay(10)
                        profile = profileRepo.getProfile(bId)
                    }
                    profile!!
                }
            }
            assertEquals("切换活跃配置后调参数不得覆盖新配置 Key", "sk-b-key", savedB.apiKey)
            assertEquals("opencode-go", savedB.providerId)
            assertEquals("glm-5.3", savedB.model)
            assertEquals(1_000_000, savedB.contextWindow)
            assertEquals(0.7f, savedB.temperature, 0.0001f)

            // 关闭全部浮层 / 再次切换翻译面板关闭时也要丢弃未保存的编辑会话
            reader.addProfileInSheet()
            assertTrue("新建配置应进入编辑态", reader.llmEditState.value.isNewProfile)
            reader.dismissAllOverlays()
            assertFalse("dismissAllOverlays 关闭翻译面板需清理编辑态", reader.llmEditState.value.isEditing)

            reader.toggleLlmSettings()
            reader.addProfileInSheet()
            assertTrue(reader.llmEditState.value.isEditing)
            reader.toggleLlmSettings()
            assertFalse("再次点击翻译入口关闭面板需清理编辑态", reader.llmEditState.value.isEditing)
        } finally {
            teardownRoomAndMain(db, vm?.viewModelScope)
        }
    }
}
