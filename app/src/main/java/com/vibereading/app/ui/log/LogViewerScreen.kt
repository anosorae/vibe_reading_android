package com.vibereading.app.ui.log

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.log.AppLog
import com.vibereading.app.log.CrashLogFiles
import com.vibereading.app.log.LogEntry
import com.vibereading.app.log.LogUtils
import com.vibereading.app.ui.components.AppAlertDialog
import com.vibereading.app.ui.components.AppSegmentedControl
import com.vibereading.app.ui.components.DetailPageHeader
import com.vibereading.app.ui.components.SoftCard
import com.vibereading.app.ui.components.appCardColor
import com.vibereading.app.ui.theme.LocalStableSystemBarInsets
import java.io.File
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class LogTab(val label: String) {
    RUN("运行日志"),
    CRASH("崩溃日志")
}

@Composable
fun LogViewerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val stableInsets = LocalStableSystemBarInsets.current
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(LogTab.RUN) }
    // 运行日志快照 + 手动刷新计数（AppLog 是普通 List，不会触发重组）
    var refreshKey by remember { mutableStateOf(0) }
    val runLogs = remember(refreshKey) { AppLog.logs }
    // 崩溃日志列表
    var crashFiles by remember { mutableStateOf(CrashLogFiles.list(context)) }
    var selectedCrash by remember { mutableStateOf<File?>(null) }
    var pendingClear by remember { mutableStateOf<LogTab?>(null) }

    val canClear = when (tab) {
        LogTab.RUN -> runLogs.isNotEmpty()
        LogTab.CRASH -> crashFiles.isNotEmpty()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = stableInsets
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            DetailPageHeader(
                title = "日志",
                onBack = onBack,
                modifier = Modifier.padding(top = 6.dp),
                actions = {
                    // 清除是破坏性操作：错误色浅底圆钮，外层 48dp 命中区
                    if (canClear) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { pendingClear = tab },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Outlined.Delete,
                                    contentDescription = if (tab == LogTab.RUN) "清除运行日志" else "清除崩溃日志",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            )
            Spacer(Modifier.height(12.dp))
            // 分段胶囊（与「设置 → 外观 → 主题模式」同一控件语言）
            AppSegmentedControl(
                options = LogTab.entries.map { it.label },
                selectedIndex = tab.ordinal,
                onSelect = { tab = LogTab.entries[it] },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                fillWidth = true,
                fontSize = 13.sp,
                lineHeight = 17.sp
            )
            when (tab) {
                LogTab.RUN -> RunLogList(
                    logs = runLogs,
                    onRefresh = { refreshKey++ }
                )

                LogTab.CRASH -> CrashLogList(
                    files = crashFiles,
                    onOpen = { selectedCrash = it }
                )
            }
        }
    }

    pendingClear?.let { target ->
        val clearingRun = target == LogTab.RUN
        AppAlertDialog(
            title = if (clearingRun) "清除运行日志" else "清除崩溃日志",
            message = if (clearingRun) {
                "清除后当前运行日志将全部丢失且无法恢复。"
            } else {
                "清除后全部崩溃日志文件将被删除且无法恢复。"
            },
            confirmText = "清除",
            destructive = true,
            onConfirm = {
                pendingClear = null
                if (clearingRun) {
                    AppLog.clear()
                    refreshKey++
                    Toast.makeText(context, "已清除运行日志", Toast.LENGTH_SHORT).show()
                } else {
                    scope.launch {
                        withContext(Dispatchers.IO) { CrashLogFiles.clear(context) }
                        crashFiles = emptyList()
                        Toast.makeText(context, "已清除崩溃日志", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDismissRequest = { pendingClear = null }
        )
    }

    selectedCrash?.let { file ->
        CrashDetailDialog(
            file = file,
            onDismiss = { selectedCrash = null },
            onCopy = {
                scope.launch { copyCrashToClipboard(context, file) }
            }
        )
    }
}

@Composable
private fun RunLogList(
    logs: List<LogEntry>,
    onRefresh: () -> Unit
) {
    if (logs.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("暂无运行日志", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "共 ${logs.size} 条（上限 100）",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = onRefresh) { Text("刷新", fontSize = 12.sp) }
            }
        }
        items(logs, key = { it.id }) { entry ->
            RunLogItem(entry)
        }
    }
}

@Composable
private fun RunLogItem(entry: LogEntry) {
    val throwable = entry.throwable
    var expanded by remember(entry.id) { mutableStateOf(false) }
    val content: @Composable ColumnScope.() -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                LogUtils.logTimeFormat.format(Date(entry.time)),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.weight(1f)
            )
            if (throwable != null) {
                Text(
                    if (expanded) "收起堆栈" else "查看堆栈",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            entry.message,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            color = if (throwable != null) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurface
        )
        if (throwable != null) {
            Spacer(Modifier.height(4.dp))
            if (expanded) {
                Text(
                    throwable.stackTraceToString(),
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val summary = listOfNotNull(
                    throwable.javaClass.simpleName.takeIf { it.isNotBlank() },
                    throwable.message?.takeIf { it.isNotBlank() }
                ).joinToString(": ").ifBlank { throwable.javaClass.name }
                Text(
                    summary,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
    if (throwable != null) {
        SoftCard(
            onClick = { expanded = !expanded },
            corner = 24.dp,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            content = content
        )
    } else {
        SoftCard(
            corner = 24.dp,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            content = content
        )
    }
}

@Composable
private fun CrashLogList(files: List<File>, onOpen: (File) -> Unit) {
    if (files.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("暂无崩溃日志", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(files, key = { it.name }) { file ->
            SoftCard(
                onClick = { onOpen(file) },
                corner = 24.dp,
                contentPadding = PaddingValues(0.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Outlined.Description,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(file.name, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                        Text(
                            formatFileSize(file.length()),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CrashDetailDialog(
    file: File,
    onDismiss: () -> Unit,
    onCopy: () -> Unit
) {
    val content by produceState<String?>(initialValue = null, key1 = file) {
        value = withContext(Dispatchers.IO) { CrashLogFiles.read(file) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = appCardColor(),
        tonalElevation = 0.dp,
        title = {
            Text(
                file.name,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                val loaded = content
                if (loaded == null) {
                    Text(
                        "正在读取…",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        loaded,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 15.sp
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onCopy(); onDismiss() }, enabled = content != null) {
                Text("复制")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

private suspend fun copyCrashToClipboard(context: Context, file: File) {
    val content = withContext(Dispatchers.IO) { CrashLogFiles.read(file) }
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(file.name, content))
    Toast.makeText(context, "已复制 ${file.name}", Toast.LENGTH_SHORT).show()
}

private fun formatFileSize(bytes: Long): String {
    val kb = bytes / 1024.0
    return when {
        bytes < 1024 -> "${bytes} B"
        kb < 1024 -> String.format(Locale.US, "%.1f KB", kb)
        else -> String.format(Locale.US, "%.1f MB", kb / 1024)
    }
}
