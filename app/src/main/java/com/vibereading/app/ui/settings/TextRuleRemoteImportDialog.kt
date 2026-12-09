package com.vibereading.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 网络导入的链接输入弹窗：下载成功后由 [TextRuleImportPreviewDialog] 接管，
 * 本弹窗只负责 URL、下载中状态和错误提示。
 */
@Composable
internal fun TextRuleRemoteImportDialog(
    state: RemoteImportState,
    onUrlChange: (String) -> Unit,
    onDownload: () -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("从网络链接导入") },
        text = {
            Column {
                OutlinedTextField(
                    value = state.url,
                    onValueChange = onUrlChange,
                    label = { Text("规则链接") },
                    placeholder = { Text("https://example.com/replace-rules.json") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true,
                    isError = state.error != null,
                    supportingText = state.error?.let { message ->
                        { Text(message) }
                    }
                )
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = {
                        val text = clipboard.getText()?.text
                        if (!text.isNullOrBlank()) onUrlChange(text.trim())
                    },
                    enabled = !state.isDownloading
                ) {
                    Text("从剪贴板粘贴", fontSize = 12.sp)
                }
                Text(
                    "支持 HTTP(S) JSON 链接与 Legado 分享链接。下载后会先预览勾选，再追加到现有规则。",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (state.isDownloading) {
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "正在下载并解析…",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDownload,
                enabled = state.url.isNotBlank() && !state.isDownloading
            ) { Text("获取规则") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (state.isDownloading) "取消下载" else "取消")
            }
        }
    )
}
