package com.vibereading.app.ui.components

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.LlmSettings

/**
 * LLM 配置面板的共享组件（单一实现）。
 *
 * 阅读器内的翻译设置抽屉与设置页的 LLM 区块共用同一套列表、编辑表单、
 * 七行翻译参数与连接测试结果；差异用参数表达而非复制组件：
 * - 设置页有「配置名称」字段、删除按钮、添加按钮与保存/测试的进行中态；阅读器内没有。
 * - 设置页的翻译参数不含「提前翻译下一章」（预译是阅读场景的开关）。
 */

/** 区块标题：与「我的」页卡片上方分组小字共用同一组件。 */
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

/** 配置档案列表（与设置页同一套白卡列表行）：当前档案用左侧对勾表达，不再用粗蓝描边。 */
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
                        profile.model,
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

/** 列表/表单末尾的轻量图标钮：48dp 触摸目标，视觉图标 17dp。 */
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
 * 配置编辑表单：API Key（可显隐）/ API Base / Model + 保存与测试连接。
 *
 * [editName] 非空时在顶部显示「配置名称」字段（设置页的新建/编辑配置）；
 * [isSaving]/[isTesting] 用于禁用按钮并显示进行中态（保存与测试互斥）；
 * [saveError] 是保存/校验失败信息，与连接测试结果 [testResult]/[testSuccess] 分开显示。
 * 「返回配置列表」或「取消」这类返回入口由调用方在表单外提供（两处形态不同）。
 */
@Composable
fun LlmProfileEditor(
    editApiKey: String,
    editApiBase: String,
    editModel: String,
    showApiKey: Boolean,
    testResult: String?,
    testSuccess: Boolean?,
    onUpdateApiKey: (String) -> Unit,
    onUpdateApiBase: (String) -> Unit,
    onUpdateModel: (String) -> Unit,
    onToggleShowApiKey: () -> Unit,
    onSave: () -> Unit,
    onTest: () -> Unit,
    editName: String? = null,
    onUpdateName: ((String) -> Unit)? = null,
    isSaving: Boolean = false,
    isTesting: Boolean = false,
    editorTitle: String? = null,
    saveError: String? = null
) {
    val busy = isSaving || isTesting
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (editorTitle != null) {
            LlmSectionTitle(editorTitle)
        }

        if (editName != null && onUpdateName != null) {
            OutlinedTextField(
                value = editName,
                onValueChange = onUpdateName,
                label = { Text("配置名称") },
                modifier = Modifier.fillMaxWidth(),
                shape = AppControlShape,
                singleLine = true
            )
        }

        // API Key
        OutlinedTextField(
            value = editApiKey,
            onValueChange = onUpdateApiKey,
            label = { Text("API Key") },
            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false
            ),
            trailingIcon = {
                IconButton(onClick = onToggleShowApiKey) {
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
            value = editApiBase,
            onValueChange = onUpdateApiBase,
            label = { Text("API Base URL") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
            shape = AppControlShape,
            singleLine = true
        )

        // Model
        OutlinedTextField(
            value = editModel,
            onValueChange = onUpdateModel,
            label = { Text("模型") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
            shape = AppControlShape,
            singleLine = true
        )

        // 保存/测试：主钮实心主色，测试用浅主色填充，去掉描边按钮的旧表单感
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onSave,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = AppControlShape,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                enabled = !busy
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    if (isSaving) "保存中…" else "保存",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Button(
                onClick = onTest,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = AppControlShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                    contentColor = MaterialTheme.colorScheme.primary
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                enabled = !busy
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    "测试连接",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        if (!saveError.isNullOrBlank()) {
            LlmErrorBanner(saveError)
        }
        if (testResult != null) {
            LlmTestResultBanner(testResult = testResult, testSuccess = testSuccess)
        }
    }
}

/** 参数行骨架：与「我的」页设置行同一套字号（16sp 标题），说明可选。 */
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
    LlmParamRow(title, description) {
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
    onValueChange: (Int) -> Unit
) {
    LlmParamRow(title, description) {
        StepperValueInput(
            value = value,
            range = range,
            step = step,
            onValueChange = onValueChange,
            label = title
        )
    }
}

/**
 * 翻译参数区块：只承载**数值类高级参数**（单章上限 / 最大 Token / 采样温度 / Top P）。
 *
 * 层级约定：思考模式、解释时思考、提前翻译下一章这类**行为开关**由调用方放在一级
 * （设置页的「翻译与 AI」分区、阅读器弹窗的顶层），不要塞回本组件——
 * 两处的翻译参数入口都是二级，只放低频调整的数值项；说明小字仅此二级页允许。
 */
@Composable
fun LlmTranslationParams(
    llmSettings: LlmSettings,
    onUpdateChapterMaxChars: (Int) -> Unit,
    onUpdateMaxOutputTokens: (Int) -> Unit,
    onUpdateTemperature: (Float) -> Unit,
    onUpdateTopP: (Float) -> Unit
) {
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
    Column(modifier = Modifier.fillMaxWidth()) {
        LlmIntStepperRow(
            title = "单章字符上限",
            description = "范围 1000–200000，超长章节会按段落分块翻译",
            value = llmSettings.chapterMaxChars,
            range = CHAPTER_MAX_CHARS_RANGE,
            step = 1000,
            onValueChange = onUpdateChapterMaxChars
        )
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            thickness = 0.6.dp,
            color = dividerColor
        )
        LlmIntStepperRow(
            title = "最大输出 Token",
            description = "范围 256–65536，控制单次响应长度",
            value = llmSettings.maxOutputTokens,
            range = MAX_OUTPUT_TOKENS_RANGE,
            step = 1024,
            onValueChange = onUpdateMaxOutputTokens
        )
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            thickness = 0.6.dp,
            color = dividerColor
        )
        LlmStepperRow(
            title = "采样温度",
            description = "范围 0–2，越低输出越稳定",
            value = llmSettings.temperature,
            range = TEMPERATURE_RANGE,
            step = DECIMAL_PARAM_STEP,
            onValueChange = onUpdateTemperature
        )
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            thickness = 0.6.dp,
            color = dividerColor
        )
        LlmStepperRow(
            title = "Top P",
            description = "范围 0–1，核采样候选词概率阈值",
            value = llmSettings.topP,
            range = TOP_P_RANGE,
            step = DECIMAL_PARAM_STEP,
            onValueChange = onUpdateTopP
        )
    }
}
