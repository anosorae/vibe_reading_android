package com.vibereading.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.domain.model.LlmModelInfo
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.LlmProviderCatalog
import com.vibereading.app.domain.model.LlmProviderCategory
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.ui.reader.LlmEditState
import java.util.Locale

/**
 * LLM 配置面板的共享组件（设置页与阅读器翻译设置抽屉的唯一实现）。
 *
 * - 列表 / 完整编辑表单（服务商预设、BYOK、拉取模型、推理强度、上下文配置、保存/测试）
 * - 连接测试结果条、开关行、推理强度选择器与翻译参数步进器。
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
    fun updateAutoTranslateNext(enabled: Boolean)
    fun updateTemperature(value: Float)
    fun updateTopP(value: Float)
    fun save()
    fun test()
}

/** 区块标题：与「设置」页卡片上方分组小字共用同一组件。 */
@Composable
fun LlmSectionTitle(title: String) {
    AppSectionCaption(title)
}

/** 连接测试结果条（成功/失败两态）。 */
@Composable
fun LlmTestResultBanner(testResult: String, testSuccess: Boolean?) {
    val success = testSuccess == true
    val message = testResult.ifBlank { if (success) "连接成功" else "连接测试失败" }
    Surface(
        shape = AppControlShape,
        color = if (success) MaterialTheme.colorScheme.secondaryContainer
        else MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (success) "✓ 连接成功" else "✗ 连接失败",
                fontWeight = FontWeight.SemiBold,
                color = if (success) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onErrorContainer,
                maxLines = 1
            )
            Spacer(Modifier.width(8.dp))
            Text(
                message,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = if (success) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/** 保存/校验失败提示条：与连接测试结果分开呈现。 */
@Composable
private fun LlmErrorBanner(message: String) {
    Surface(
        shape = AppControlShape,
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            message,
            modifier = Modifier.padding(12.dp),
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onErrorContainer
        )
    }
}

/** 配置档案列表（设置页与阅读器共用）：当前档案用左侧对勾表达；副标题显示服务商 · 模型。 */
@Composable
fun LlmProfileList(
    profiles: List<LlmProfile>,
    activeProfileId: Long?,
    onSelect: (Long) -> Unit,
    onEdit: (Long) -> Unit,
    onDelete: ((Long) -> Unit)? = null,
    onAdd: (() -> Unit)? = null
) {
    var pendingDelete by remember { mutableStateOf<LlmProfile?>(null) }
    Column(modifier = Modifier.fillMaxWidth()) {
        profiles.forEachIndexed { index, profile ->
            if (index > 0) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    thickness = 0.6.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
                )
            }
            val isActive = profile.id == activeProfileId
            val providerName = LlmProviderCatalog.provider(profile.providerId).name
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(
                        selected = isActive,
                        role = Role.RadioButton,
                        onClick = { onSelect(profile.id) }
                    )
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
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
                Spacer(Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        profile.name.ifEmpty { "未命名" },
                        fontSize = 16.sp,
                        lineHeight = 21.sp,
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (profile.model.isBlank()) providerName else "$providerName · ${profile.model}",
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(6.dp))
                PanelIconButton(
                    icon = Icons.Filled.Edit,
                    contentDescription = "编辑",
                    onClick = { onEdit(profile.id) }
                )
                if (onDelete != null && profiles.size > 1) {
                    PanelIconButton(
                        icon = Icons.Filled.Delete,
                        contentDescription = "删除",
                        onClick = { pendingDelete = profile },
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                    )
                }
            }
        }

        if (onAdd != null) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                thickness = 0.6.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
            )
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                Surface(
                    onClick = onAdd,
                    modifier = Modifier.fillMaxWidth(),
                    shape = AppControlShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                    contentColor = MaterialTheme.colorScheme.primary
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("添加配置", fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    pendingDelete?.let { profile ->
        val displayName = profile.name.ifEmpty { "未命名" }
        val message = if (profile.id == activeProfileId) {
            "确定删除「$displayName」吗？它是当前使用的配置，删除后会自动切换到其他配置。"
        } else {
            "确定删除「$displayName」吗？删除后无法恢复。"
        }
        AppAlertDialog(
            title = "删除配置",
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

/** 列表/表单里的轻量图标钮：48dp 触摸目标，视觉图标 17dp。 */
@Composable
private fun PanelIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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
        Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(17.dp), tint = tint)
    }
}

/**
 * 完整配置编辑表单（设置页二级页与阅读器翻译设置抽屉 edit 态共用）：
 * 配置名称（可选）/ 服务商预设 / API Key / API Base / 模型（可手填 + 拉取/选择）/
 * 翻译与解释推理强度 / 上下文窗口与输出 Token / 高级采样参数 / 保存与测试连接。
 */
@Composable
fun LlmProfileEditor(
    state: LlmEditState,
    actions: LlmEditorActions,
    resetKey: Any? = state.sessionId,
    showName: Boolean = true,
    showAutoTranslateNext: Boolean = true
) {
    val draft = state.draft
    val preset = LlmProviderCatalog.provider(draft.providerId)
    val modelInfo = state.modelInfoFor()
    val reasoningChoices = LlmProviderCatalog.reasoningChoices(modelInfo)
    var showApiKey by remember(resetKey) { mutableStateOf(false) }
    var providerExpanded by remember(resetKey) { mutableStateOf(false) }
    var modelPickerExpanded by remember(resetKey) { mutableStateOf(false) }
    var modelQuery by remember(resetKey) { mutableStateOf("") }
    var moreExpanded by remember(resetKey) { mutableStateOf(false) }
    val availableModels = remember(state.remoteModels, preset.id) {
        state.remoteModels.ifEmpty { preset.models }
    }
    val busy = state.isSaving || state.isTesting

    // 拉取成功后自动展开模型列表，用户可直接点选
    LaunchedEffect(state.remoteModels) {
        if (state.remoteModels.isNotEmpty()) modelPickerExpanded = true
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showName) {
            OutlinedTextField(
                value = draft.name,
                onValueChange = actions::updateName,
                label = { Text("配置名称") },
                modifier = Modifier.fillMaxWidth(),
                shape = AppControlShape,
                singleLine = true
            )
        }

        // ── 服务商预设 ──
        LlmSelectField(
            label = "服务商",
            value = preset.name,
            subtitle = preset.description.takeIf { it.isNotBlank() },
            expanded = providerExpanded,
            onClick = { providerExpanded = !providerExpanded }
        )
        AnimatedVisibility(visible = providerExpanded) {
            LlmProviderPicker(
                selectedProviderId = preset.id,
                onSelect = { providerId ->
                    actions.selectProvider(providerId)
                    providerExpanded = false
                    modelQuery = ""
                }
            )
        }

        // API Key
        OutlinedTextField(
            value = draft.apiKey,
            onValueChange = actions::updateApiKey,
            label = { Text("API Key") },
            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false
            ),
            trailingIcon = {
                IconButton(onClick = { showApiKey = !showApiKey }) {
                    Icon(
                        if (showApiKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (showApiKey) "隐藏" else "显示"
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = AppControlShape,
            singleLine = true
        )

        // API Base
        OutlinedTextField(
            value = draft.apiBase,
            onValueChange = actions::updateApiBase,
            label = { Text("API Base URL") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
            shape = AppControlShape,
            singleLine = true
        )

        // 模型：可直接填写 ID，也可拉取 / 从预设列表选择
        OutlinedTextField(
            value = draft.model,
            onValueChange = actions::updateModel,
            label = { Text("模型") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
            shape = AppControlShape,
            singleLine = true
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LlmSmallActionButton(
                label = if (state.remoteModels.isEmpty()) "获取模型" else "重新获取",
                loading = state.isFetchingModels,
                onClick = actions::fetchModels
            )
            if (availableModels.isNotEmpty()) {
                LlmSmallActionButton(
                    label = if (modelPickerExpanded) "收起模型列表" else "选择模型（${availableModels.size}）",
                    loading = false,
                    icon = Icons.Filled.ArrowDropDown,
                    iconRotation = if (modelPickerExpanded) 180f else 0f,
                    onClick = { modelPickerExpanded = !modelPickerExpanded }
                )
            }
        }
        state.modelsError?.takeIf { it.isNotBlank() }?.let { message ->
            Text(
                message,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.error
            )
        }
        if (!state.isFetchingModels && state.remoteModels.isNotEmpty() && state.modelsError.isNullOrBlank()) {
            Text(
                "已获取 ${state.remoteModels.size} 个模型",
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        AnimatedVisibility(visible = modelPickerExpanded && availableModels.isNotEmpty()) {
            LlmModelPicker(
                models = availableModels,
                selectedModelId = draft.model,
                query = modelQuery,
                onQueryChange = { modelQuery = it },
                onSelect = { modelId ->
                    actions.selectModel(modelId)
                    modelPickerExpanded = false
                    modelQuery = ""
                }
            )
        }

        // ── 推理强度 ──
        LlmReasoningSelector(
            title = "翻译推理强度",
            choices = reasoningChoices,
            selected = normalizeChoice(reasoningChoices, draft.reasoningEffort),
            onSelect = actions::updateReasoningEffort
        )
        LlmReasoningSelector(
            title = "解释推理强度",
            choices = reasoningChoices,
            selected = normalizeChoice(reasoningChoices, draft.explainReasoningEffort),
            onSelect = actions::updateExplainReasoningEffort
        )

        // ── 上下文与输出 ──
        LlmSectionTitle("上下文与输出")
        LlmIntStepperRow(
            title = "上下文窗口",
            description = "范围 4096–2000000 tokens，输入过长会提前拦截",
            value = draft.contextWindow,
            range = CONTEXT_WINDOW_RANGE,
            step = 4096,
            fieldWidth = 80.dp,
            onValueChange = actions::updateContextWindow
        )
        LlmIntStepperRow(
            title = "最大输出 Token",
            description = "范围 256–1048576，受上下文窗口与模型输出上限约束",
            value = draft.maxOutputTokens,
            range = MAX_OUTPUT_TOKENS_RANGE,
            step = 1024,
            fieldWidth = 80.dp,
            onValueChange = actions::updateMaxOutputTokens
        )

        // ── 高级参数（默认折叠）──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { moreExpanded = !moreExpanded }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "高级参数",
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = if (moreExpanded) "收起" else "展开",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.rotate(if (moreExpanded) 90f else 0f).size(20.dp)
            )
        }
        AnimatedVisibility(visible = moreExpanded) {
            Column {
                LlmIntStepperRow(
                    title = "单章字符上限",
                    description = "范围 1000–200000，超出会标记为章节过长",
                    value = draft.chapterMaxChars,
                    range = CHAPTER_MAX_CHARS_RANGE,
                    step = 1000,
                    onValueChange = actions::updateChapterMaxChars
                )
                LlmStepperRow(
                    title = "采样温度",
                    description = "范围 0–2，越低输出越稳定",
                    value = draft.temperature,
                    range = TEMPERATURE_RANGE,
                    step = DECIMAL_PARAM_STEP,
                    onValueChange = actions::updateTemperature
                )
                LlmStepperRow(
                    title = "Top P",
                    description = "范围 0–1，核采样候选词概率阈值",
                    value = draft.topP,
                    range = TOP_P_RANGE,
                    step = DECIMAL_PARAM_STEP,
                    onValueChange = actions::updateTopP
                )
            }
        }

        if (showAutoTranslateNext) {
            LlmSwitchRow(
                title = "提前翻译下一章",
                description = "英文阅读时自动预译未译的下一章",
                checked = draft.autoTranslateNext,
                onCheckedChange = actions::updateAutoTranslateNext
            )
        }

        // 保存/测试
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = actions::save,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = AppControlShape,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                enabled = !busy
            ) {
                if (state.isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    if (state.isSaving) "保存中…" else "保存",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Button(
                onClick = actions::test,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = AppControlShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                    contentColor = MaterialTheme.colorScheme.primary
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                enabled = !busy
            ) {
                if (state.isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text("测试连接", fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }

        if (!state.saveError.isNullOrBlank()) {
            LlmErrorBanner(state.saveError)
        }
        state.testResult?.let { result ->
            LlmTestResultBanner(testResult = result, testSuccess = state.testSuccess)
        }
    }
}

private fun normalizeChoice(choices: List<ReasoningEffort>, selected: ReasoningEffort): ReasoningEffort =
    if (selected in choices) selected else ReasoningEffort.DEFAULT

@Composable
private fun LlmSelectField(
    label: String,
    value: String,
    subtitle: String?,
    expanded: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "$label：$value" },
        shape = AppControlShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    label,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    value,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(1.dp))
                    Text(
                        subtitle,
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = if (expanded) "收起" else "展开",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.rotate(if (expanded) 90f else 0f).size(20.dp)
            )
        }
    }
}

@Composable
private fun LlmProviderPicker(
    selectedProviderId: String,
    onSelect: (String) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AppControlShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 300.dp)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp)
        ) {
            val categories = listOf(
                LlmProviderCategory.SUBSCRIPTION,
                LlmProviderCategory.CHINA,
                LlmProviderCategory.GLOBAL,
                LlmProviderCategory.CUSTOM
            )
            for (category in categories) {
                val providers = LlmProviderCatalog.providersIn(category)
                if (providers.isEmpty()) continue
                Text(
                    category.label,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 2.dp)
                )
                providers.forEach { provider ->
                    val selected = provider.id == selectedProviderId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { onSelect(provider.id) }
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                provider.name,
                                fontSize = 14.5.sp,
                                lineHeight = 19.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (provider.description.isNotBlank()) {
                                Text(
                                    provider.description,
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (selected) {
                            Spacer(Modifier.width(8.dp))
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

@Composable
private fun LlmModelPicker(
    models: List<LlmModelInfo>,
    selectedModelId: String,
    query: String,
    onQueryChange: (String) -> Unit,
    onSelect: (String) -> Unit
) {
    val filtered = remember(models, query) {
        val q = query.trim()
        if (q.isEmpty()) models
        else models.filter { it.id.contains(q, ignoreCase = true) || it.name.contains(q, ignoreCase = true) }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AppControlShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text("搜索模型") },
                modifier = Modifier.fillMaxWidth(),
                shape = AppControlShape,
                singleLine = true
            )
            Spacer(Modifier.height(4.dp))
            if (filtered.isEmpty()) {
                Text(
                    "没有匹配的模型",
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp)
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    filtered.forEach { model ->
                        val selected = model.id == selectedModelId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = { onSelect(model.id) }
                                )
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    model.name.ifBlank { model.id },
                                    fontSize = 14.5.sp,
                                    lineHeight = 19.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val meta = modelMetaLine(model)
                                if (meta.isNotBlank()) {
                                    Text(
                                        meta,
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (selected) {
                                Spacer(Modifier.width(8.dp))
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

@Composable
private fun LlmSmallActionButton(
    label: String,
    loading: Boolean,
    onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Filled.Refresh,
    iconRotation: Float = 0f
) {
    Surface(
        onClick = onClick,
        enabled = !loading,
        shape = AppControlShape,
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
        contentColor = MaterialTheme.colorScheme.primary,
        modifier = Modifier.heightIn(min = 48.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(15.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                Icon(
                    icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp).rotate(iconRotation)
                )
            }
            Spacer(Modifier.width(5.dp))
            Text(label, fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** 推理强度选择器：横向可滚动胶囊（48dp 触控区），档位由模型元数据决定。 */
@Composable
fun LlmReasoningSelector(
    title: String,
    choices: List<ReasoningEffort>,
    selected: ReasoningEffort,
    onSelect: (ReasoningEffort) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
    ) {
        Text(
            title,
            fontSize = 14.5.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            choices.forEach { effort ->
                val isSelected = effort == selected
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = isSelected,
                            role = Role.RadioButton,
                            onClick = { onSelect(effort) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    ) {
                        Text(
                            effort.label,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

/** 参数行骨架：与「设置」页设置行同一套字号（16sp 标题），说明可选。 */
@Composable
private fun LlmParamRow(
    title: String,
    description: String? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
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
            if (description != null) {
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
        trailing()
    }
}

/** 标题 + 可选说明 + 右侧开关的一行参数（设置页与阅读器弹窗一级共用）；整行可点。 */
@Composable
fun LlmSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    description: String? = null
) {
    LlmParamRow(
        title = title,
        description = description,
        modifier = Modifier.toggleable(
            value = checked,
            role = Role.Switch,
            onValueChange = onCheckedChange
        )
    ) {
        AppSwitch(checked = checked, onCheckedChange = null)
    }
}

/** 步进器参数行：标题与步进器同行，说明独占下方整行（避免大数值步进器挤压标题与说明）。 */
@Composable
private fun LlmStepperParamRow(
    title: String,
    description: String?,
    trailing: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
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
            trailing()
        }
        if (description != null) {
            Text(
                description,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 标题 + 右侧步进器的一行参数。 */
@Composable
private fun LlmStepperRow(
    title: String,
    description: String?,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    onValueChange: (Float) -> Unit
) {
    LlmStepperParamRow(title, description) {
        StepperValueInput(
            value = value,
            range = range,
            step = step,
            onValueChange = onValueChange,
            label = title
        )
    }
}

/** 标题 + 右侧步进器的一行整数参数。 */
@Composable
private fun LlmIntStepperRow(
    title: String,
    description: String?,
    value: Int,
    range: IntRange,
    step: Int,
    onValueChange: (Int) -> Unit,
    fieldWidth: androidx.compose.ui.unit.Dp = 68.dp
) {
    LlmStepperParamRow(title, description) {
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

/** 翻译参数区块（活跃配置的数值类高级参数，设置页二级页与阅读器弹窗共用）。 */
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
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
    Column(modifier = Modifier.fillMaxWidth()) {
        LlmIntStepperRow(
            title = "上下文窗口",
            description = "范围 4096–2000000 tokens，输入过长会提前拦截",
            value = contextWindow,
            range = CONTEXT_WINDOW_RANGE,
            step = 4096,
            fieldWidth = 80.dp,
            onValueChange = onUpdateContextWindow
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.6.dp, color = dividerColor)
        LlmIntStepperRow(
            title = "最大输出 Token",
            description = "范围 256–1048576，受上下文窗口与模型输出上限约束",
            value = maxOutputTokens,
            range = MAX_OUTPUT_TOKENS_RANGE,
            step = 1024,
            fieldWidth = 80.dp,
            onValueChange = onUpdateMaxOutputTokens
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.6.dp, color = dividerColor)
        LlmIntStepperRow(
            title = "单章字符上限",
            description = "范围 1000–200000，超出会标记为章节过长",
            value = chapterMaxChars,
            range = CHAPTER_MAX_CHARS_RANGE,
            step = 1000,
            onValueChange = onUpdateChapterMaxChars
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.6.dp, color = dividerColor)
        LlmStepperRow(
            title = "采样温度",
            description = "范围 0–2，越低输出越稳定",
            value = temperature,
            range = TEMPERATURE_RANGE,
            step = DECIMAL_PARAM_STEP,
            onValueChange = onUpdateTemperature
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.6.dp, color = dividerColor)
        LlmStepperRow(
            title = "Top P",
            description = "范围 0–1，核采样候选词概率阈值",
            value = topP,
            range = TOP_P_RANGE,
            step = DECIMAL_PARAM_STEP,
            onValueChange = onUpdateTopP
        )
    }
}
