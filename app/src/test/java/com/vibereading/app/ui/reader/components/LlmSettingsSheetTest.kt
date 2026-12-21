package com.vibereading.app.ui.reader.components

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performScrollTo
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.LlmProfileDraft
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.domain.model.toLlmSettings
import com.vibereading.app.ui.components.LlmEditorActions
import com.vibereading.app.ui.reader.LlmEditState
import com.vibereading.app.ui.theme.LocalIsDarkTheme
import com.vibereading.app.ui.theme.ReaderSheetTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LlmSettingsSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private fun profile() = LlmProfile(
        id = 1L,
        name = "DeepSeek 默认",
        providerId = "deepseek",
        apiKey = "sk-test",
        apiBase = "https://api.deepseek.com",
        model = "deepseek-v4-flash"
    )

    private fun sheetState(edit: LlmEditState = LlmEditState()): LlmSettingsSheetUiState {
        val p = profile()
        return LlmSettingsSheetUiState(
            llmSettings = p.toLlmSettings(),
            profiles = listOf(p),
            activeProfileId = p.id,
            edit = edit
        )
    }

    @Test
    fun `reader sheet theme provides matching local dark state`() {
        compose.setContent {
            ReaderSheetTheme(isDark = true) {
                Text(if (LocalIsDarkTheme.current) "sheet-dark" else "sheet-light")
            }
        }
        compose.onNodeWithText("sheet-dark").assertIsDisplayed()
    }

    @Test
    fun `non editing sheet shows profile behavior and expandable translation params`() {
        val actions = RecordingSheetActions()
        compose.setContent {
            ReaderSheetTheme(isDark = false) {
                LlmSettingsSheet(
                    state = sheetState(),
                    actions = actions,
                    isDark = false
                )
            }
        }

        compose.onNodeWithText("翻译设置").assertIsDisplayed()
        compose.onNodeWithText("添加").assertIsDisplayed()
        compose.onNodeWithText("配置档案").assertIsDisplayed()
        compose.onNodeWithText("DeepSeek 默认").assertIsDisplayed()
        compose.onNodeWithText("DeepSeek · deepseek-v4-flash").assertIsDisplayed()
        compose.onNodeWithText("翻译行为").assertIsDisplayed()
        compose.onNodeWithText("翻译推理强度").assertIsDisplayed()
        compose.onNodeWithText("解释推理强度").assertIsDisplayed()
        compose.onNodeWithText("提前翻译下一章").assertIsDisplayed()
        compose.onNodeWithText("翻译参数").assertIsDisplayed()

        compose.onNodeWithText("添加").performClick()
        assertEquals(1, actions.addCount)

        compose.onNodeWithText("提前翻译下一章").performClick()
        assertEquals(listOf(true), actions.autoTranslateNextValues)

        compose.onNodeWithText("翻译参数").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("上下文窗口").assertExists()
        compose.onNodeWithText("采样温度").assertExists()

        compose.onNodeWithContentDescription("编辑").performClick()
        assertEquals(listOf(1L), actions.editedIds)
    }

    @Test
    fun `non editing sheet reasoning choice expands and updates active effort`() {
        val actions = RecordingSheetActions()
        compose.setContent {
            ReaderSheetTheme(isDark = true) {
                LlmSettingsSheet(
                    state = sheetState().copy(
                        llmSettings = profile().toLlmSettings().copy(
                            reasoningEffort = ReasoningEffort.HIGH,
                            explainReasoningEffort = ReasoningEffort.DEFAULT
                        )
                    ),
                    actions = actions,
                    isDark = true
                )
            }
        }

        compose.onNodeWithText("翻译推理强度").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("低").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf(ReasoningEffort.LOW), actions.reasoningEfforts)

        compose.onNodeWithText("解释推理强度").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("最大").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf(ReasoningEffort.MAX), actions.explainReasoningEfforts)
    }

    @Test
    fun `editing sheet uses fixed edit bar and opens provider and model pickers`() {
        val actions = RecordingSheetActions()
        val profile = profile()
        val edit = LlmEditState(
            sessionId = 10L,
            editingProfileId = profile.id,
            isNewProfile = false,
            draft = LlmProfileDraft.fromProfile(profile)
        )
        compose.setContent {
            ReaderSheetTheme(isDark = false) {
                LlmSettingsSheet(
                    state = sheetState(edit),
                    actions = actions,
                    isDark = false
                )
            }
        }

        compose.onNodeWithText("编辑配置").assertIsDisplayed()
        compose.onNodeWithText("返回").assertIsDisplayed()
        compose.onNodeWithText("保存").assertIsDisplayed()
        compose.onNodeWithText("配置名称").assertIsDisplayed()
        compose.onNodeWithText("API Key").assertIsDisplayed()
        compose.onNodeWithText("服务商").assertIsDisplayed()
        compose.onNodeWithText("模型").assertIsDisplayed()

        compose.onNodeWithText("保存").performClick()
        assertEquals(1, actions.editor.saves)
        compose.onNodeWithText("返回").performClick()
        assertEquals(1, actions.cancelCount)

        compose.onNodeWithContentDescription("服务商：DeepSeek").performClick()
        compose.onNodeWithText("选择服务商").assertIsDisplayed()
        compose.onNodeWithText("OpenCode Go").performScrollTo().performClick()
        assertEquals(listOf("opencode-go"), actions.editor.providers)
        compose.onNodeWithText("编辑配置").assertIsDisplayed()

        compose.onNodeWithContentDescription("模型：deepseek-v4-flash").performClick()
        compose.onNodeWithText("选择模型").assertIsDisplayed()
        compose.onNodeWithText("返回").performClick()
        compose.onNodeWithText("编辑配置").assertIsDisplayed()
    }

    @Test
    fun `new profile editing sheet shows new title and editor fields`() {
        val actions = RecordingSheetActions()
        val edit = LlmEditState(
            sessionId = 11L,
            editingProfileId = null,
            isNewProfile = true,
            draft = LlmProfileDraft.forNewProfile()
        )
        compose.setContent {
            ReaderSheetTheme(isDark = false) {
                LlmSettingsSheet(
                    state = sheetState(edit),
                    actions = actions,
                    isDark = false
                )
            }
        }
        compose.onNodeWithText("新建配置").assertIsDisplayed()
        compose.onNodeWithText("保存").assertIsDisplayed()
        compose.onNodeWithText("配置名称").assertIsDisplayed()
        compose.onNodeWithText("服务商").assertIsDisplayed()
    }

    private class RecordingSheetActions : LlmSettingsSheetActions {
        var addCount = 0
        val editedIds = mutableListOf<Long>()
        val autoTranslateNextValues = mutableListOf<Boolean>()
        val reasoningEfforts = mutableListOf<ReasoningEffort>()
        val explainReasoningEfforts = mutableListOf<ReasoningEffort>()
        var cancelCount = 0
        override val editor = RecordingEditorActions()

        override fun addProfile() { addCount++ }
        override fun switchProfile(id: Long) = Unit
        override fun editProfile(id: Long) { editedIds += id }
        override fun cancelEdit() { cancelCount++ }
        override fun dismiss() = Unit
        override fun updateActiveReasoningEffort(effort: ReasoningEffort) { reasoningEfforts += effort }
        override fun updateActiveExplainReasoningEffort(effort: ReasoningEffort) {
            explainReasoningEfforts += effort
        }
        override fun updateActiveAutoTranslateNext(enabled: Boolean) { autoTranslateNextValues += enabled }
        override fun updateActiveContextWindow(value: Int) = Unit
        override fun updateActiveChapterMaxChars(value: Int) = Unit
        override fun updateActiveMaxOutputTokens(value: Int) = Unit
        override fun updateActiveTemperature(value: Float) = Unit
        override fun updateActiveTopP(value: Float) = Unit
    }

    private class RecordingEditorActions : LlmEditorActions {
        var saves = 0
        val providers = mutableListOf<String>()
        override fun updateApiKey(value: String) = Unit
        override fun updateApiBase(value: String) = Unit
        override fun updateModel(value: String) = Unit
        override fun selectProvider(providerId: String) { providers += providerId }
        override fun selectModel(modelId: String) = Unit
        override fun fetchModels() = Unit
        override fun updateContextWindow(value: Int) = Unit
        override fun updateChapterMaxChars(value: Int) = Unit
        override fun updateMaxOutputTokens(value: Int) = Unit
        override fun updateReasoningEffort(effort: ReasoningEffort) = Unit
        override fun updateExplainReasoningEffort(effort: ReasoningEffort) = Unit
        override fun updateAutoTranslateNext(enabled: Boolean) = Unit
        override fun updateTemperature(value: Float) = Unit
        override fun updateTopP(value: Float) = Unit
        override fun save() { saves++ }
        override fun test() = Unit
    }
}
