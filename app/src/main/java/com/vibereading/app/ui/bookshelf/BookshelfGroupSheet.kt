package com.vibereading.app.ui.bookshelf

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.domain.model.BookGroup
import com.vibereading.app.domain.model.BookShelfItem
import com.vibereading.app.ui.components.AppBottomSheet
import com.vibereading.app.ui.components.AppControlShape
import com.vibereading.app.ui.components.AppSheetActionRow
import com.vibereading.app.ui.components.AppSheetDivider
import com.vibereading.app.ui.components.AppSheetHeader

/**
 * 书架分组管理面板：新建、重命名、删除与顺序调整。
 *
 * 顺序调整沿用规则列表的「⋮ → 上移/下移」交互，不引入拖拽依赖；
 * 书籍数由书架 UI 从全量条目派生，面板本身不查库。
 */
@Composable
internal fun ShelfGroupManageSheet(
    groups: List<BookGroup>,
    bookCounts: Map<Long, Int>,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
    onRename: (Long, String) -> Unit,
    onDelete: (Long) -> Unit,
    onMove: (Long, Boolean) -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<BookGroup?>(null) }
    var deletingGroup by remember { mutableStateOf<BookGroup?>(null) }

    AppBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            AppSheetHeader(
                title = "分组管理",
                supporting = groups.size.takeIf { it > 0 }?.let { "共 $it 个分组" }
            )
            Spacer(Modifier.height(10.dp))
            AppSheetDivider()
            AppSheetActionRow(
                title = "新建分组",
                icon = Icons.Filled.Add,
                iconTint = MaterialTheme.colorScheme.primary,
                showChevron = false,
                onClick = { showCreateDialog = true }
            )
            if (groups.isEmpty()) {
                AppSheetDivider()
                Box(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 22.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "还没有分组",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    groups.forEachIndexed { index, group ->
                        AppSheetDivider()
                        ShelfGroupManageRow(
                            group = group,
                            bookCount = bookCounts[group.id] ?: 0,
                            canMoveUp = index > 0,
                            canMoveDown = index < groups.lastIndex,
                            onMoveUp = { onMove(group.id, true) },
                            onMoveDown = { onMove(group.id, false) },
                            onRename = { editingGroup = group },
                            onDelete = { deletingGroup = group }
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        ShelfGroupEditDialog(
            group = null,
            existingNames = groups.map { it.name }.toSet(),
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                onCreate(name)
                showCreateDialog = false
            }
        )
    }
    editingGroup?.let { group ->
        ShelfGroupEditDialog(
            group = group,
            existingNames = groups.map { it.name }.toSet(),
            onDismiss = { editingGroup = null },
            onConfirm = { name ->
                onRename(group.id, name)
                editingGroup = null
            }
        )
    }
    deletingGroup?.let { group ->
        DeleteShelfGroupDialog(
            group = group,
            bookCount = bookCounts[group.id] ?: 0,
            onDismiss = { deletingGroup = null },
            onConfirm = {
                onDelete(group.id)
                deletingGroup = null
            }
        )
    }
}

@Composable
private fun ShelfGroupManageRow(
    group: BookGroup,
    bookCount: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                group.name,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "$bookCount 本书",
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Box {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clickable { menuExpanded = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.MoreVert,
                    contentDescription = "分组操作 ${group.name}",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                DropdownMenuItem(
                    text = { Text("上移") },
                    enabled = canMoveUp,
                    onClick = { menuExpanded = false; onMoveUp() }
                )
                DropdownMenuItem(
                    text = { Text("下移") },
                    enabled = canMoveDown,
                    onClick = { menuExpanded = false; onMoveDown() }
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("重命名") },
                    onClick = { menuExpanded = false; onRename() }
                )
                DropdownMenuItem(
                    text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                    onClick = { menuExpanded = false; onDelete() }
                )
            }
        }
    }
}

@Composable
private fun ShelfGroupEditDialog(
    group: BookGroup?,
    existingNames: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(group?.id) { mutableStateOf(group?.name.orEmpty()) }
    val trimmed = name.trim()
    // 重名只允许「改回自己原来的名字」以外的场景；重名会让下拉与筛选无法区分
    val duplicate = trimmed.isNotEmpty() && trimmed != group?.name && trimmed in existingNames
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (group == null) "新建分组" else "重命名分组", fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("分组名称") },
                    singleLine = true,
                    shape = AppControlShape,
                    isError = duplicate,
                    modifier = Modifier.fillMaxWidth()
                )
                if (duplicate) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "已存在同名分组",
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = trimmed.isNotEmpty() && !duplicate,
                onClick = { onConfirm(trimmed) }
            ) { Text("保存", fontWeight = FontWeight.Medium) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun DeleteShelfGroupDialog(
    group: BookGroup,
    bookCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除分组", fontWeight = FontWeight.SemiBold) },
        text = {
            Text("删除「${group.name}」后，组内 $bookCount 本书会回到「未分组」，书籍本身不会被删除。")
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("删除", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/**
 * 书籍分组选择面板：单分组归属，选中即生效。
 */
@Composable
internal fun ShelfGroupPickerSheet(
    item: BookShelfItem,
    groups: List<BookGroup>,
    bookCounts: Map<Long, Int>,
    onDismiss: () -> Unit,
    onSelect: (Long?) -> Unit
) {
    AppBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            AppSheetHeader(title = item.book.title, supporting = "选择分组")
            Spacer(Modifier.height(10.dp))
            AppSheetDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                ShelfGroupPickerRow(
                    label = "未分组",
                    count = null,
                    selected = item.book.groupId == null,
                    onClick = { onSelect(null) }
                )
                groups.forEach { group ->
                    AppSheetDivider()
                    ShelfGroupPickerRow(
                        label = group.name,
                        count = bookCounts[group.id] ?: 0,
                        selected = item.book.groupId == group.id,
                        onClick = { onSelect(group.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ShelfGroupPickerRow(
    label: String,
    count: Int?,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (selected) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (count != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    "$count 本书",
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
