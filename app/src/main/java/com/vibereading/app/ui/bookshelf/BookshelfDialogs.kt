package com.vibereading.app.ui.bookshelf

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.HideImage
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.data.image.BookImageStore
import com.vibereading.app.domain.model.BookGroup
import com.vibereading.app.domain.model.BookShelfItem
import com.vibereading.app.ui.components.AppBottomSheet
import com.vibereading.app.ui.components.AppControlShape
import com.vibereading.app.ui.components.AppSheetActionRow
import com.vibereading.app.ui.components.AppSheetDivider
import com.vibereading.app.ui.components.AppSheetHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun BookActionsSheet(
    item: BookShelfItem,
    groups: List<BookGroup>,
    onDismiss: () -> Unit,
    onOpenBook: () -> Unit,
    onSelectSourceLanguage: () -> Unit,
    onMoveToGroup: () -> Unit,
    onSelectCover: () -> Unit,
    onSearchCover: () -> Unit,
    onRemoveCover: () -> Unit,
    onDelete: () -> Unit
) {
    // 当前分组名用于菜单副标题；分组被删除后书已回落到未分组，这里按 id 查不到就显示「未分组」
    val currentGroupName = item.book.groupId?.let { id ->
        groups.firstOrNull { it.id == id }?.name
    }
    // 内嵌封面备份是否存在：决定菜单显示「恢复原封面」还是「移除封面」（与 VM 用同一判据）。
    // 磁盘 stat 放 IO，菜单打开时只查一次
    val canRestoreCover by produceState(
        initialValue = false,
        key1 = item.book.id,
        key2 = item.book.coverPath
    ) {
        value = withContext(Dispatchers.IO) {
            BookImageStore.canRestoreEmbeddedCover(item.book.id, item.book.coverPath)
        }
    }
    AppBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            AppSheetHeader(
                title = item.book.title,
                supporting = "${item.book.totalChapters} 章 · 已译 ${item.translatedCount} 章"
            )
            Spacer(Modifier.height(10.dp))
            AppSheetDivider()
            AppSheetActionRow(
                title = "开始阅读",
                icon = Icons.Filled.PlayArrow,
                iconTint = MaterialTheme.colorScheme.primary,
                showChevron = false,
                onClick = onOpenBook
            )
            AppSheetDivider()
            AppSheetActionRow(
                title = "本书原文语言",
                supporting = if (item.book.sourceLanguage == "en") "英文原版" else "中文原版",
                icon = Icons.Filled.Translate,
                onClick = onSelectSourceLanguage
            )
            AppSheetActionRow(
                title = "移动到分组",
                supporting = currentGroupName ?: "未分组",
                icon = Icons.Filled.Folder,
                onClick = onMoveToGroup
            )
            AppSheetDivider()
            AppSheetActionRow(
                title = if (item.book.coverPath == null) "设置封面" else "更换封面",
                icon = Icons.Filled.Image,
                showChevron = false,
                onClick = onSelectCover
            )
            AppSheetActionRow(
                title = "搜索封面",
                icon = Icons.Filled.Search,
                showChevron = false,
                onClick = onSearchCover
            )
            if (item.book.coverPath != null) {
                AppSheetActionRow(
                    title = if (canRestoreCover) "恢复原封面" else "移除封面",
                    supporting = if (canRestoreCover) "回到 EPUB 内置封面" else "回到默认渐变封面",
                    icon = if (canRestoreCover) Icons.Filled.Restore else Icons.Filled.HideImage,
                    showChevron = false,
                    onClick = onRemoveCover
                )
            }
            AppSheetDivider()
            AppSheetActionRow(
                title = "删除",
                icon = Icons.Filled.Delete,
                tint = MaterialTheme.colorScheme.error,
                iconTint = MaterialTheme.colorScheme.error,
                showChevron = false,
                onClick = onDelete
            )
        }
    }
}

@Composable
internal fun DeleteBookDialog(
    item: BookShelfItem?,
    onDismiss: () -> Unit,
    onConfirm: (BookShelfItem) -> Unit
) {
    item ?: return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除书籍", fontWeight = FontWeight.SemiBold) },
        text = { Text("确定要删除《${item.book.title}》吗？此操作不可恢复。") },
        confirmButton = {
            TextButton(onClick = { onConfirm(item) }) {
                Text("删除", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
internal fun SourceLanguagePickerDialog(
    item: BookShelfItem?,
    onDismiss: () -> Unit,
    onConfirm: (BookShelfItem, String) -> Unit
) {
    item ?: return
    var picked by remember(item.book.id) { mutableStateOf(item.book.sourceLanguage) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("本书原文语言", fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                listOf("zh" to "中文原版", "en" to "英文原版").forEach { (lang, label) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { picked = lang }
                            .padding(vertical = 8.dp)
                    ) {
                        RadioButton(selected = picked == lang, onClick = { picked = lang })
                        Text(label, fontSize = 15.sp, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(item, picked) }) {
                Text("确定", fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
internal fun ConfirmSourceLanguageDialog(
    selection: Pair<BookShelfItem, String>?,
    onDismiss: () -> Unit,
    onConfirm: (BookShelfItem, String) -> Unit
) {
    selection ?: return
    val (item, targetLang) = selection
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修正原文语言", fontWeight = FontWeight.SemiBold) },
        text = {
            Text(
                "将《${item.book.title}》的原文语言改为「${if (targetLang == "en") "英文原版" else "中文原版"}」？\n\n此操作会清空本书已生成的章节译文，并重置阅读模式为对应原文。"
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(item, targetLang) }) {
                Text("确认", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
