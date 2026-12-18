package com.vibereading.app.ui.settings

import android.content.Context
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.log.AppLog
import com.vibereading.app.ui.components.AppControlShape
import com.vibereading.app.ui.components.appCardColor
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_RULE_FILE_BYTES = 4 * 1024 * 1024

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
    val scope = rememberCoroutineScope()

    val context = LocalContext.current
    var showPasteImport by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }
    var pasteError by remember { mutableStateOf<String?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) { readRulesFile(context, uri) }
                vm.previewImportText(text, fileLabel(uri))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("读取替换净化规则文件失败", e)
                vm.reportError("导入失败：${e.message ?: "未知错误"}")
            }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    writeRulesFile(context, uri, vm.exportJson())
                }
                vm.reportSuccess("已导出全部规则")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("导出替换净化规则失败", e)
                vm.reportError("导出失败：${e.message ?: "未知错误"}")
            }
        }
    }
    val launchFileImport: () -> Unit = {
        importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
    }

    // 导入成功的提示条在页面顶部；从下方操作后把视图带回顶部。
    LaunchedEffect(state.notice) { scrollState.scrollTo(0) }

    // 粘贴解析成功后会通过 importPreview 接管；此时关闭粘贴输入弹窗。
    LaunchedEffect(state.importPreview, showPasteImport) {
        if (showPasteImport && state.importPreview != null) {
            showPasteImport = false
            pasteText = ""
            pasteError = null
        }
    }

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
            shape = RoundedCornerShape(24.dp),
            containerColor = appCardColor(),
            tonalElevation = 0.dp,
            title = { Text("粘贴规则 JSON", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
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
                    vm.previewImportText(pasteText, "粘贴的 JSON") { message ->
                        pasteError = message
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

private fun readRulesFile(context: Context, uri: Uri): String {
    val input = context.contentResolver.openInputStream(uri)
        ?: throw IOException("无法读取文件")
    return input.use { stream ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            total += read
            if (total > MAX_RULE_FILE_BYTES) throw IOException("规则文件超过 4 MB 上限")
            output.write(buffer, 0, read)
        }
        String(output.toByteArray(), Charsets.UTF_8)
    }
}

/** 文件来源标签只用于预览弹窗展示；取不到文件名时退回「文件导入」。 */
private fun fileLabel(uri: Uri): String {
    val name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
    return if (name.isNullOrBlank()) "文件导入" else "文件：$name"
}

private fun writeRulesFile(context: Context, uri: Uri, json: String) {
    val stream = context.contentResolver.openOutputStream(uri)
        ?: throw IOException("无法写入文件")
    stream.bufferedWriter(Charsets.UTF_8).use { it.write(json) }
}
