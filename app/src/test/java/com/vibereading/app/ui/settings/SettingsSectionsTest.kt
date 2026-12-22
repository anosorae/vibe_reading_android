package com.vibereading.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import com.vibereading.app.domain.model.AppAccent
import com.vibereading.app.domain.model.LlmModelInfo
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.LlmProfileDraft
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.domain.model.ThemeSettings
import com.vibereading.app.ui.components.LlmActiveModelPickerPanel
import com.vibereading.app.ui.components.LlmEditorActions
import com.vibereading.app.ui.components.LlmModelPickerPanel
import com.vibereading.app.ui.components.LlmProfileEditor
import com.vibereading.app.ui.components.LlmProfileList
import com.vibereading.app.ui.components.LlmProviderPickerPanel
import com.vibereading.app.ui.reader.LlmEditState
import com.vibereading.app.ui.reader.LlmProviderModelsState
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
                    onUpdateReasoningEffort = {},
                    onUpdateExplainReasoningEffort = {},
                    onUpdateReasoningEffortCustom = {},
                    onUpdateExplainReasoningEffortCustom = {},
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
    fun `overview reasoning rows expand inline and update active effort`() {
        var updatedTranslate: ReasoningEffort? = null
        var updatedExplain: ReasoningEffort? = null
        var openedLlmConfig = 0
        compose.setContent {
            MaterialTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    LlmOverviewSection(
                        state = SettingsUiState(
                            profiles = emptyList(),
                            llmSettings = LlmSettings(
                                providerId = "deepseek",
                                model = "deepseek-v4-flash",
                                reasoningEffort = ReasoningEffort.HIGH,
                                explainReasoningEffort = ReasoningEffort.OFF
                            )
                        ),
                        onOpenLlmSettings = { openedLlmConfig++ },
                        onOpenTranslationParams = {},
                        onUpdateReasoningEffort = { updatedTranslate = it },
                        onUpdateExplainReasoningEffort = { updatedExplain = it },
                        onUpdateReasoningEffortCustom = {},
                        onUpdateExplainReasoningEffortCustom = {},
                        onToggleAutoTranslateNext = {}
                    )
                }
            }
        }

        compose.onNodeWithText("翻译推理强度").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Low").performScrollTo().performClick()
        assertEquals(ReasoningEffort.LOW, updatedTranslate)
        assertEquals(0, openedLlmConfig)

        compose.onNodeWithText("解释推理强度").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Max").performScrollTo().performClick()
        assertEquals(ReasoningEffort.MAX, updatedExplain)
        assertEquals(0, openedLlmConfig)
    }

    @Test
    fun `profile editor uses grouped iOS form and delegates pickers and test action`() {
        var openProvider = 0
        var openModel = 0
        var tests = 0
        val actions = recordingActions(onTest = { tests++ })
        compose.setContent {
            MaterialTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    LlmProfileEditor(
                        state = LlmEditState(
                            isNewProfile = true,
                            startedAsNew = true,
                            draft = LlmProfileDraft.forNewProfile()
                        ),
                        actions = actions,
                        onOpenProviderPicker = { openProvider++ },
                        onOpenModelPicker = { openModel++ }
                    )
                }
            }
        }

        // 分组卡片字段行：不再有 M3 描边输入框，标签与值直接落在卡片行里
        // 内置服务商直接用服务商名，不显示名称输入行
        compose.onAllNodesWithText("配置名称").assertCountEquals(0)
        compose.onAllNodesWithText("服务商名称").assertCountEquals(0)
        compose.onNodeWithText("服务商").assertIsDisplayed()
        compose.onNodeWithText("DeepSeek").assertIsDisplayed()
        compose.onNodeWithText("模型").assertIsDisplayed()
        compose.onNodeWithText("deepseek-v4-flash").assertIsDisplayed()
        compose.onNodeWithText("个模型可选", substring = true).assertExists()
        compose.onNodeWithText("API Key").assertIsDisplayed()
        compose.onNodeWithText("API Base URL").assertIsDisplayed()
        compose.onNodeWithText("上下文窗口").assertExists()
        compose.onNodeWithText("最大输出 Token").assertExists()
        // 新建服务商页只做服务商连接与初始模型选择：不出现翻译行为与高级参数
        compose.onAllNodesWithText("翻译行为").assertCountEquals(0)
        compose.onAllNodesWithText("翻译推理强度").assertCountEquals(0)
        compose.onAllNodesWithText("解释推理强度").assertCountEquals(0)
        compose.onAllNodesWithText("提前翻译下一章").assertCountEquals(0)
        compose.onAllNodesWithText("高级参数").assertCountEquals(0)
        compose.onAllNodesWithText("单章字符上限").assertCountEquals(0)
        compose.onAllNodesWithText("采样温度").assertCountEquals(0)
        compose.onAllNodesWithText("Top P").assertCountEquals(0)

        compose.onNodeWithContentDescription("服务商：DeepSeek").performClick()
        assertEquals(1, openProvider)
        compose.onNodeWithContentDescription("模型：deepseek-v4-flash").performScrollTo().performClick()
        assertEquals(1, openModel)

        compose.onNodeWithContentDescription("显示 API Key").performScrollTo().performClick()
        compose.onNodeWithContentDescription("隐藏 API Key").assertExists()

        compose.onNodeWithText("测试连接").performScrollTo().performClick()
        assertEquals(1, tests)
    }

    @Test
    fun `profile editor fields forward edits reasoning choice and switch actions`() {
        val apiKeys = mutableListOf<String>()
        val names = mutableListOf<String>()
        val bases = mutableListOf<String>()
        val efforts = mutableListOf<ReasoningEffort>()
        val explainEfforts = mutableListOf<ReasoningEffort>()
        val autoNext = mutableListOf<Boolean>()
        val contextValues = mutableListOf<Int>()
        var providerPickerOpens = 0
        val actions = object : LlmEditorActions {
            override fun updateName(value: String) { names += value }
            override fun updateApiKey(value: String) { apiKeys += value }
            override fun updateApiBase(value: String) { bases += value }
            override fun updateModel(value: String) = Unit
            override fun selectProvider(providerId: String) = Unit
            override fun selectModel(modelId: String) = Unit
            override fun fetchModels() = Unit
            override fun updateContextWindow(value: Int) { contextValues += value }
            override fun updateChapterMaxChars(value: Int) = Unit
            override fun updateMaxOutputTokens(value: Int) = Unit
            override fun updateReasoningEffort(effort: ReasoningEffort) { efforts += effort }
            override fun updateExplainReasoningEffort(effort: ReasoningEffort) { explainEfforts += effort }
            override fun updateAutoTranslateNext(enabled: Boolean) { autoNext += enabled }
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
                        state = LlmEditState(
                            editingProfileId = 1L,
                            draft = LlmProfileDraft.forNewProfile().copy(
                                providerId = "custom-openai",
                                apiBase = "https://api.openai.com/v1",
                                model = "glm-5.3",
                                name = ""
                            )
                        ),
                        actions = actions,
                        onOpenProviderPicker = { providerPickerOpens++ },
                        onOpenModelPicker = {}
                    )
                }
            }
        }

        // 自定义服务商没有单独的配置名称行，直接修改服务商名称
        compose.onAllNodesWithText("配置名称").assertCountEquals(0)
        compose.onNodeWithText("服务商名称").assertIsDisplayed()
        compose.onNodeWithContentDescription("服务商名称").performClick()
        compose.onNodeWithContentDescription("服务商名称").performTextInput("我的配置")
        assertEquals(listOf("我的配置"), names)
        compose.onNodeWithText("更换").performClick()
        assertEquals(1, providerPickerOpens)

        compose.onNodeWithContentDescription("API Key").performScrollTo().performClick()
        compose.onNodeWithContentDescription("API Key").performTextInput("sk-123456")
        assertEquals(listOf("sk-123456"), apiKeys)

        compose.onNodeWithContentDescription("API Base URL").performScrollTo().performClick()
        compose.onNodeWithContentDescription("API Base URL").performTextReplacement("https://proxy.example.com/v1")
        assertEquals(listOf("https://proxy.example.com/v1"), bases)

        compose.onNodeWithText("翻译推理强度").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("High").performScrollTo().performClick()
        assertEquals(listOf(ReasoningEffort.HIGH), efforts)

        compose.onNodeWithText("解释推理强度").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Low").performScrollTo().performClick()
        assertEquals(listOf(ReasoningEffort.LOW), explainEfforts)

        compose.onNodeWithText("提前翻译下一章").performScrollTo().performClick()
        assertEquals(listOf(true), autoNext)

        compose.onNodeWithText("高级参数").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("单章字符上限").assertExists()
        compose.onNodeWithText("采样温度").assertExists()
        compose.onNodeWithText("Top P").assertExists()

        compose.onNodeWithContentDescription("增加上下文窗口").performScrollTo().performClick()
        assertEquals(listOf(1_048_576 + 4096), contextValues)
    }

    @Test
    fun `new provider with unknown model shows manual reasoning fields but hides other behavior`() {
        compose.setContent {
            MaterialTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    LlmProfileEditor(
                        state = LlmEditState(
                            editingProfileId = null,
                            isNewProfile = true,
                            startedAsNew = true,
                            draft = LlmProfileDraft(
                                name = "中转",
                                providerId = "custom-openai",
                                apiBase = "https://example.com/v1",
                                model = "Qwen3.6",
                                reasoningEffortCustom = "high",
                                explainReasoningEffortCustom = "none"
                            )
                        ),
                        actions = recordingActions(),
                        onOpenProviderPicker = {},
                        onOpenModelPicker = {}
                    )
                }
            }
        }

        compose.onNodeWithText("翻译推理强度").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("解释推理强度").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("提前翻译下一章").assertCountEquals(0)
        compose.onAllNodesWithText("高级参数").assertCountEquals(0)
    }

    @Test
    fun `unknown model editor shows manual reasoning fields and forwards custom values`() {
        val customReasoning = mutableListOf<String>()
        val customExplain = mutableListOf<String>()
        val draftState = mutableStateOf(
            LlmProfileDraft(
                name = "中转",
                providerId = "custom-openai",
                apiBase = "https://example.com/v1",
                model = "Qwen3.6",
                reasoningEffortCustom = "high",
                explainReasoningEffortCustom = "low"
            )
        )
        val actions = object : LlmEditorActions {
            override fun updateApiKey(value: String) = Unit
            override fun updateApiBase(value: String) = Unit
            override fun updateModel(value: String) = Unit
            override fun selectProvider(providerId: String) = Unit
            override fun selectModel(modelId: String) = Unit
            override fun fetchModels() = Unit
            override fun updateContextWindow(value: Int) = Unit
            override fun updateChapterMaxChars(value: Int) = Unit
            override fun updateMaxOutputTokens(value: Int) = Unit
            override fun updateReasoningEffort(effort: ReasoningEffort) = Unit
            override fun updateExplainReasoningEffort(effort: ReasoningEffort) = Unit
            override fun updateReasoningEffortCustom(value: String) {
                customReasoning += value
                draftState.value = draftState.value.copy(reasoningEffortCustom = value)
            }
            override fun updateExplainReasoningEffortCustom(value: String) {
                customExplain += value
                draftState.value = draftState.value.copy(explainReasoningEffortCustom = value)
            }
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
                        state = LlmEditState(
                            editingProfileId = 1L,
                            draft = draftState.value
                        ),
                        actions = actions,
                        onOpenProviderPicker = {},
                        onOpenModelPicker = {}
                    )
                }
            }
        }

        // 未知模型按模型族给出档位（Qwen3.6 含「关闭」），并保留自定义原值输入
        compose.onNodeWithText("翻译推理强度").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("解释推理强度").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("关闭").assertCountEquals(0)
        compose.onNodeWithText("翻译推理强度").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNode(
            hasText("关闭") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        ).performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf("none"), customReasoning)

        compose.onNodeWithText("翻译推理强度").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("自定义…").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("翻译推理强度（自定义原值）").performScrollTo()
            .performTextReplacement("xhigh")
        assertEquals(listOf("none", "xhigh"), customReasoning)

        compose.onNodeWithText("解释推理强度").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("自定义…").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("解释推理强度（自定义原值）").performScrollTo()
            .performTextReplacement("none")
        assertEquals(listOf("none"), customExplain)
    }

    @Test
    fun `overview unknown model exposes manual reasoning fields`() {
        var translateCustom: String? = null
        var explainCustom: String? = null
        val settingsState = mutableStateOf(
            LlmSettings(
                providerId = "custom-openai",
                apiBase = "https://example.com/v1",
                model = "Qwen3.6",
                reasoningEffortCustom = "high",
                explainReasoningEffortCustom = "none"
            )
        )
        compose.setContent {
            MaterialTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    LlmOverviewSection(
                        state = SettingsUiState(
                            profiles = emptyList(),
                            llmSettings = settingsState.value
                        ),
                        onOpenLlmSettings = {},
                        onOpenTranslationParams = {},
                        onUpdateReasoningEffort = {},
                        onUpdateExplainReasoningEffort = {},
                        onUpdateReasoningEffortCustom = {
                            translateCustom = it
                            settingsState.value = settingsState.value.copy(reasoningEffortCustom = it)
                        },
                        onUpdateExplainReasoningEffortCustom = {
                            explainCustom = it
                            settingsState.value = settingsState.value.copy(explainReasoningEffortCustom = it)
                        },
                        onToggleAutoTranslateNext = {}
                    )
                }
            }
        }

        compose.onNodeWithText("翻译推理强度").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("解释推理强度").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("翻译推理强度").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNode(
            hasText("关闭") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        ).performScrollTo().assertIsDisplayed().performClick()
        assertEquals("none", translateCustom)

        compose.onNodeWithText("解释推理强度").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("自定义…").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("解释推理强度（自定义原值）").performScrollTo()
            .performTextReplacement("low")
        assertEquals("low", explainCustom)
    }

    @Test
    fun `profile editor shows inline validation fetch errors and test result`() {
        val actions = recordingActions()
        val base = LlmProfileDraft.forNewProfile()
        compose.setContent {
            MaterialTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    LlmProfileEditor(
                        state = LlmEditState(
                            draft = base.copy(apiBase = "not-a-url"),
                            saveError = "API Base 需为 http(s) 地址",
                            modelsError = "API 错误 401: bad key"
                        ),
                        actions = actions,
                        onOpenProviderPicker = {},
                        onOpenModelPicker = {}
                    )
                }
            }
        }

        compose.onNodeWithText("API Base 需为 http(s) 地址").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("API 错误 401: bad key").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `profile editor shows save error and successful connection result`() {
        val actions = recordingActions()
        compose.setContent {
            MaterialTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    LlmProfileEditor(
                        state = LlmEditState(
                            draft = LlmProfileDraft.forNewProfile().copy(model = ""),
                            saveError = "请填写模型名称",
                            testResult = "ok",
                            testSuccess = true
                        ),
                        actions = actions,
                        onOpenProviderPicker = {},
                        onOpenModelPicker = {}
                    )
                }
            }
        }

        compose.onNodeWithText("请填写模型名称").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("测试连接").performScrollTo().performClick()
        compose.onNodeWithText("连接成功").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("ok").assertExists()
        assertTrue(compose.onAllNodesWithText("保存失败").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `provider picker panel groups categories and selects provider`() {
        var selected: String? = null
        compose.setContent {
            MaterialTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    LlmProviderPickerPanel(
                        selectedProviderId = "deepseek",
                        onSelect = { selected = it },
                        modifier = Modifier
                    )
                }
            }
        }

        compose.onNodeWithText("订阅套餐").assertIsDisplayed()
        compose.onNodeWithText("OpenCode Go").assertExists()
        compose.onNodeWithText("智谱 Coding Plan").assertExists()
        compose.onNodeWithText("国内厂商").assertExists()
        compose.onNodeWithText("海外与聚合").assertExists()
        compose.onNodeWithText("自定义").assertExists()

        compose.onNodeWithText("OpenCode Go").performScrollTo().performClick()
        assertEquals("opencode-go", selected)
        // 已选条目带勾选语义
        compose.onAllNodesWithContentDescription("已选择").fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun `active model picker panel lists all provider models and supports direct switch and refresh`() {
        var fetchCount = 0
        var picked = 0
        val selected = mutableListOf<LlmModelInfo>()
        val models = listOf(
            LlmModelInfo(
                id = "deepseek-v4-flash",
                name = "DeepSeek V4 Flash",
                contextWindow = 1_048_576,
                maxOutputTokens = 393_216,
                reasoningSupported = true
            ),
            LlmModelInfo(
                id = "deepseek-v4-pro",
                name = "DeepSeek V4 Pro",
                contextWindow = 1_048_576,
                maxOutputTokens = 393_216,
                reasoningSupported = true,
                efforts = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX)
            )
        )
        val state = LlmProviderModelsState(
            providerId = "deepseek",
            apiBase = "https://api.deepseek.com",
            models = models,
            hasRemoteModels = true
        )
        compose.setContent {
            MaterialTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    LlmActiveModelPickerPanel(
                        providerId = "deepseek",
                        selectedModelId = "deepseek-v4-flash",
                        modelsState = state,
                        onFetchModels = { fetchCount++ },
                        onSelectModel = { selected += it },
                        onPicked = { picked++ }
                    )
                }
            }
        }

        compose.onNodeWithText("重新获取模型").assertIsDisplayed()
        compose.onNodeWithText("已获取 2 个").assertIsDisplayed()
        compose.onNodeWithText("模型（2）").assertExists()
        compose.onNodeWithText("DeepSeek V4 Pro").assertExists()
        compose.onNodeWithText("deepseek-v4-pro · 上下文 1.0M · 输出 393.2K", substring = true).assertExists()

        compose.onNodeWithText("重新获取模型").performClick()
        assertEquals(1, fetchCount)
        compose.onNodeWithText("DeepSeek V4 Pro").performScrollTo().performClick()
        assertEquals(listOf("deepseek-v4-pro"), selected.map { it.id })
        assertEquals(1, picked)
        assertEquals("DeepSeek V4 Pro", selected.single().name)
    }

    @Test
    fun `model picker panel fetches searches selects and supports custom id`() {
        var fetchCount = 0
        val selected = mutableListOf<String>()
        var picked = 0
        val actions = recordingActions(
            onFetch = { fetchCount++ },
            onSelectModel = { selected += it }
        )
        val models = listOf(
            LlmModelInfo(
                id = "deepseek-v4-pro",
                name = "DeepSeek V4 Pro",
                contextWindow = 1_000_000,
                maxOutputTokens = 64_000,
                reasoningSupported = true,
                efforts = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX)
            ),
            LlmModelInfo(
                id = "deepseek-v4-flash",
                name = "DeepSeek V4 Flash",
                contextWindow = 1_000_000,
                maxOutputTokens = 32_768
            )
        )
        val state = LlmEditState(
            draft = LlmProfileDraft.forNewProfile(),
            remoteModels = models
        )
        compose.setContent {
            MaterialTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    LlmModelPickerPanel(
                        state = state,
                        actions = actions,
                        onPicked = { picked++ }
                    )
                }
            }
        }

        compose.onNodeWithText("重新获取模型").assertIsDisplayed()
        compose.onNodeWithText("已获取 2 个").assertIsDisplayed()
        compose.onNodeWithText("模型（2）").assertExists()
        compose.onNodeWithText("DeepSeek V4 Pro").assertExists()
        compose.onNodeWithText("上下文 1M · 输出 64K", substring = true).assertExists()

        compose.onNodeWithText("重新获取模型").performClick()
        assertEquals(1, fetchCount)
        compose.onNodeWithText("DeepSeek V4 Pro").performScrollTo().performClick()
        assertEquals(listOf("deepseek-v4-pro"), selected)
        assertEquals(1, picked)

        // 搜索过滤 + 无结果时可直接使用输入的自定义模型 ID
        compose.onNodeWithContentDescription("搜索模型").performScrollTo().performClick()
        compose.onNodeWithContentDescription("搜索模型").performTextInput("flash")
        compose.waitForIdle()
        compose.onNodeWithText("DeepSeek V4 Pro").assertDoesNotExist()
        compose.onNodeWithText("DeepSeek V4 Flash").assertExists()

        compose.onNodeWithContentDescription("搜索模型").performTextReplacement("my-custom-model")
        compose.waitForIdle()
        compose.onNodeWithText("使用自定义模型「my-custom-model」").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("使用自定义模型「my-custom-model」").performClick()
        assertEquals(listOf("deepseek-v4-pro", "my-custom-model"), selected)
        assertEquals(2, picked)

        compose.onNodeWithContentDescription("搜索模型").performTextReplacement("zzz-no-match")
        compose.waitForIdle()
        compose.onNodeWithText("使用自定义模型「zzz-no-match」").assertExists()
        compose.onAllNodesWithText("DeepSeek V4 Pro").assertCountEquals(0)
        compose.onAllNodesWithText("DeepSeek V4 Flash").assertCountEquals(0)
    }

    @Test
    fun `profile list shows active check provider badge and delete confirmation`() {
        val profiles = listOf(
            LlmProfile(
                id = 1L,
                name = "DeepSeek 默认",
                providerId = "deepseek",
                model = "deepseek-v4-flash",
                apiBase = "https://api.deepseek.com"
            ),
            LlmProfile(
                id = 2L,
                name = "Go 订阅",
                providerId = "opencode-go",
                model = "glm-5.3",
                apiBase = "https://opencode.ai/inference/go/openai/v1"
            )
        )
        val deleted = mutableListOf<Long>()
        var edited: Long? = null
        var selected: Long? = null
        compose.setContent {
            MaterialTheme {
                LlmProfileList(
                    profiles = profiles,
                    activeProfileId = 1L,
                    onSelect = { selected = it },
                    onEdit = { edited = it },
                    onDelete = { deleted += it }
                )
            }
        }

        compose.onNodeWithText("DeepSeek").assertIsDisplayed()
        compose.onNodeWithText("deepseek-v4-flash").assertIsDisplayed()
        compose.onNodeWithText("OpenCode Go").assertIsDisplayed()
        compose.onNodeWithText("glm-5.3").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("当前使用").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("编辑").assertCountEquals(2)
        compose.onAllNodesWithContentDescription("删除").assertCountEquals(2)

        compose.onAllNodesWithContentDescription("编辑")[1].performClick()
        assertEquals(2L, edited)
        compose.onNodeWithText("OpenCode Go").performClick()
        assertEquals(2L, selected)

        compose.onAllNodesWithContentDescription("删除")[1].performClick()
        compose.onNodeWithText("确定删除「OpenCode Go」吗？删除后无法恢复。").assertIsDisplayed()
        compose.onNodeWithText("删除").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(listOf(2L), deleted)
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

    private fun recordingActions(
        onFetch: () -> Unit = {},
        onSelectModel: (String) -> Unit = {},
        onTest: () -> Unit = {}
    ) = object : LlmEditorActions {
        override fun updateApiKey(value: String) = Unit
        override fun updateApiBase(value: String) = Unit
        override fun updateModel(value: String) = Unit
        override fun selectProvider(providerId: String) = Unit
        override fun selectModel(modelId: String) { onSelectModel(modelId) }
        override fun fetchModels() { onFetch() }
        override fun updateContextWindow(value: Int) = Unit
        override fun updateChapterMaxChars(value: Int) = Unit
        override fun updateMaxOutputTokens(value: Int) = Unit
        override fun updateReasoningEffort(effort: ReasoningEffort) = Unit
        override fun updateExplainReasoningEffort(effort: ReasoningEffort) = Unit
        override fun updateAutoTranslateNext(enabled: Boolean) = Unit
        override fun updateTemperature(value: Float) = Unit
        override fun updateTopP(value: Float) = Unit
        override fun save() = Unit
        override fun test() { onTest() }
    }
}
