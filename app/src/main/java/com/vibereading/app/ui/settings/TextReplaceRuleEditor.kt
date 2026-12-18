package com.vibereading.app.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.domain.model.ReplaceRule
import com.vibereading.app.domain.parser.TextPurifierPreview
import com.vibereading.app.ui.components.AppControlShape

private const val SAMPLE_CONTENT = "这里是替换净化的示例文本，请收藏本站获得最新章节。"
private const val SAMPLE_TITLE = "第一章 示例标题"

/** 规则编辑器：字段对齐 Legado ReplaceEditActivity 的核心项，并加正文/标题即时预览。 */
@Composable
internal fun TextReplaceRuleEditor(
    draft: ReplaceRule,
    isNew: Boolean,
    isSaving: Boolean,
    error: String?,
    existingGroups: List<String>,
    onUpdate: ((ReplaceRule) -> ReplaceRule) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    preview: (ReplaceRule, String, String) -> TextPurifierPreview
) {
    var sampleContent by remember { mutableStateOf(SAMPLE_CONTENT) }
    var sampleTitle by remember { mutableStateOf(SAMPLE_TITLE) }
    val previewResult = remember(draft, sampleContent, sampleTitle) {
        preview(draft, sampleContent, sampleTitle)
    }

    SettingsSection(
        title = if (isNew) "新建规则" else "编辑规则",
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = draft.name,
                onValueChange = { value -> onUpdate { it.copy(name = value) } },
                label = { Text("规则名称（可选）") },
                placeholder = { Text("例如：去广告") },
                modifier = Modifier.fillMaxWidth(),
                shape = AppControlShape,
                singleLine = true
            )

            OutlinedTextField(
                value = draft.group.orEmpty(),
                onValueChange = { value -> onUpdate { it.copy(group = value) } },
                label = { Text("分组（可选）") },
                placeholder = { Text("例如：去广告；留空表示未分组") },
                modifier = Modifier.fillMaxWidth(),
                shape = AppControlShape,
                singleLine = true
            )
            if (existingGroups.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RuleGroupChip(
                        label = "未分组",
                        selected = draft.groupName == null,
                        onClick = { onUpdate { it.copy(group = null) } }
                    )
                    existingGroups.forEach { group ->
                        RuleGroupChip(
                            label = group,
                            selected = draft.groupName == group,
                            onClick = { onUpdate { it.copy(group = group) } }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = draft.pattern,
                onValueChange = { value -> onUpdate { it.copy(pattern = value) } },
                label = {
                    Text(if (draft.isRegex) "替换内容（正则表达式）" else "替换内容（纯文本）")
                },
                placeholder = {
                    Text(if (draft.isRegex) "例如：请收藏本站|最新章节" else "例如：请收藏本站")
                },
                modifier = Modifier.fillMaxWidth(),
                shape = AppControlShape,
                minLines = 2,
                isError = error != null,
                supportingText = if (error != null) {
                    { Text(error) }
                } else {
                    null
                }
            )

            OutlinedTextField(
                value = draft.replacement,
                onValueChange = { value -> onUpdate { it.copy(replacement = value) } },
                label = { Text("替换为") },
                placeholder = { Text("留空表示删除匹配内容；正则可用 $1 引用分组") },
                modifier = Modifier.fillMaxWidth(),
                shape = AppControlShape,
                minLines = 2
            )

            SettingsSwitchRow(
                title = "使用正则",
                horizontalPadding = 0.dp,
                checked = draft.isRegex,
                onCheckedChange = { value -> onUpdate { it.copy(isRegex = value) } }
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 2.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )

            OutlinedTextField(
                value = draft.scope.orEmpty(),
                onValueChange = { value -> onUpdate { it.copy(scope = value.ifBlank { null }) } },
                label = { Text("作用范围（书名子串）") },
                placeholder = { Text("留空 = 全部书籍；多个用逗号或分号分隔") },
                modifier = Modifier.fillMaxWidth(),
                shape = AppControlShape,
                singleLine = true
            )

            OutlinedTextField(
                value = draft.excludeScope.orEmpty(),
                onValueChange = { value -> onUpdate { it.copy(excludeScope = value.ifBlank { null }) } },
                label = { Text("排除范围（书名子串）") },
                placeholder = { Text("可选；命中任一子串的书不应用此规则") },
                modifier = Modifier.fillMaxWidth(),
                shape = AppControlShape,
                singleLine = true
            )

            SettingsSwitchRow(
                title = "作用于正文",
                horizontalPadding = 0.dp,
                checked = draft.scopeContent,
                onCheckedChange = { value -> onUpdate { it.copy(scopeContent = value) } }
            )
            SettingsSwitchRow(
                title = "作用于标题",
                horizontalPadding = 0.dp,
                checked = draft.scopeTitle,
                onCheckedChange = { value -> onUpdate { it.copy(scopeTitle = value) } }
            )
            SettingsSwitchRow(
                title = "启用此规则",
                horizontalPadding = 0.dp,
                checked = draft.isEnabled,
                onCheckedChange = { value -> onUpdate { it.copy(isEnabled = value) } }
            )
        }
    }

    SettingsSection(
        title = "即时预览",
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = sampleContent,
                onValueChange = { sampleContent = it },
                label = { Text("示例正文") },
                modifier = Modifier.fillMaxWidth(),
                shape = AppControlShape,
                minLines = 3
            )
            PreviewBlock(
                label = if (draft.scopeContent) "正文预览" else "正文预览（此规则未作用于正文）",
                text = previewResult.content
            )

            OutlinedTextField(
                value = sampleTitle,
                onValueChange = { sampleTitle = it },
                label = { Text("示例标题") },
                modifier = Modifier.fillMaxWidth(),
                shape = AppControlShape,
                singleLine = true
            )
            PreviewBlock(
                label = if (draft.scopeTitle) "标题预览" else "标题预览（此规则未作用于标题）",
                text = previewResult.title
            )

            if (!previewResult.valid) {
                Text(
                    "规则语法有误，预览保持原文；请修正替换内容后再保存。",
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(
            onClick = onSave,
            enabled = !isSaving,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp),
            shape = AppControlShape
        ) {
            if (isSaving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(if (isSaving) "保存中…" else "保存")
        }
        Button(
            onClick = onCancel,
            enabled = !isSaving,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp),
            shape = AppControlShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                contentColor = MaterialTheme.colorScheme.primary
            ),
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp)
        ) {
            Text("取消")
        }
    }
}

@Composable
private fun PreviewBlock(label: String, text: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                label,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text.ifEmpty { "（空）" },
                fontSize = 12.sp,
                lineHeight = 18.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Normal
            )
        }
    }
}
