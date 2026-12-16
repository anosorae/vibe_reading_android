package com.vibereading.app.ui.settings
import com.vibereading.app.ui.components.AppControlShape

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FindReplace
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.ImportExport
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.log.AppLog
import com.vibereading.app.ui.theme.FunctionalColors

/**
 * 替换净化总览页：启用开关 + 规则列表入口 + 导入导出。
 *
 * 规则列表本身在独立的 [TextReplaceRuleListScreen]；这样规则再多也不会把下面的
 * 导入入口压到页面底部，导入/导出始终只隔一屏。
 */
@Composable
fun TextReplaceRulesScreen(
    vm: TextRuleViewModel,
    onBack: () -> Unit,
    onOpenRuleList: () -> Unit
) {
    val state by vm.uiState.collectAsState()
    val scrollState = rememberScrollState()

    val context = LocalContext.current
    var showPasteImport by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }
    var pasteError by remember { mutableStateOf<String?>(null) }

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

    // 导入成功的提示条在页面顶部；从下方操作后把视图带回顶部。
    LaunchedEffect(state.notice) { scrollState.scrollTo(0) }

    SettingsDetailScaffold(
        title = "替换净化",
        onBack = onBack,
        scrollState = scrollState
    ) {
        state.notice?.let { notice ->
            RuleNoticeBanner(notice = notice, onDismiss = vm::consumeNotice)
        }

        if (!state.loaded) {
            SettingsSection(contentPadding = PaddingValues(20.dp)) {
                Text(
                    "正在读取规则…",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            SettingsSection(title = "规则") {
                SettingsSwitchRow(
                    title = "启用替换净化",
                    checked = state.enabled,
                    onCheckedChange = vm::setEnabled
                )
                SectionDivider()
                SettingsNavigationRow(
                    title = "规则列表",
                    value = state.rules.size.takeIf { it > 0 }?.let { "$it 条" },
                    onClick = onOpenRuleList
                )
            }

            SettingsSection(title = "导入导出") {
                SettingsNavigationRow(
                    title = "从网络链接导入",
                    onClick = vm::openRemoteImport
                )
                SectionDivider()
                SettingsNavigationRow(
                    title = "从文件导入",
                    onClick = launchFileImport
                )
                SectionDivider()
                SettingsNavigationRow(
                    title = "粘贴 JSON 导入",
                    onClick = {
                        pasteError = null
                        showPasteImport = true
                    }
                )
                SectionDivider()
                SettingsNavigationRow(
                    title = "导出全部规则",
                    onClick = { exportLauncher.launch("replace-rules.json") }
                )
            }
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
                        shape = AppControlShape,
                        minLines = 6,
                        maxLines = 10,
                        isError = pasteFailure != null,
                        supportingText = if (pasteFailure != null) {
                            { Text(pasteFailure) }
                        } else {
                            null
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val failure = vm.previewImportText(pasteText, "粘贴的 JSON")
                    if (failure == null) {
                        showPasteImport = false
                        pasteText = ""
                        pasteError = null
                    } else {
                        pasteError = failure
                    }
                }) { Text("预览") }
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

    if (state.remote.visible) {
        TextRuleRemoteImportDialog(
            state = state.remote,
            onUrlChange = vm::updateRemoteUrl,
            onDownload = vm::downloadRemoteRules,
            onDismiss = vm::closeRemoteImport
        )
    }

    state.importPreview?.let { preview ->
        TextRuleImportPreviewDialog(
            preview = preview,
            groups = state.groups,
            onToggle = vm::toggleImportRule,
            onToggleAll = vm::setAllImportSelected,
            onGroupTargetChange = vm::setImportGroupTarget,
            onConfirm = vm::confirmImport,
            onDismiss = vm::cancelImport
        )
    }
}

@Composable
internal fun RuleNoticeBanner(notice: TextRuleNotice, onDismiss: () -> Unit) {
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
            .padding(horizontal = 20.dp, vertical = 8.dp),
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

private fun readRulesFile(context: android.content.Context, uri: Uri?, vm: TextRuleViewModel) {
    if (uri == null) return
    try {
        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
            vm.previewImportText(reader.readText(), fileLabel(uri))
        } ?: vm.reportError("导入失败：无法读取文件")
    } catch (e: Exception) {
        AppLog.put("读取替换净化规则文件失败", e)
        vm.reportError("导入失败：${e.message ?: "未知错误"}")
    }
}

/** 文件来源标签只用于预览弹窗展示；取不到文件名时退回「文件导入」。 */
private fun fileLabel(uri: Uri): String {
    val name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
    return if (name.isNullOrBlank()) "文件导入" else "文件：$name"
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
