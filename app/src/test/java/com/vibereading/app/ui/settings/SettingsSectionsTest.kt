package com.vibereading.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import com.vibereading.app.domain.model.AppAccent
import com.vibereading.app.domain.model.LlmProfileDraft
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.domain.model.ThemeSettings
import com.vibereading.app.ui.components.LlmEditorActions
import com.vibereading.app.ui.components.LlmProfileEditor
import com.vibereading.app.ui.reader.LlmEditState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsSectionsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `theme section exposes five quick colors without 青简 or verbose copy`() {
        compose.setContent {
            MaterialTheme {
                ThemeSettingsSection(
                    theme = ThemeSettings(accent = AppAccent.INDIGO),
                    onThemeModeChange = {},
                    onAccentChange = {}
                )
            }
        }

        compose.onNodeWithText("外观").assertIsDisplayed()
        compose.onNodeWithText("主题模式").assertIsDisplayed()
        compose.onNodeWithText("跟随系统").assertIsDisplayed()
        compose.onNodeWithText("浅色").assertIsDisplayed()
        compose.onNodeWithText("深色").assertIsDisplayed()
        compose.onNodeWithText("主题色").assertIsDisplayed()
        compose.onNodeWithContentDescription("主题色：黛蓝").assertIsDisplayed()
        compose.onAllNodesWithText("青简").assertCountEquals(0)
        compose.onAllNodesWithText("自定义界面显示效果").assertCountEquals(0)
    }

    @Test
    fun `overview exposes ai section without verbose row copy`() {
        compose.setContent {
            MaterialTheme {
                LlmOverviewSection(
                    state = SettingsUiState(
                        profiles = emptyList(),
                        llmSettings = LlmSettings(
                            model = "Qwen3.6",
                            reasoningEffort = ReasoningEffort.HIGH,
                            explainReasoningEffort = ReasoningEffort.OFF
                        )
                    ),
                    onOpenLlmSettings = {},
                    onOpenTranslationParams = {},
                    onToggleAutoTranslateNext = {}
                )
            }
        }

        compose.onNodeWithText("翻译与 AI").assertIsDisplayed()
        compose.onNodeWithText("LLM 配置").assertIsDisplayed()
        compose.onNodeWithText("Qwen3.6").assertIsDisplayed()
        compose.onNodeWithText("翻译参数").assertIsDisplayed()
        compose.onNodeWithText("翻译推理强度").assertIsDisplayed()
        compose.onNodeWithText("解释推理强度").assertIsDisplayed()
        compose.onNodeWithText("提前翻译下一章").assertIsDisplayed()
        compose.onAllNodesWithText("关于").assertCountEquals(0)
        compose.onAllNodesWithText("思考模式").assertCountEquals(0)
        compose.onAllNodesWithText("解释时思考").assertCountEquals(0)
        compose.onAllNodesWithText("采样温度").assertCountEquals(0)
        compose.onAllNodesWithText("Top P").assertCountEquals(0)
        compose.onAllNodesWithText("配置 AI 模型与翻译行为").assertCountEquals(0)
        compose.onAllNodesWithText("允许模型输出思考过程").assertCountEquals(0)
        compose.onAllNodesWithText("单章字符上限、最大输出 Token、采样温度等").assertCountEquals(0)
    }

    @Test
    fun `profile editor exposes provider preset picker and model fetch controls`() {
        val selectedProviders = mutableListOf<String>()
        val selectedModels = mutableListOf<String>()
        var fetchCount = 0
        val actions = object : LlmEditorActions {
            override fun updateApiKey(value: String) = Unit
            override fun updateApiBase(value: String) = Unit
            override fun updateModel(value: String) = Unit
            override fun selectProvider(providerId: String) { selectedProviders += providerId }
            override fun selectModel(modelId: String) { selectedModels += modelId }
            override fun fetchModels() { fetchCount++ }
            override fun updateContextWindow(value: Int) = Unit
            override fun updateChapterMaxChars(value: Int) = Unit
            override fun updateMaxOutputTokens(value: Int) = Unit
            override fun updateReasoningEffort(effort: ReasoningEffort) = Unit
            override fun updateExplainReasoningEffort(effort: ReasoningEffort) = Unit
            override fun updateAutoTranslateNext(enabled: Boolean) = Unit
            override fun updateTemperature(value: Float) = Unit
            override fun updateTopP(value: Float) = Unit
            override fun save() = Unit
            override fun test() = Unit
        }
        compose.setContent {
            MaterialTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    LlmProfileEditor(
                        state = LlmEditState(draft = LlmProfileDraft.forNewProfile()),
                        actions = actions
                    )
                }
            }
        }

        compose.onNodeWithText("配置名称").assertIsDisplayed()
        compose.onNodeWithText("API Key").assertIsDisplayed()
        compose.onNodeWithContentDescription("服务商：DeepSeek").performClick()
        compose.onNodeWithText("订阅套餐").assertIsDisplayed()
        compose.onNodeWithText("OpenCode Go").assertIsDisplayed()
        compose.onNodeWithText("智谱 Coding Plan").assertIsDisplayed()
        compose.onNodeWithText("OpenCode Go").performClick()
        assertEquals(listOf("opencode-go"), selectedProviders)

        compose.onNodeWithText("获取模型").performScrollTo().performClick()
        assertEquals(1, fetchCount)

        compose.onNodeWithText("选择模型（4）").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("选择模型（4）").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("DeepSeek V4 Pro").assertExists()
        compose.onNodeWithText("DeepSeek V4 Pro").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("deepseek-v4-pro"), selectedModels)
        assertTrue(compose.onAllNodesWithText("翻译推理强度").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `reading tools section groups rules companion and logs with section caption`() {
        compose.setContent {
            MaterialTheme {
                ReadingToolsSection(
                    running = false,
                    url = null,
                    onOpenRules = {},
                    onToggle = {},
                    onCopyUrl = {},
                    onRegenerateToken = {},
                    onOpenLogs = {}
                )
            }
        }

        compose.onNodeWithText("阅读与工具").assertIsDisplayed()
        compose.onNodeWithText("替换净化").assertIsDisplayed()
        compose.onNodeWithText("局域网网页阅读").assertIsDisplayed()
        compose.onNodeWithText("日志").assertIsDisplayed()
        compose.onAllNodesWithText("重新生成 Token").assertCountEquals(0)
        compose.onAllNodesWithText("优化你的阅读使用场景").assertCountEquals(0)
        compose.onAllNodesWithText("应用日志等工具").assertCountEquals(0)
    }

    @Test
    fun `companion section exposes regenerate token entry only while running`() {
        var regenerated = false
        var copied: String? = null
        compose.setContent {
            MaterialTheme {
                ReadingToolsSection(
                    running = true,
                    url = "http://192.168.1.10:9700/?token=abc",
                    onOpenRules = {},
                    onToggle = {},
                    onCopyUrl = { copied = it },
                    onRegenerateToken = { regenerated = true },
                    onOpenLogs = {}
                )
            }
        }

        compose.onNodeWithText("局域网地址").assertIsDisplayed()
        compose.onNodeWithText("http://192.168.1.10:9700/?token=abc").assertIsDisplayed()
        compose.onNodeWithText("重新生成 Token").assertIsDisplayed()
        compose.onAllNodesWithText("旧地址与已打开的网页会立即失效，需要用新地址重新打开").assertCountEquals(0)
        compose.onNodeWithText("重新生成 Token").performClick()
        assertTrue(regenerated)
        compose.onNodeWithText("http://192.168.1.10:9700/?token=abc").performClick()
        assertTrue(copied == "http://192.168.1.10:9700/?token=abc")
    }

    @Test
    fun `identity card exposes about entry and compact version`() {
        compose.setContent {
            MaterialTheme {
                SettingsIdentityCard(onClick = {}, showTagline = false)
            }
        }

        compose.onNodeWithText("译读").assertIsDisplayed()
        compose.onAllNodesWithText("用 AI 让阅读没有语言的边界").assertCountEquals(0)
    }

    @Test
    fun `identity card keeps tagline where requested`() {
        compose.setContent {
            MaterialTheme {
                SettingsIdentityCard(onClick = null, showTagline = true)
            }
        }

        compose.onNodeWithText("译读").assertIsDisplayed()
        compose.onNodeWithText("用 AI 让阅读没有语言的边界").assertIsDisplayed()
    }
}
