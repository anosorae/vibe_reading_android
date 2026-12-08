package com.vibereading.app.ui.settings

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FindReplace
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.ImportExport
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.domain.model.ReplaceRule
import com.vibereading.app.log.AppLog
import com.vibereading.app.ui.components.AppSwitch
import com.vibereading.app.ui.theme.FunctionalColors

/**
 * 替换净化规则管理页：总开关 + 规则列表（排序/启停/编辑/删除）+ 导入导出。
 *
 * 视觉遵循 App 外壳设计系统：页面左右 24dp、SoftCard 24dp 圆角、
 * 卡片内容 16-24dp 内边距、开关用 AppSwitch、入口行用设置页标准导航行。
 */
@Composable
fun TextReplaceRulesScreen(vm: TextRuleViewModel, onBack: () -> Unit) {
    val state by vm.uiState.collectAsState()
    val scrollState = rememberScrollState()

    val context = LocalContext.current
    var showPasteImport by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }
    var pasteError by remember { mutableStateOf<String?>(null) }
    var confirmFileImport by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<ReplaceRule?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        readRulesFile(context, uri, vm)
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        writeRulesFile(context, uri, vm)
    }
    val launchFileImport: () -> Unit = {
        importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
    }

    // 编辑态下系统返回先回列表，不要直接退出规则页。
    BackHandler(enabled = state.draft != null) { vm.cancelEdit() }

    // 列表滚到下方再点「添加规则」时，编辑页不能继承滚动位置把顶部字段顶出屏幕；
    // 保存/删除后回到列表也回到顶部，方便看到提示条。
    LaunchedEffect(state.draft != null, state.notice) { scrollState.scrollTo(0) }

    SettingsDetailScaffold(
        title = "替换净化规则",
        subtitle = "按顺序替换正文与章节标题的展示文本，不改写书籍原文",
        onBack = onBack,
        scrollState = scrollState
    ) {
        state.notice?.let { notice ->
            RuleNoticeBanner(notice = notice, onDismiss = vm::consumeNotice)
        }

        val draft = state.draft
        if (draft != null) {
            TextReplaceRuleEditor(
                draft = draft,
                isNew = state.isNew,
                isSaving = state.isSaving,
                error = state.draftError,
                onUpdate = vm::updateDraft,
                onSave = vm::saveDraft,
                onCancel = vm::cancelEdit,
                preview = vm::preview
            )
        } else if (!state.loaded) {
            SectionCard {
                Text(
                    "正在读取规则…",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            SectionCard(
                title = "启用状态",
                subtitle = when {
                    state.rules.isEmpty() -> "尚未创建规则"
                    state.enabled -> "规则正在影响阅读展示"
                    else -> "所有规则已暂停"
                },
                icon = Icons.Outlined.FindReplace,
                iconTint = FunctionalColors.Green
            ) {
                SettingsSwitchRow(
                    title = "启用替换净化",
                    subtitle = "仅影响展示文本，不改写书籍原文与翻译输入",
                    checked = state.enabled,
                    onCheckedChange = vm::setEnabled
                )
                if (state.rules.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "已启用 ${state.rules.count { it.isEnabled }} / ${state.rules.size} 条规则",
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            SectionCard(
                title = "规则",
                subtitle = if (state.rules.isEmpty()) {
                    "规则会按列表顺序链式执行"
                } else {
                    "共 ${state.rules.size} 条，按列表顺序链式执行"
                },
                icon = Icons.Outlined.FormatListNumbered,
                iconTint = MaterialTheme.colorScheme.primary
            ) {
                if (state.rules.isEmpty()) {
                    EmptyRulesHint(onAdd = vm::startNew)
                } else {
                    state.rules.forEachIndexed { index, rule ->
                        if (index > 0) SectionDivider()
                        RuleRow(
                            index = index,
                            rule = rule,
                            canMoveUp = index > 0,
                            canMoveDown = index < state.rules.lastIndex,
                            onToggle = { enabled -> vm.setEnabledForRule(rule.id, enabled) },
                            onMoveUp = { vm.move(rule.id, -1) },
                            onMoveDown = { vm.move(rule.id, 1) },
                            onEdit = { vm.edit(rule.id) },
                            onDelete = { pendingDelete = rule }
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = vm::startNew,
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("添加规则")
                    }
                }
            }

            SectionCard(
                title = "导入导出",
                subtitle = "支持本 App 导出文件与 Legado 规则 JSON",
                icon = Icons.Outlined.ImportExport,
                iconTint = MaterialTheme.colorScheme.onSurfaceVariant
            ) {
                SettingsNavigationRow(
                    title = "从文件导入",
                    subtitle = if (state.rules.isEmpty()) {
                        "选择 JSON 文件导入规则"
                    } else {
                        "选择 JSON 文件，导入后替换现有 ${state.rules.size} 条规则"
                    },
                    onClick = {
                        if (state.rules.isEmpty()) launchFileImport() else confirmFileImport = true
                    }
                )
                SectionDivider()
                SettingsNavigationRow(
                    title = "粘贴 JSON 导入",
                    subtitle = "从剪贴板或手动粘贴规则",
                    onClick = {
                        pasteError = null
                        showPasteImport = true
                    }
                )
                SectionDivider()
                SettingsNavigationRow(
                    title = "导出全部规则",
                    subtitle = "保存为 JSON 文件，可用于备份或分享",
                    onClick = { exportLauncher.launch("replace-rules.json") }
                )
            }

            Text(
                "替换只作用于阅读页展示的正文与章节标题；原文、译文配对、阅读进度与送给模型的文本都不受影响。",
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showPasteImport) {
        val pasteFailure = pasteError
        AlertDialog(
            onDismissRequest = {
                showPasteImport = false
                pasteText = ""
                pasteError = null
            },
            title = { Text("粘贴规则 JSON") },
            text = {
                Column {
                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = {
                            pasteText = it
                            pasteError = null
                        },
                        label = { Text("规则 JSON") },
                        placeholder = { Text("支持本 App 导出格式或 Legado 规则数组") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        minLines = 6,
                        maxLines = 10,
                        isError = pasteFailure != null,
                        supportingText = if (pasteFailure != null) {
                            { Text(pasteFailure) }
                        } else {
                            null
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "导入会替换当前全部规则；解析失败时不会改动现有规则。",
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val failure = vm.importJson(pasteText)
                    if (failure == null) {
                        showPasteImport = false
                        pasteText = ""
                        pasteError = null
                    } else {
                        pasteError = failure
                    }
                }) { Text("导入") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showPasteImport = false
                    pasteText = ""
                    pasteError = null
                }) { Text("取消") }
            }
        )
    }

    if (confirmFileImport) {
        AlertDialog(
            onDismissRequest = { confirmFileImport = false },
            title = { Text("导入规则") },
            text = { Text("导入会替换当前 ${state.rules.size} 条规则，确定继续吗？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmFileImport = false
                    launchFileImport()
                }) { Text("继续导入") }
            },
            dismissButton = {
                TextButton(onClick = { confirmFileImport = false }) { Text("取消") }
            }
        )
    }

    pendingDelete?.let { rule ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除规则") },
            text = {
                Text("确定删除「${rule.displayName}」吗？删除后阅读页会立即恢复被替换的文本。")
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(rule.id)
                    pendingDelete = null
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun EmptyRulesHint(onAdd: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "还没有规则",
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "例如把「请收藏本站」替换为空，或从文件导入 Legado 规则 JSON。",
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(14.dp))
        OutlinedButton(
            onClick = onAdd,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("添加第一条规则")
        }
    }
}

@Composable
private fun RuleRow(
    index: Int,
    rule: ReplaceRule,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggle: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val validationError = rule.validationError()
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${index + 1}.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                    Text(
                        rule.displayName,
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    ruleSummary(rule),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            AppSwitch(checked = rule.isEnabled, onCheckedChange = onToggle)
        }

        Spacer(Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    "查找",
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    rule.pattern,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "替换为",
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    rule.replacement.ifEmpty { "（删除匹配内容）" },
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (rule.replacement.isEmpty()) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (validationError != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                validationError,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.error
            )
        }

        val scopeText = scopeSummary(rule)
        if (scopeText != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                scopeText,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            RuleAction(Icons.Filled.KeyboardArrowUp, "上移", canMoveUp, onMoveUp)
            RuleAction(Icons.Filled.KeyboardArrowDown, "下移", canMoveDown, onMoveDown)
            Spacer(Modifier.width(2.dp))
            RuleAction(Icons.Filled.Edit, "编辑", true, onEdit)
            RuleAction(
                Icons.Filled.Delete,
                "删除",
                true,
                onDelete,
                tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
            )
        }
    }
}

@Composable
private fun RuleAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(36.dp)
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (enabled) tint else tint.copy(alpha = 0.3f),
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun RuleNoticeBanner(notice: TextRuleNotice, onDismiss: () -> Unit) {
    val container = if (notice.isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val content = if (notice.isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        shape = RoundedCornerShape(12.dp),
        color = container,
        contentColor = content
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (notice.isError) Icons.Outlined.ErrorOutline else Icons.Filled.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                notice.text,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Filled.Close, contentDescription = "关闭提示", modifier = Modifier.size(16.dp))
            }
        }
    }
}

private fun ruleSummary(rule: ReplaceRule): String = buildList {
    add(if (rule.isRegex) "正则" else "纯文本")
    if (rule.scopeContent) add("正文")
    if (rule.scopeTitle) add("标题")
    if (!rule.scopeContent && !rule.scopeTitle) add("未选择作用面")
    if (rule.scope.isNullOrBlank() && rule.excludeScope.isNullOrBlank()) add("全部书籍")
}.joinToString(" · ")

private fun scopeSummary(rule: ReplaceRule): String? {
    val include = rule.scope?.takeIf { it.isNotBlank() }
    val exclude = rule.excludeScope?.takeIf { it.isNotBlank() }
    if (include == null && exclude == null) return null
    return buildString {
        if (include != null) append("适用：").append(include)
        if (exclude != null) {
            if (include != null) append("；")
            append("排除：").append(exclude)
        }
    }
}

private fun readRulesFile(context: android.content.Context, uri: Uri?, vm: TextRuleViewModel) {
    if (uri == null) return
    try {
        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
            vm.importJson(reader.readText())
        } ?: vm.reportError("导入失败：无法读取文件")
    } catch (e: Exception) {
        AppLog.put("读取替换净化规则文件失败", e)
        vm.reportError("导入失败：${e.message ?: "未知错误"}")
    }
}

private fun writeRulesFile(context: android.content.Context, uri: Uri?, vm: TextRuleViewModel) {
    if (uri == null) return
    try {
        val stream = context.contentResolver.openOutputStream(uri)
        if (stream == null) {
            vm.reportError("导出失败：无法写入文件")
            return
        }
        stream.bufferedWriter(Charsets.UTF_8).use { it.write(vm.exportJson()) }
        vm.reportSuccess("已导出全部规则")
    } catch (e: Exception) {
        AppLog.put("导出替换净化规则失败", e)
        vm.reportError("导出失败：${e.message ?: "未知错误"}")
    }
}
