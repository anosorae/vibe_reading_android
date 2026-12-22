package com.vibereading.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.domain.model.LlmModelInfo
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.LlmProviderCatalog
import com.vibereading.app.domain.model.LlmProviderCategory
import com.vibereading.app.domain.model.LlmProviderPreset
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.ui.reader.LlmEditState
import com.vibereading.app.ui.reader.LlmProviderModelsState
import com.vibereading.app.ui.theme.LocalIsDarkTheme
import java.util.Locale

/**
 * LLM 配置面板的共享组件（设置页与阅读器翻译设置弹层的唯一实现）。
 *
 * 视觉沿用 App 的 iOS 分组语言：卡片外分组小字、卡片内纯列表/字段行（48dp 起）、
 * 行尾对勾替代淡色选中底；服务商与模型选择走独立选择页（由宿主切换标题与返回），
 * 不再在表单里嵌套滚动展开。输入框用分组内联字段行，不再使用 M3 描边输入框。
 */

/** 编辑表单的全部回调（设置页与阅读器各自转发到同一个 LlmEditController 或 ViewModel）。 */
interface LlmEditorActions {
    fun updateName(value: String) {}
    fun updateApiKey(value: String)
    fun updateApiBase(value: String)
    fun updateModel(value: String)
    fun selectProvider(providerId: String)
    fun selectModel(modelId: String)
    fun fetchModels()
    fun updateContextWindow(value: Int)
    fun updateChapterMaxChars(value: Int)
    fun updateMaxOutputTokens(value: Int)
    fun updateReasoningEffort(effort: ReasoningEffort)
    fun updateExplainReasoningEffort(effort: ReasoningEffort)
    /** 未知模型手动填写推理强度字符串（空 = 默认）。 */
    fun updateReasoningEffortCustom(value: String) {}
    fun updateExplainReasoningEffortCustom(value: String) {}
    fun updateAutoTranslateNext(enabled: Boolean)
    fun updateTemperature(value: Float)
    fun updateTopP(value: Float)
    fun save()
    fun test()
}

/** 共享卡片的配色/阴影覆盖：阅读器暖纸弹层用哑光无阴影卡片，App 侧沿用 SoftCard 观感。 */
data class LlmCardPalette(
    val card: Color,
    val border: Color?,
    val shadowElevation: Dp
)

/** 由阅读器弹层提供暖纸卡片配色；App 侧为 null 时回落到 appCardColor()。 */
val LocalLlmCardStyle = compositionLocalOf<LlmCardPalette?> { null }

@Composable
private fun llmCardPalette(): LlmCardPalette {
    LocalLlmCardStyle.current?.let { return it }
    val dark = LocalIsDarkTheme.current
    return LlmCardPalette(
        card = appCardColor(),
        border = if (dark) MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f) else null,
        shadowElevation = if (dark) 0.dp else 8.dp
    )
}

/** 分组卡片：24dp 圆角，App 侧白卡/深色容器，阅读器弹层为暖纸哑光卡。 */
@Composable
fun LlmGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = llmCardPalette()
    val shape = RoundedCornerShape(AppLayout.CardCorner)
    val shadowModifier = if (palette.shadowElevation.value > 0f) {
        Modifier.shadow(
            elevation = palette.shadowElevation,
            shape = shape,
            ambientColor = Color.Black.copy(alpha = 0.05f),
            spotColor = Color.Black.copy(alpha = 0.08f)
        )
    } else {
        Modifier
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(shadowModifier),
        shape = shape,
        color = palette.card,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = palette.border?.let { BorderStroke(0.8.dp, it) }
    ) {
        Column(content = content)
    }
}

/** 分组区块：卡片外左上角小字 + 卡片。 */
@Composable
fun LlmGroupSection(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (title != null) {
            AppSectionCaption(
                title,
                modifier = Modifier.padding(start = 6.dp, top = 2.dp, bottom = 6.dp)
            )
        }
        LlmGroupCard(content = content)
    }
}

/** 卡片内通栏分隔线（左右内缩 16dp）。 */
@Composable
fun LlmRowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.6.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
    )
}

/** 顶栏文字动作（保存/返回/添加）：48dp 触控热区，主色 15.5sp 半粗体。 */
@Composable
fun LlmHeaderTextAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null
) {
    val tint = if (enabled) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled && !loading, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(15.dp),
                strokeWidth = 2.dp,
                color = tint
            )
            Spacer(Modifier.width(6.dp))
        } else if (leadingIcon != null) {
            Icon(leadingIcon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(2.dp))
        }
        Text(
            label,
            fontSize = 15.5.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1
        )
    }
}

/** 分组小字标题（保留旧公开名，设置页/阅读器统一用同一组件）。 */
@Composable
fun LlmSectionTitle(title: String) {
    AppSectionCaption(title)
}

/** 列表/表单里的轻量图标钮：48dp 触摸目标，视觉图标 18dp。 */
@Composable
private fun LlmRowIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(18.dp), tint = tint)
    }
}

/** 服务商首字徽标（圆角方形，按预设分类取主题容器色，不引入额外硬编码色）。 */
@Composable
private fun LlmProviderBadge(
    provider: LlmProviderPreset,
    modifier: Modifier = Modifier,
    size: Dp = 34.dp
) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (provider.category) {
        LlmProviderCategory.SUBSCRIPTION -> scheme.primaryContainer to scheme.onPrimaryContainer
        LlmProviderCategory.CHINA -> scheme.secondaryContainer to scheme.onSecondaryContainer
        LlmProviderCategory.GLOBAL -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        LlmProviderCategory.CUSTOM -> scheme.surfaceContainerHigh to scheme.onSurfaceVariant
    }
    val label = provider.name.trim().take(1).uppercase().ifEmpty { "?" }
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(container),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            fontSize = 14.5.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = content
        )
    }
}

/** 服务商列表：当前生效项用行尾主色对勾；副标题显示服务商 · 模型。 */
@Composable
fun LlmProfileList(
    profiles: List<LlmProfile>,
    activeProfileId: Long?,
    onSelect: (Long) -> Unit,
    onEdit: (Long) -> Unit,
    onDelete: ((Long) -> Unit)? = null
) {
    var pendingDelete by remember { mutableStateOf<LlmProfile?>(null) }
    Column(modifier = Modifier.fillMaxWidth()) {
        if (profiles.isEmpty()) {
            Text(
                "暂无服务商",
                fontSize = 15.5.sp,
                lineHeight = 20.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp)
            )
        }
        profiles.forEachIndexed { index, profile ->
            if (index > 0) {
                LlmRowDivider()
            }
            val isActive = profile.id == activeProfileId
            val provider = LlmProviderCatalog.provider(profile.providerId)
            val isCustomProvider = provider.category == LlmProviderCategory.CUSTOM
            val displayName = LlmProviderCatalog.profileDisplayName(profile.providerId, profile.name)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .selectable(
                        selected = isActive,
                        role = Role.RadioButton,
                        onClick = { onSelect(profile.id) }
                    )
                    .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LlmProviderBadge(provider)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        displayName,
                        fontSize = 16.sp,
                        lineHeight = 21.sp,
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        when {
                            isCustomProvider && profile.model.isNotBlank() -> "${provider.name} · ${profile.model}"
                            isCustomProvider -> provider.name
                            profile.model.isBlank() -> provider.name
                            else -> profile.model
                        },
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                    if (isActive) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = "当前使用",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                LlmRowIconButton(
                    icon = Icons.Filled.Edit,
                    contentDescription = "编辑",
                    onClick = { onEdit(profile.id) }
                )
                if (onDelete != null && profiles.size > 1) {
                    LlmRowIconButton(
                        icon = Icons.Filled.Delete,
                        contentDescription = "删除",
                        onClick = { pendingDelete = profile },
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
                    )
                }
            }
        }
    }

    pendingDelete?.let { profile ->
        val displayName = LlmProviderCatalog.profileDisplayName(profile.providerId, profile.name)
        val message = if (profile.id == activeProfileId) {
            "确定删除「$displayName」吗？它是当前使用的服务商，删除后会自动切换到其他服务商。"
        } else {
            "确定删除「$displayName」吗？删除后无法恢复。"
        }
        AppAlertDialog(
            title = "删除服务商",
            message = message,
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                pendingDelete = null
                onDelete?.invoke(profile.id)
            },
            onDismissRequest = { pendingDelete = null }
        )
    }
}

/**
 * 完整配置编辑表单（设置页二级页与阅读器翻译设置弹层共用）：
 * 配置（名称/服务商/模型）/ 连接凭证（API Key/API Base）/ 翻译行为（推理强度/预译）/
 * 上下文与输出 / 高级参数折叠 / 测试连接卡。保存按钮由宿主固定在顶栏或弹层编辑栏。
 * 服务商与模型选择由宿主承接 [onOpenProviderPicker] / [onOpenModelPicker] 并在选择页复用面板。
 */
@Composable
fun LlmProfileEditor(
    state: LlmEditState,
    actions: LlmEditorActions,
    onOpenProviderPicker: () -> Unit,
    onOpenModelPicker: () -> Unit,
    modifier: Modifier = Modifier,
    resetKey: Any? = state.sessionId,
    showName: Boolean = true,
    showAutoTranslateNext: Boolean = true
) {
    val draft = state.draft
    val preset = LlmProviderCatalog.provider(draft.providerId)
    val modelInfo = state.modelInfoFor()
    val reasoningChoices = LlmProviderCatalog.reasoningChoices(modelInfo)
    var showApiKey by remember(resetKey) { mutableStateOf(false) }
    var advancedExpanded by remember(resetKey) { mutableStateOf(false) }
    var expandedReasoning by remember(resetKey) { mutableStateOf<ReasoningKind?>(null) }
    val busy = state.isSaving || state.isTesting

    val baseFieldError = state.saveError?.takeIf { it == "API Base 需为 http(s) 地址" }
    val modelFieldError = state.saveError?.takeIf { it == "请填写模型名称" }
    val genericSaveError = state.saveError?.takeIf {
        it != "API Base 需为 http(s) 地址" && it != "请填写模型名称"
    }
    val modelError = modelFieldError ?: state.modelsError?.takeIf { it.isNotBlank() }
    val modelName = draft.model.trim()
    val displayModelName = modelInfo?.name?.takeIf { it.isNotBlank() && it != modelName }
    val availableModels = remember(state.remoteModels, preset.id) {
        state.remoteModels.ifEmpty { preset.models }
    }
    val modelSupporting = when {
        modelName.isEmpty() -> "点按选择模型，或获取服务商模型列表"
        else -> buildList {
            displayModelName?.let { add(it) }
            if (availableModels.isNotEmpty()) add("共 ${availableModels.size} 个模型可选")
        }.joinToString(" · ").ifEmpty { "点按选择或搜索模型" }
    }
    val providerSupporting = buildList {
        add(preset.category.label)
        preset.description.takeIf { it.isNotBlank() }?.let { add(it) }
    }.joinToString(" · ")
    // 新建配置页只负责连接服务商并选择初始模型；翻译行为与高级参数属于运行时翻译设置，
    // 不在首次添加服务商时打扰用户（编辑已有配置时才展示；测试连接落库后仍保持隐藏）。
    // 例外：模型推理元数据无法确定时，新建页也允许手动填写推理强度原值。
    val newProfileSession = state.isNewProfile || state.startedAsNew
    val showTranslationBehavior = !newProfileSession
    val reasoningUnknown = LlmProviderCatalog.isReasoningUnknown(modelInfo)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // ── 配置：内置服务商直接用服务商名；自定义服务商可直接修改服务商名称 ──
        LlmGroupCard {
            if (showName && preset.category == LlmProviderCategory.CUSTOM) {
                LlmFieldRow(
                    label = "服务商名称",
                    value = draft.name,
                    onValueChange = actions::updateName,
                    placeholder = "自定义服务商名称",
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    trailingIcon = {
                        LlmHeaderTextAction(label = "更换", onClick = onOpenProviderPicker)
                    },
                    supporting = providerSupporting
                )
                LlmRowDivider()
            } else {
                LlmNavInfoRow(
                    label = "服务商",
                    value = preset.name,
                    supporting = providerSupporting,
                    onClick = onOpenProviderPicker
                )
                LlmRowDivider()
            }
            LlmNavInfoRow(
                label = "模型",
                value = modelName.ifEmpty { "未选择" },
                supporting = modelSupporting,
                onClick = onOpenModelPicker,
                trailing = if (state.isFetchingModels) {
                    {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else null
            )
            if (modelError != null) {
                LlmInlineErrorRow(modelError)
            }
        }

        // ── 连接凭证 ──
        LlmGroupSection(title = "连接凭证") {
            LlmFieldRow(
                label = "API Key",
                value = draft.apiKey,
                onValueChange = actions::updateApiKey,
                placeholder = "填写服务商 API Key",
                visualTransformation = if (showApiKey) VisualTransformation.None
                else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Next
                ),
                trailingIcon = {
                    LlmRowIconButton(
                        icon = if (showApiKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (showApiKey) "隐藏 API Key" else "显示 API Key",
                        onClick = { showApiKey = !showApiKey }
                    )
                }
            )
            LlmRowDivider()
            LlmFieldRow(
                label = "API Base URL",
                value = draft.apiBase,
                onValueChange = actions::updateApiBase,
                placeholder = preset.defaultApiBase,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done
                ),
                error = baseFieldError
            )
        }

        // ── 翻译行为（仅编辑已有配置时展示；新建配置页不出现） ──
        if (showTranslationBehavior) {
            LlmGroupSection(title = "翻译行为") {
                if (reasoningUnknown) {
                    // 无法确定模型支持的档位时不猜测，允许手动填写推理强度原值
                    LlmManualReasoningField(
                        label = "翻译推理强度",
                        value = draft.reasoningEffortCustom,
                        onValueChange = actions::updateReasoningEffortCustom,
                        choices = LlmProviderCatalog.manualReasoningChoicesFor(draft.model)
                    )
                    LlmRowDivider()
                    LlmManualReasoningField(
                        label = "解释推理强度",
                        value = draft.explainReasoningEffortCustom,
                        onValueChange = actions::updateExplainReasoningEffortCustom,
                        choices = LlmProviderCatalog.manualReasoningChoicesFor(draft.model)
                    )
                    if (showAutoTranslateNext) {
                        LlmRowDivider()
                    }
                } else if (reasoningChoices.size > 1) {
                    LlmChoiceRow(
                        title = "翻译推理强度",
                        choices = reasoningChoices,
                        selected = normalizedChoice(reasoningChoices, draft.reasoningEffort),
                        expanded = expandedReasoning == ReasoningKind.TRANSLATE,
                        onExpandedChange = { open ->
                            expandedReasoning = if (open) ReasoningKind.TRANSLATE else null
                        },
                        onSelect = { effort ->
                            actions.updateReasoningEffort(effort)
                            expandedReasoning = null
                        }
                    )
                    LlmRowDivider()
                    LlmChoiceRow(
                        title = "解释推理强度",
                        choices = reasoningChoices,
                        selected = normalizedChoice(reasoningChoices, draft.explainReasoningEffort),
                        expanded = expandedReasoning == ReasoningKind.EXPLAIN,
                        onExpandedChange = { open ->
                            expandedReasoning = if (open) ReasoningKind.EXPLAIN else null
                        },
                        onSelect = { effort ->
                            actions.updateExplainReasoningEffort(effort)
                            expandedReasoning = null
                        }
                    )
                    if (showAutoTranslateNext) {
                        LlmRowDivider()
                    }
                } else {
                    LlmValueRow(
                        title = "翻译推理强度",
                        value = if (modelInfo?.reasoningSupported == false) "当前模型不支持" else "当前模型固定"
                    )
                    LlmRowDivider()
                    LlmValueRow(
                        title = "解释推理强度",
                        value = if (modelInfo?.reasoningSupported == false) "当前模型不支持" else "当前模型固定"
                    )
                    if (showAutoTranslateNext) {
                        LlmRowDivider()
                    }
                }
                if (showAutoTranslateNext) {
                    LlmSwitchRow(
                        title = "提前翻译下一章",
                        checked = draft.autoTranslateNext,
                        onCheckedChange = actions::updateAutoTranslateNext
                    )
                }
            }
        }

        if (newProfileSession && reasoningUnknown) {
            // 新建服务商且模型推理元数据无法确定：允许在添加时手动填写推理强度原值
            LlmGroupSection(title = "翻译行为") {
                LlmManualReasoningField(
                    label = "翻译推理强度",
                    value = draft.reasoningEffortCustom,
                    onValueChange = actions::updateReasoningEffortCustom,
                    choices = LlmProviderCatalog.manualReasoningChoicesFor(draft.model)
                )
                LlmRowDivider()
                LlmManualReasoningField(
                    label = "解释推理强度",
                    value = draft.explainReasoningEffortCustom,
                    onValueChange = actions::updateExplainReasoningEffortCustom,
                    choices = LlmProviderCatalog.manualReasoningChoicesFor(draft.model)
                )
            }
        }

        // ── 上下文与输出 ──
        LlmGroupSection(title = "上下文与输出") {
            LlmIntStepperRow(
                title = "上下文窗口",
                value = draft.contextWindow,
                range = CONTEXT_WINDOW_RANGE,
                step = 4096,
                fieldWidth = 72.dp,
                onValueChange = actions::updateContextWindow
            )
            LlmRowDivider()
            LlmIntStepperRow(
                title = "最大输出 Token",
                value = draft.maxOutputTokens,
                range = MAX_OUTPUT_TOKENS_RANGE,
                step = 1024,
                fieldWidth = 72.dp,
                onValueChange = actions::updateMaxOutputTokens
            )
        }

        // ── 高级参数（折叠卡；仅编辑已有配置时展示，新建配置页不出现） ──
        if (showTranslationBehavior) {
            LlmGroupCard {
                LlmDisclosureRow(
                    title = "高级参数",
                    expanded = advancedExpanded,
                    onToggle = { advancedExpanded = !advancedExpanded }
                )
                AnimatedVisibility(visible = advancedExpanded) {
                    Column {
                        LlmRowDivider()
                        LlmIntStepperRow(
                            title = "单章字符上限",
                            value = draft.chapterMaxChars,
                            range = CHAPTER_MAX_CHARS_RANGE,
                            step = 1000,
                            fieldWidth = 72.dp,
                            onValueChange = actions::updateChapterMaxChars
                        )
                        LlmRowDivider()
                        LlmFloatStepperRow(
                            title = "采样温度",
                            value = draft.temperature,
                            range = TEMPERATURE_RANGE,
                            step = DECIMAL_PARAM_STEP,
                            fieldWidth = 52.dp,
                            onValueChange = actions::updateTemperature
                        )
                        LlmRowDivider()
                        LlmFloatStepperRow(
                            title = "Top P",
                            value = draft.topP,
                            range = TOP_P_RANGE,
                            step = DECIMAL_PARAM_STEP,
                            fieldWidth = 52.dp,
                            onValueChange = actions::updateTopP
                        )
                    }
                }
            }
        }

        // ── 测试连接 ──
        LlmGroupCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(enabled = !busy, role = Role.Button, onClick = actions::test)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = if (busy) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "测试连接",
                    fontSize = 16.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (busy) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                if (state.isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "测试中…",
                        fontSize = 13.5.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            state.testResult?.let { result ->
                LlmRowDivider()
                val success = state.testSuccess == true
                LlmStatusRow(
                    success = success,
                    title = if (success) "连接成功" else "连接失败",
                    message = result.takeIf { it.isNotBlank() && it != (if (success) "连接成功" else "连接失败") }
                )
            }
            if (!genericSaveError.isNullOrBlank()) {
                LlmRowDivider()
                LlmStatusRow(success = false, title = "保存失败", message = genericSaveError)
            }
        }
    }
}

private enum class ReasoningKind { TRANSLATE, EXPLAIN }

private fun normalizedChoice(choices: List<ReasoningEffort>, selected: ReasoningEffort): ReasoningEffort =
    if (selected in choices) selected else ReasoningEffort.DEFAULT

/** 配置行信息：小标签在上、主值 16sp 半粗体、可选数据副行，行尾箭头/自定义尾部。 */
@Composable
private fun LlmNavInfoRow(
    label: String,
    value: String,
    supporting: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "$label：$value" }
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(2.dp))
            Text(
                value,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!supporting.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    supporting,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        if (trailing != null) {
            trailing()
            Spacer(Modifier.width(4.dp))
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * 未知模型的推理强度行（元数据无法确定，不猜测模型真实档位）：
 * 展开提供模型名族推断档位或通用档位单选（含「关闭」「开启」与标准档位），并保留「自定义…」原值输入。
 */
@Composable
fun LlmManualReasoningField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    choices: List<ReasoningEffort> = LlmProviderCatalog.manualReasoningChoices
) {
    var expanded by remember { mutableStateOf(false) }
    var customExpanded by remember { mutableStateOf(false) }
    val matched = ReasoningEffort.fromInput(value)
    val trimmed = value.trim()
    val customSelected = trimmed.isNotEmpty() && matched == null
    val displayLabel = ReasoningEffort.displayLabel(value)
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded || customExpanded) 90f else 0f,
        label = "llmManualReasoningChevron"
    )
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) {
                    if (customExpanded) {
                        customExpanded = false
                    } else {
                        expanded = !expanded
                    }
                }
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                displayLabel,
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = if (expanded || customExpanded) "收起" else "展开",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                modifier = Modifier
                    .rotate(chevronRotation)
                    .size(18.dp)
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                choices.forEachIndexed { index, effort ->
                    if (index > 0) {
                        LlmRowDivider()
                    }
                    val isSelected = when {
                        trimmed.isEmpty() -> effort == ReasoningEffort.DEFAULT
                        else -> matched == effort
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(
                                selected = isSelected,
                                role = Role.RadioButton,
                                onClick = {
                                    onValueChange(if (effort == ReasoningEffort.DEFAULT) "" else effort.value)
                                    expanded = false
                                    customExpanded = false
                                }
                            )
                            .padding(start = 24.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            effort.label,
                            fontSize = 15.5.sp,
                            lineHeight = 20.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                            if (isSelected) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = "已选择",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                LlmRowDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = customSelected,
                            role = Role.RadioButton,
                            onClick = {
                                expanded = false
                                customExpanded = true
                            }
                        )
                        .padding(start = 24.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "自定义…",
                        fontSize = 15.5.sp,
                        lineHeight = 20.sp,
                        fontWeight = if (customSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                        if (customSelected) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = "已选择",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
        AnimatedVisibility(visible = customExpanded) {
            LlmFieldRow(
                label = "$label（自定义原值）",
                value = value,
                onValueChange = onValueChange,
                placeholder = "留空为默认，如 none / low / xhigh",
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Next
                ),
                supporting = "none / off 关闭思考；也可填 minimal / low / medium / high / xhigh / max 等服务商原值",
                supportingMaxLines = 2
            )
        }
    }
}

/** 分组内联输入行：小标签 + 16sp 输入值 + 可选尾部 48dp 图标/动态错误行（无描边输入框）。 */
@Composable
fun LlmFieldRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
    supporting: String? = null,
    supportingMaxLines: Int = 1,
    error: String? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val focusManager = LocalFocusManager.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = 16.dp,
                end = if (trailingIcon != null) 4.dp else 16.dp,
                top = 8.dp,
                bottom = 9.dp
            )
    ) {
        Text(
            label,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            color = if (focused) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f)) {
                if (value.isEmpty() && placeholder.isNotBlank()) {
                    Text(
                        placeholder,
                        fontSize = 16.sp,
                        lineHeight = 21.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = label },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        lineHeight = 21.sp
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = keyboardOptions,
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    visualTransformation = visualTransformation,
                    interactionSource = interactionSource
                )
            }
            trailingIcon?.invoke()
        }
        if (!supporting.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                supporting,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = supportingMaxLines,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!error.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            LlmInlineErrorText(error)
        }
    }
}

@Composable
private fun LlmInlineErrorText(message: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            message,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.error
        )
    }
}

/** 卡片内动态错误行（模型获取失败等）：仅出错时出现。 */
@Composable
private fun LlmInlineErrorRow(message: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LlmInlineErrorText(message)
    }
}

/** 纯信息行（单档/不支持推理时展示状态）。 */
@Composable
fun LlmValueRow(
    title: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            fontSize = 16.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            value,
            fontSize = 13.5.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 推理强度选择行：值行 + 行内单选展开（对勾表示选中，不铺淡色选中底）。 */
@Composable
fun LlmChoiceRow(
    title: String,
    choices: List<ReasoningEffort>,
    selected: ReasoningEffort,
    onSelect: (ReasoningEffort) -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    onExpandedChange: ((Boolean) -> Unit)? = null
) {
    var localExpanded by remember { mutableStateOf(false) }
    val isExpanded = if (onExpandedChange != null) expanded else localExpanded
    val setExpanded: (Boolean) -> Unit = { next ->
        if (onExpandedChange != null) onExpandedChange(next) else localExpanded = next
    }
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 90f else 0f,
        label = "llmChoiceChevron"
    )
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) { setExpanded(!isExpanded) }
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                title,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                selected.label,
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = if (isExpanded) "收起" else "展开",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                modifier = Modifier
                    .rotate(chevronRotation)
                    .size(18.dp)
            )
        }
        AnimatedVisibility(visible = isExpanded) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                choices.forEachIndexed { index, effort ->
                    if (index > 0) {
                        LlmRowDivider()
                    }
                    val isSelected = effort == selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(
                                selected = isSelected,
                                role = Role.RadioButton,
                                onClick = {
                                    onSelect(effort)
                                    setExpanded(false)
                                }
                            )
                            .padding(start = 24.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            effort.label,
                            fontSize = 15.5.sp,
                            lineHeight = 20.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                            if (isSelected) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = "已选择",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 折叠区标题行（高级参数/翻译参数）：48dp 可点行 + 旋转箭头。 */
@Composable
fun LlmDisclosureRow(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        label = "llmDisclosureChevron"
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            fontSize = 16.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = if (expanded) "收起" else "展开",
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            modifier = Modifier
                .rotate(chevronRotation)
                .size(18.dp)
        )
    }
}

/**
 * 开关行：16sp 标题 + 整行可切换；可选 description 仅在未来确有需要时使用，
 * LLM 表单内不挂常驻说明小字。
 */
@Composable
fun LlmSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    description: String? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(horizontal = 16.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!description.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    description,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        AppSwitch(checked = checked, onCheckedChange = null)
    }
}

/** 步进器行：标题（16sp，最多两行）+ 右侧步进胶囊，无常驻范围说明。 */
@Composable
private fun LlmStepperParamRow(
    title: String,
    trailing: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            fontSize = 16.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(8.dp))
        trailing()
    }
}

@Composable
private fun LlmIntStepperRow(
    title: String,
    value: Int,
    range: IntRange,
    step: Int,
    onValueChange: (Int) -> Unit,
    fieldWidth: Dp = 72.dp
) {
    LlmStepperParamRow(title) {
        StepperValueInput(
            value = value,
            range = range,
            step = step,
            onValueChange = onValueChange,
            label = title,
            fieldWidth = fieldWidth
        )
    }
}

@Composable
private fun LlmFloatStepperRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    onValueChange: (Float) -> Unit,
    fieldWidth: Dp = 52.dp
) {
    LlmStepperParamRow(title) {
        StepperValueInput(
            value = value,
            range = range,
            step = step,
            onValueChange = onValueChange,
            label = title,
            fieldWidth = fieldWidth
        )
    }
}

/** 上下文与输出两行（设置「翻译参数」二级页与阅读器翻译参数折叠卡共用）。 */
@Composable
fun LlmContextOutputParams(
    contextWindow: Int,
    maxOutputTokens: Int,
    onUpdateContextWindow: (Int) -> Unit,
    onUpdateMaxOutputTokens: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        LlmIntStepperRow(
            title = "上下文窗口",
            value = contextWindow,
            range = CONTEXT_WINDOW_RANGE,
            step = 4096,
            fieldWidth = 72.dp,
            onValueChange = onUpdateContextWindow
        )
        LlmRowDivider()
        LlmIntStepperRow(
            title = "最大输出 Token",
            value = maxOutputTokens,
            range = MAX_OUTPUT_TOKENS_RANGE,
            step = 1024,
            fieldWidth = 72.dp,
            onValueChange = onUpdateMaxOutputTokens
        )
    }
}

/** 高级参数三行（单章字符上限/采样温度/Top P）。 */
@Composable
fun LlmAdvancedParams(
    chapterMaxChars: Int,
    temperature: Float,
    topP: Float,
    onUpdateChapterMaxChars: (Int) -> Unit,
    onUpdateTemperature: (Float) -> Unit,
    onUpdateTopP: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        LlmIntStepperRow(
            title = "单章字符上限",
            value = chapterMaxChars,
            range = CHAPTER_MAX_CHARS_RANGE,
            step = 1000,
            fieldWidth = 72.dp,
            onValueChange = onUpdateChapterMaxChars
        )
        LlmRowDivider()
        LlmFloatStepperRow(
            title = "采样温度",
            value = temperature,
            range = TEMPERATURE_RANGE,
            step = DECIMAL_PARAM_STEP,
            fieldWidth = 52.dp,
            onValueChange = onUpdateTemperature
        )
        LlmRowDivider()
        LlmFloatStepperRow(
            title = "Top P",
            value = topP,
            range = TOP_P_RANGE,
            step = DECIMAL_PARAM_STEP,
            fieldWidth = 52.dp,
            onValueChange = onUpdateTopP
        )
    }
}

/** 翻译参数五行（阅读器翻译设置弹层的「翻译参数」折叠卡用）。 */
@Composable
fun LlmTranslationParams(
    contextWindow: Int,
    chapterMaxChars: Int,
    maxOutputTokens: Int,
    temperature: Float,
    topP: Float,
    onUpdateContextWindow: (Int) -> Unit,
    onUpdateChapterMaxChars: (Int) -> Unit,
    onUpdateMaxOutputTokens: (Int) -> Unit,
    onUpdateTemperature: (Float) -> Unit,
    onUpdateTopP: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        LlmContextOutputParams(
            contextWindow = contextWindow,
            maxOutputTokens = maxOutputTokens,
            onUpdateContextWindow = onUpdateContextWindow,
            onUpdateMaxOutputTokens = onUpdateMaxOutputTokens
        )
        LlmRowDivider()
        LlmAdvancedParams(
            chapterMaxChars = chapterMaxChars,
            temperature = temperature,
            topP = topP,
            onUpdateChapterMaxChars = onUpdateChapterMaxChars,
            onUpdateTemperature = onUpdateTemperature,
            onUpdateTopP = onUpdateTopP
        )
    }
}

/** 服务商选择页内容：按分类分组卡片 + 行尾对勾，由宿主提供标题栏与返回。 */
@Composable
fun LlmProviderPickerPanel(
    selectedProviderId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        LlmProviderCategory.entries.forEach { category ->
            val providers = LlmProviderCatalog.providersIn(category)
            if (providers.isNotEmpty()) {
                LlmGroupSection(title = category.label) {
                    providers.forEachIndexed { index, provider ->
                        if (index > 0) {
                            LlmRowDivider()
                        }
                        val selected = provider.id == selectedProviderId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = { onSelect(provider.id) }
                                )
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LlmProviderBadge(provider, size = 32.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    provider.name,
                                    fontSize = 16.sp,
                                    lineHeight = 21.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (provider.description.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        provider.description,
                                        fontSize = 12.5.sp,
                                        lineHeight = 17.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                                if (selected) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = "已选择",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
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

/** 搜索胶囊：48dp 高、填充容器色、无描边，搜索或直接输入自定义模型 ID。 */
@Composable
private fun LlmSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "搜索模型或输入模型 ID"
) {
    Surface(
        modifier = modifier.fillMaxWidth().height(48.dp),
        shape = AppControlShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text(
                        placeholder,
                        fontSize = 15.5.sp,
                        lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "搜索模型" },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.5.sp,
                        lineHeight = 20.sp
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
                )
            }
            if (value.isNotEmpty()) {
                LlmRowIconButton(
                    icon = Icons.Filled.Close,
                    contentDescription = "清空搜索",
                    onClick = { onValueChange("") }
                )
            }
        }
    }
}

/**
 * 当前服务商模型快捷入口：一个服务商 + Key 后，其下全部模型都可直接切换，
 * 不再需要新建/添加配置。点击由宿主打开 [LlmActiveModelPickerPanel]。
 */
@Composable
fun LlmActiveModelRow(
    providerId: String,
    selectedModelId: String,
    modelsState: LlmProviderModelsState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val preset = LlmProviderCatalog.provider(providerId)
    val models = remember(modelsState.models, preset.id) {
        modelsState.models.ifEmpty { preset.models }
    }
    val info = models.firstOrNull { it.id == selectedModelId }
        ?: LlmProviderCatalog.findModel(providerId, selectedModelId)
    val displayName = info?.name?.takeIf { it.isNotBlank() }
        ?: selectedModelId.ifBlank { "未选择模型" }
    val supporting = buildList {
        add(preset.name)
        if (models.isNotEmpty()) add("共 ${models.size} 个模型可直接切换")
        else add("点按获取模型")
    }.joinToString(" · ")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "翻译模型：$selectedModelId" }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LlmProviderBadge(preset)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "当前模型",
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(2.dp))
            Text(
                displayName,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                supporting,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (modelsState.isFetching) {
            Spacer(Modifier.width(8.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            modifier = Modifier.size(18.dp)
        )
    }
}

/** 模型选择页内容：搜索、获取模型、自定义模型 ID 与模型列表（分组卡片，无嵌套滚动）。 */
@Composable
fun LlmModelPickerPanel(
    state: LlmEditState,
    actions: LlmEditorActions,
    onPicked: () -> Unit,
    modifier: Modifier = Modifier
) {
    val draft = state.draft
    val preset = LlmProviderCatalog.provider(draft.providerId)
    val availableModels = remember(state.remoteModels, preset.id) {
        state.remoteModels.ifEmpty { preset.models }
    }
    LlmModelPickerContent(
        selectedModelId = draft.model,
        models = availableModels,
        hasRemoteModels = state.remoteModels.isNotEmpty(),
        remoteCount = state.remoteModels.size,
        isFetchingModels = state.isFetchingModels,
        modelsError = state.modelsError,
        onFetchModels = actions::fetchModels,
        onSelectModelId = actions::selectModel,
        onPicked = onPicked,
        resetKey = state.sessionId,
        modifier = modifier
    )
}

/** 活跃服务商模型选择页：列出该服务商全部可用模型（缓存/目录 + 远程刷新），选中即直接切换。 */
@Composable
fun LlmActiveModelPickerPanel(
    providerId: String,
    selectedModelId: String,
    modelsState: LlmProviderModelsState,
    onFetchModels: () -> Unit,
    onSelectModel: (LlmModelInfo) -> Unit,
    onPicked: () -> Unit,
    modifier: Modifier = Modifier
) {
    val preset = LlmProviderCatalog.provider(providerId)
    val availableModels = remember(modelsState.models, preset.id) {
        modelsState.models.ifEmpty { preset.models }
    }
    LlmModelPickerContent(
        selectedModelId = selectedModelId,
        models = availableModels,
        hasRemoteModels = modelsState.hasRemoteModels,
        remoteCount = modelsState.models.size,
        isFetchingModels = modelsState.isFetching,
        modelsError = modelsState.error,
        onFetchModels = onFetchModels,
        onSelectModelId = { id ->
            val info = availableModels.firstOrNull { it.id == id }
                ?: LlmProviderCatalog.findModel(providerId, id)
                ?: LlmModelInfo(id = id, name = id)
            onSelectModel(info)
        },
        onPicked = onPicked,
        resetKey = "${modelsState.providerId}|${modelsState.apiBase}",
        modifier = modifier
    )
}

@Composable
private fun LlmModelPickerContent(
    selectedModelId: String,
    models: List<LlmModelInfo>,
    hasRemoteModels: Boolean,
    remoteCount: Int,
    isFetchingModels: Boolean,
    modelsError: String?,
    onFetchModels: () -> Unit,
    onSelectModelId: (String) -> Unit,
    onPicked: () -> Unit,
    resetKey: Any?,
    modifier: Modifier = Modifier
) {
    var query by remember(resetKey) { mutableStateOf("") }
    val trimmedQuery = query.trim()
    val filtered = remember(models, trimmedQuery) {
        if (trimmedQuery.isEmpty()) models
        else models.filter {
            it.id.contains(trimmedQuery, ignoreCase = true) ||
                it.name.contains(trimmedQuery, ignoreCase = true)
        }
    }
    val showCustom = trimmedQuery.isNotEmpty() &&
        models.none { it.id.equals(trimmedQuery, ignoreCase = true) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        LlmSearchField(
            value = query,
            onValueChange = { query = it }
        )

        LlmGroupCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(
                        enabled = !isFetchingModels,
                        role = Role.Button,
                        onClick = onFetchModels
                    )
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    if (hasRemoteModels) "重新获取模型" else "获取模型",
                    fontSize = 16.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                if (isFetchingModels) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "获取中…",
                        fontSize = 13.5.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (hasRemoteModels) {
                    Text(
                        "已获取 $remoteCount 个",
                        fontSize = 13.5.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            modelsError?.takeIf { it.isNotBlank() }?.let { error ->
                LlmRowDivider()
                LlmStatusRow(success = false, title = "获取模型失败", message = error)
            }
        }

        if (showCustom) {
            LlmGroupCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable(role = Role.Button) {
                            onSelectModelId(trimmedQuery)
                            onPicked()
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "使用自定义模型「$trimmedQuery」",
                        fontSize = 15.5.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (filtered.isEmpty() && !showCustom) {
            Text(
                "没有匹配的模型",
                fontSize = 15.5.sp,
                lineHeight = 20.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
            )
        } else if (filtered.isNotEmpty()) {
            LlmGroupSection(title = "模型（${filtered.size}）") {
                filtered.forEachIndexed { index, model ->
                    if (index > 0) {
                        LlmRowDivider()
                    }
                    val selected = model.id == selectedModelId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = {
                                    onSelectModelId(model.id)
                                    onPicked()
                                }
                            )
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                model.name.ifBlank { model.id },
                                fontSize = 16.sp,
                                lineHeight = 21.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val meta = modelMetaLine(model)
                            if (meta.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    meta,
                                    fontSize = 12.5.sp,
                                    lineHeight = 17.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                            if (selected) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = "已选择",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 连接测试/获取模型的状态行：18dp 图标 + 标题 + 可选消息。 */
@Composable
private fun LlmStatusRow(
    success: Boolean,
    title: String,
    message: String?
) {
    val tint = if (success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            if (success) Icons.Filled.CheckCircle else Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.padding(top = 1.dp).size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 15.5.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                color = tint
            )
            if (!message.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    message,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun modelMetaLine(model: LlmModelInfo): String {
    val parts = mutableListOf<String>()
    if (model.id != model.name && model.name.isNotBlank()) parts.add(model.id)
    model.contextWindow?.let { parts.add("上下文 ${formatTokenCount(it)}") }
    model.maxOutputTokens?.let { parts.add("输出 ${formatTokenCount(it)}") }
    model.reasoningSupported?.let {
        if (it) parts.add(if (model.efforts.isEmpty()) "可推理" else "推理 ${model.efforts.size} 档")
    }
    return parts.joinToString(" · ")
}

internal fun formatTokenCount(tokens: Int): String {
    if (tokens >= 1_000_000) {
        val value = tokens / 1_000_000.0
        return if (tokens % 1_000_000 == 0) "${tokens / 1_000_000}M"
        else String.format(Locale.US, "%.1fM", value)
    }
    if (tokens >= 1000) {
        val value = tokens / 1000.0
        return if (tokens % 1000 == 0) "${tokens / 1000}K"
        else String.format(Locale.US, "%.1fK", value)
    }
    return tokens.toString()
}
