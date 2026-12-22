package com.vibereading.app.ui.reader.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.SecureFlagPolicy
import com.vibereading.app.domain.model.LlmModelInfo
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.LlmProviderCatalog
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.ui.components.LlmActiveModelPickerPanel
import com.vibereading.app.ui.components.LlmActiveModelRow
import com.vibereading.app.ui.components.LlmCardPalette
import com.vibereading.app.ui.components.LlmChoiceRow
import com.vibereading.app.ui.components.LlmDisclosureRow
import com.vibereading.app.ui.components.LlmEditorActions
import com.vibereading.app.ui.components.LlmGroupCard
import com.vibereading.app.ui.components.LlmGroupSection
import com.vibereading.app.ui.components.LlmHeaderTextAction
import com.vibereading.app.ui.components.LlmManualReasoningField
import com.vibereading.app.ui.components.LlmModelPickerPanel
import com.vibereading.app.ui.components.LlmProfileEditor
import com.vibereading.app.ui.components.LlmProfileList
import com.vibereading.app.ui.components.LlmProviderPickerPanel
import com.vibereading.app.ui.components.LlmRowDivider
import com.vibereading.app.ui.components.LlmSwitchRow
import com.vibereading.app.ui.components.LlmTranslationParams
import com.vibereading.app.ui.components.LlmValueRow
import com.vibereading.app.ui.components.LocalLlmCardStyle
import com.vibereading.app.ui.reader.LlmEditState
import com.vibereading.app.ui.reader.LlmProviderModelsState

/**
 * 阅读器内翻译设置面板（暖纸皮肤，由外层 ReaderSheetTheme 提供）：
 * - 非编辑态：服务商列表 + 翻译行为（推理强度/预译开关）+ 折叠的翻译参数；
 * - 编辑态：固定编辑栏（返回/标题/保存）+ 与设置页共用的分组表单；
 * - 服务商/模型选择：同一弹层内切换为选择页（固定返回栏 + 共享选择面板），
 *   不再在表单里嵌套滚动展开。
 */
data class LlmSettingsSheetUiState(
    val llmSettings: LlmSettings,
    val profiles: List<LlmProfile>,
    val activeProfileId: Long?,
    val edit: LlmEditState,
    /** 当前活跃服务商的全部可用模型（缓存 + 目录兜底）。 */
    val models: LlmProviderModelsState = LlmProviderModelsState()
)

interface LlmSettingsSheetActions {
    val editor: LlmEditorActions
    fun addProfile()
    fun switchProfile(id: Long)
    fun editProfile(id: Long)
    fun cancelEdit()
    fun dismiss()
    fun reloadActiveModels()
    fun fetchActiveModels()
    fun selectActiveModel(info: LlmModelInfo)
    fun updateActiveReasoningEffort(effort: ReasoningEffort)
    fun updateActiveExplainReasoningEffort(effort: ReasoningEffort)
    /** 未知模型手动填写推理强度字符串（空 = 默认）。 */
    fun updateActiveReasoningEffortCustom(value: String) {}
    fun updateActiveExplainReasoningEffortCustom(value: String) {}
    fun updateActiveAutoTranslateNext(enabled: Boolean)
    fun updateActiveContextWindow(value: Int)
    fun updateActiveChapterMaxChars(value: Int)
    fun updateActiveMaxOutputTokens(value: Int)
    fun updateActiveTemperature(value: Float)
    fun updateActiveTopP(value: Float)
}

private enum class LlmSheetPage { PROVIDER_PICKER, MODEL_PICKER, ACTIVE_MODEL_PICKER }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LlmSettingsSheet(
    state: LlmSettingsSheetUiState,
    actions: LlmSettingsSheetActions,
    isDark: Boolean
) {
    var pickerPage by remember { mutableStateOf<LlmSheetPage?>(null) }
    var paramsExpanded by remember { mutableStateOf(false) }
    var expandedReasoning by remember { mutableStateOf<String?>(null) }
    val edit = state.edit
    val busy = edit.isSaving || edit.isTesting
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scrollState = rememberScrollState()

    // 编辑会话结束/切换档案时清理选择页与折叠状态；打开的编辑会话不重置已有草稿
    LaunchedEffect(edit.sessionId, edit.isEditing) {
        if (!edit.isEditing) {
            pickerPage = null
            paramsExpanded = false
            expandedReasoning = null
        }
    }
    // 切换页面（列表/编辑/服务商/模型）后回到顶部，避免保留上一页滚动位置
    LaunchedEffect(pickerPage, edit.isEditing, edit.sessionId) {
        scrollState.scrollTo(0)
    }

    // 阅读器弹层固定暖纸皮肤：哑光卡片色按当前阅读页深浅取，避免依赖全局主题深浅
    val cardColor = if (isDark) MaterialTheme.colorScheme.surfaceContainerHigh
    else MaterialTheme.colorScheme.surfaceContainerLowest
    val cardBorder = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.5f else 0.7f)
    val palette = remember(cardColor, cardBorder, isDark) {
        LlmCardPalette(
            card = cardColor,
            border = cardBorder,
            shadowElevation = if (isDark) 0.dp else 4.dp
        )
    }

    CompositionLocalProvider(LocalLlmCardStyle provides palette) {
        ModalBottomSheet(
            onDismissRequest = actions::dismiss,
            sheetState = sheetState,
            // 关闭 dialog 自带返回键关闭，返回事件交给外层 BackHandler 做层级回退
            properties = ModalBottomSheetProperties(
                securePolicy = SecureFlagPolicy.Inherit,
                shouldDismissOnBackPress = false,
                shouldDismissOnClickOutside = true
            ),
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            // material3 1.4.0 的 sheet 会按当前 offset 消耗 top inset 回灌给内容测量：
            // offset → 顶部 insets padding → sheet 测量高度 → 锚点位置 → snap 回 offset，
            // 内容接近满屏时构成测量反馈环，表现为面板持续抖动（相差恰为一个状态栏高度）。
            // 固定只保留底部 inset，切断 offset 对内容测量的耦合。
            contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom) }
        ) {
            // 系统返回按层级回退：选择页 → 编辑页 → 列表/关闭弹层；保存/测试飞行中不打断。
            // 必须放在 dialog 内容组合内注册，才能挂到 ModalBottomSheet dialog 的返回分发器。
            BackHandler(enabled = true) {
                when {
                    pickerPage != null -> pickerPage = null
                    edit.isEditing -> if (!busy) actions.cancelEdit()
                    else -> actions.dismiss()
                }
            }
            // 固定标题/编辑栏 + 可滚动内容：滚动到底部时返回/保存仍可触达
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
            ) {
                when {
                    pickerPage == LlmSheetPage.PROVIDER_PICKER -> SheetPickerHeader(
                        title = "选择服务商",
                        onBack = { pickerPage = null }
                    )

                    pickerPage == LlmSheetPage.MODEL_PICKER -> SheetPickerHeader(
                        title = "选择模型",
                        onBack = { pickerPage = null }
                    )

                    pickerPage == LlmSheetPage.ACTIVE_MODEL_PICKER -> SheetPickerHeader(
                        title = "选择模型",
                        onBack = { pickerPage = null }
                    )

                    edit.isEditing -> SheetEditHeader(
                        title = if (edit.isNewProfile) "新建服务商" else "编辑服务商",
                        busy = busy,
                        saving = edit.isSaving,
                        onBack = actions::cancelEdit,
                        onSave = actions.editor::save
                    )

                    else -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "翻译设置",
                                fontSize = 20.sp,
                                lineHeight = 26.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            LlmHeaderTextAction(
                                label = "添加",
                                onClick = actions::addProfile
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(scrollState)
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 32.dp)
                ) {
                    when {
                        pickerPage == LlmSheetPage.PROVIDER_PICKER -> {
                            Spacer(Modifier.height(10.dp))
                            LlmProviderPickerPanel(
                                selectedProviderId = edit.draft.providerId,
                                onSelect = { providerId ->
                                    actions.editor.selectProvider(providerId)
                                    pickerPage = null
                                }
                            )
                        }

                        pickerPage == LlmSheetPage.MODEL_PICKER -> {
                            Spacer(Modifier.height(10.dp))
                            LlmModelPickerPanel(
                                state = edit,
                                actions = actions.editor,
                                onPicked = { pickerPage = null }
                            )
                        }

                        pickerPage == LlmSheetPage.ACTIVE_MODEL_PICKER -> {
                            Spacer(Modifier.height(10.dp))
                            LlmActiveModelPickerPanel(
                                providerId = state.llmSettings.providerId,
                                selectedModelId = state.llmSettings.model,
                                modelsState = state.models,
                                onFetchModels = actions::fetchActiveModels,
                                onSelectModel = actions::selectActiveModel,
                                onPicked = { pickerPage = null }
                            )
                        }

                        edit.isEditing -> {
                            Spacer(Modifier.height(10.dp))
                            LlmProfileEditor(
                                state = edit,
                                actions = actions.editor,
                                onOpenProviderPicker = { pickerPage = LlmSheetPage.PROVIDER_PICKER },
                                onOpenModelPicker = { pickerPage = LlmSheetPage.MODEL_PICKER },
                                showName = true,
                                showAutoTranslateNext = true
                            )
                        }

                        else -> {
                            Spacer(Modifier.height(2.dp))
                            LlmGroupSection(title = "服务商") {
                                LlmProfileList(
                                    profiles = state.profiles,
                                    activeProfileId = state.activeProfileId,
                                    onSelect = actions::switchProfile,
                                    onEdit = actions::editProfile,
                                    onDelete = null
                                )
                            }
                            Spacer(Modifier.height(16.dp))

                            // 同一服务商 + Key 下的全部模型直接切换，不再需要新建/添加配置
                            LlmGroupSection(title = "翻译模型") {
                                LlmActiveModelRow(
                                    providerId = state.llmSettings.providerId,
                                    selectedModelId = state.llmSettings.model,
                                    modelsState = state.models,
                                    onClick = {
                                        actions.reloadActiveModels()
                                        pickerPage = LlmSheetPage.ACTIVE_MODEL_PICKER
                                    }
                                )
                            }
                            Spacer(Modifier.height(16.dp))

                            LlmGroupSection(title = "翻译行为") {
                                val activeInfo = LlmProviderCatalog.findModel(
                                    state.llmSettings.providerId,
                                    state.llmSettings.model
                                )
                                val unknownReasoning = LlmProviderCatalog.isReasoningUnknown(activeInfo)
                                val choices = LlmProviderCatalog.reasoningChoices(activeInfo)
                                if (unknownReasoning) {
                                    LlmManualReasoningField(
                                        label = "翻译推理强度",
                                        value = state.llmSettings.reasoningEffortCustom,
                                        onValueChange = actions::updateActiveReasoningEffortCustom,
                                        choices = LlmProviderCatalog.manualReasoningChoicesFor(state.llmSettings.model)
                                    )
                                    LlmRowDivider()
                                    LlmManualReasoningField(
                                        label = "解释推理强度",
                                        value = state.llmSettings.explainReasoningEffortCustom,
                                        onValueChange = actions::updateActiveExplainReasoningEffortCustom,
                                        choices = LlmProviderCatalog.manualReasoningChoicesFor(state.llmSettings.model)
                                    )
                                } else if (choices.size > 1) {
                                    LlmChoiceRow(
                                        title = "翻译推理强度",
                                        choices = choices,
                                        selected = choiceOrDefault(choices, state.llmSettings.reasoningEffort),
                                        expanded = expandedReasoning == "translate",
                                        onExpandedChange = { open ->
                                            expandedReasoning = if (open) "translate" else null
                                        },
                                        onSelect = { effort ->
                                            actions.updateActiveReasoningEffort(effort)
                                            expandedReasoning = null
                                        }
                                    )
                                    LlmRowDivider()
                                    LlmChoiceRow(
                                        title = "解释推理强度",
                                        choices = choices,
                                        selected = choiceOrDefault(choices, state.llmSettings.explainReasoningEffort),
                                        expanded = expandedReasoning == "explain",
                                        onExpandedChange = { open ->
                                            expandedReasoning = if (open) "explain" else null
                                        },
                                        onSelect = { effort ->
                                            actions.updateActiveExplainReasoningEffort(effort)
                                            expandedReasoning = null
                                        }
                                    )
                                } else {
                                    LlmValueRow(
                                        title = "翻译推理强度",
                                        value = if (activeInfo?.reasoningSupported == false) "当前模型不支持"
                                        else "当前模型固定"
                                    )
                                }
                                LlmRowDivider()
                                LlmSwitchRow(
                                    title = "提前翻译下一章",
                                    checked = state.llmSettings.autoTranslateNext,
                                    onCheckedChange = actions::updateActiveAutoTranslateNext
                                )
                            }
                            Spacer(Modifier.height(16.dp))

                            LlmGroupCard {
                                LlmDisclosureRow(
                                    title = "翻译参数",
                                    expanded = paramsExpanded,
                                    onToggle = { paramsExpanded = !paramsExpanded }
                                )
                                AnimatedVisibility(visible = paramsExpanded) {
                                    Column {
                                        LlmRowDivider()
                                        LlmTranslationParams(
                                            contextWindow = state.llmSettings.contextWindow,
                                            chapterMaxChars = state.llmSettings.chapterMaxChars,
                                            maxOutputTokens = state.llmSettings.maxOutputTokens,
                                            temperature = state.llmSettings.temperature,
                                            topP = state.llmSettings.topP,
                                            onUpdateContextWindow = actions::updateActiveContextWindow,
                                            onUpdateChapterMaxChars = actions::updateActiveChapterMaxChars,
                                            onUpdateMaxOutputTokens = actions::updateActiveMaxOutputTokens,
                                            onUpdateTemperature = actions::updateActiveTemperature,
                                            onUpdateTopP = actions::updateActiveTopP
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun choiceOrDefault(choices: List<ReasoningEffort>, selected: ReasoningEffort): ReasoningEffort =
    if (selected in choices) selected else ReasoningEffort.DEFAULT

@Composable
private fun SheetPickerHeader(
    title: String,
    onBack: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LlmHeaderTextAction(
            label = "返回",
            onClick = onBack,
            leadingIcon = Icons.AutoMirrored.Filled.ArrowBack
        )
        Spacer(Modifier.width(2.dp))
        Text(
            title,
            fontSize = 17.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun SheetEditHeader(
    title: String,
    busy: Boolean,
    saving: Boolean,
    onBack: () -> Unit,
    onSave: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LlmHeaderTextAction(
            label = "返回",
            onClick = onBack,
            enabled = !busy,
            leadingIcon = Icons.AutoMirrored.Filled.ArrowBack
        )
        Spacer(Modifier.width(2.dp))
        Text(
            title,
            fontSize = 17.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        LlmHeaderTextAction(
            label = "保存",
            onClick = onSave,
            enabled = !busy,
            loading = saving
        )
    }
}
