package com.vibereading.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.ui.components.AppControlShape
import com.vibereading.app.ui.components.appCardColor

/**
 * 三种导入来源（文件/粘贴/网络）共用的预览弹窗。
 *
 * 默认只勾选「新增」规则；「已存在」按「功能等价 + 目标分组」判定，用户仍可手动勾选。
 * 确认后由 ViewModel 追加到现有规则末尾，不覆盖任何现有规则。
 */
@Composable
internal fun TextRuleImportPreviewDialog(
    preview: ImportPreview,
    groups: List<String>,
    onToggle: (Int) -> Unit,
    onToggleAll: (Boolean) -> Unit,
    onGroupTargetChange: (ImportGroupTarget) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    var showNewGroup by remember { mutableStateOf(false) }
    var newGroupName by remember { mutableStateOf("") }

    val allSelected = preview.candidates.isNotEmpty() && preview.candidates.all { it.selected }
    val namedTarget = (preview.groupTarget as? ImportGroupTarget.Named)?.name
    val groupChips = (groups + listOfNotNull(namedTarget)).distinct()

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = appCardColor(),
        tonalElevation = 0.dp,
        title = { Text("选择要导入的规则", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "来源：${preview.sourceLabel}",
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "共 ${preview.candidates.size} 条，${preview.duplicateCount} 条已存在。只追加勾选的规则。",
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(12.dp))
                Text(
                    "导入到分组",
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RuleGroupChip(
                        label = "保留各自分组",
                        selected = preview.groupTarget == ImportGroupTarget.Keep,
                        onClick = { onGroupTargetChange(ImportGroupTarget.Keep) }
                    )
                    RuleGroupChip(
                        label = "不分组",
                        selected = preview.groupTarget == ImportGroupTarget.None,
                        onClick = { onGroupTargetChange(ImportGroupTarget.None) }
                    )
                    groupChips.forEach { group ->
                        RuleGroupChip(
                            label = group,
                            selected = preview.groupTarget == ImportGroupTarget.Named(group),
                            onClick = { onGroupTargetChange(ImportGroupTarget.Named(group)) }
                        )
                    }
                    RuleGroupChip(
                        label = "＋ 新建分组",
                        selected = false,
                        onClick = { showNewGroup = true }
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { onToggleAll(!allSelected) }) {
                        Text(if (allSelected) "全不选" else "全选", fontSize = 13.sp)
                    }
                    Text(
                        "已选 ${preview.selectedCount} / ${preview.candidates.size}",
                        fontSize = 12.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                ) {
                    itemsIndexed(preview.candidates) { index, candidate ->
                        ImportCandidateRow(
                            candidate = candidate,
                            groupTarget = preview.groupTarget,
                            onToggle = { onToggle(index) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = preview.selectedCount > 0) {
                Text("导入所选 ${preview.selectedCount} 条")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )

    if (showNewGroup) {
        AlertDialog(
            onDismissRequest = {
                showNewGroup = false
                newGroupName = ""
            },
            shape = RoundedCornerShape(24.dp),
            containerColor = appCardColor(),
            tonalElevation = 0.dp,
            title = { Text("新建分组", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = newGroupName,
                    onValueChange = { newGroupName = it },
                    label = { Text("分组名称") },
                    placeholder = { Text("例如：去广告") },
                    singleLine = true,
                    shape = AppControlShape,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newGroupName.isNotBlank(),
                    onClick = {
                        onGroupTargetChange(ImportGroupTarget.Named(newGroupName.trim()))
                        showNewGroup = false
                        newGroupName = ""
                    }
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showNewGroup = false
                    newGroupName = ""
                }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ImportCandidateRow(
    candidate: ImportCandidate,
    groupTarget: ImportGroupTarget,
    onToggle: () -> Unit
) {
    val rule = candidate.rule
    val ownGroup = rule.groupName
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = candidate.selected, onCheckedChange = { onToggle() })
        Spacer(Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    rule.displayName,
                    fontSize = 14.5.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (candidate.duplicate) "已存在" else "新增",
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = if (candidate.duplicate) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
            }
            Text(
                rule.pattern,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (groupTarget == ImportGroupTarget.Keep && ownGroup != null) {
                Text(
                    ownGroup,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
