package com.vibereading.app.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.vibereading.app.domain.model.AppAccent
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ThemeSettings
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
                        llmSettings = LlmSettings(model = "Qwen3.6")
                    ),
                    onOpenLlmSettings = {},
                    onOpenTranslationParams = {},
                    onToggleThinking = {},
                    onToggleExplainThinking = {}
                )
            }
        }

        compose.onNodeWithText("翻译与 AI").assertIsDisplayed()
        compose.onNodeWithText("LLM 配置").assertIsDisplayed()
        compose.onNodeWithText("Qwen3.6").assertIsDisplayed()
        compose.onNodeWithText("翻译参数").assertIsDisplayed()
        compose.onAllNodesWithText("关于").assertCountEquals(0)
        compose.onNodeWithText("思考模式").assertIsDisplayed()
        compose.onNodeWithText("解释时思考").assertIsDisplayed()
        compose.onAllNodesWithText("采样温度").assertCountEquals(0)
        compose.onAllNodesWithText("Top P").assertCountEquals(0)
        compose.onAllNodesWithText("配置 AI 模型与翻译行为").assertCountEquals(0)
        compose.onAllNodesWithText("允许模型输出思考过程").assertCountEquals(0)
        compose.onAllNodesWithText("单章字符上限、最大输出 Token、采样温度等").assertCountEquals(0)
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
