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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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

/**
 * 书架分组管理面板：新建、重命名、删除与顺序调整。
 *
 * 顺序调整沿用规则列表的「⋮ → 上移/下移」交互，不引入拖拽依赖；
 * 书籍数由书架 UI 从全量条目派生，面板本身不查库。
 */
@OptIn(ExperimentalMaterial3Api::class)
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                "分组管理",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
            Text(
                if (groups.isEmpty()) "还没有分组，先创建一个来整理书架" else "共 ${groups.size} 个分组",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Spacer(Modifier.height(8.dp))
            ListItem(
                headlineContent = { Text("新建分组") },
                leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
                modifier = Modifier.clickable { showCreateDialog = true }
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                groups.forEachIndexed { index, group ->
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
            Spacer(Modifier.height(12.dp))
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
            .padding(start = 20.dp, end = 12.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                group.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "$bookCount 本书",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(32.dp)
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
        title = { Text(if (group == null) "新建分组" else "重命名分组") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("分组名称") },
                    singleLine = true,
                    isError = duplicate,
                    modifier = Modifier.fillMaxWidth()
                )
                if (duplicate) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "已存在同名分组",
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = trimmed.isNotEmpty() && !duplicate,
                onClick = { onConfirm(trimmed) }
            ) { Text("保存") }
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
        title = { Text("删除分组") },
        text = {
            Text("删除「${group.name}」后，组内 $bookCount 本书会回到「未分组」，书籍本身不会被删除。")
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("删除", color = MaterialTheme.colorScheme.error)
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
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShelfGroupPickerSheet(
    item: BookShelfItem,
    groups: List<BookGroup>,
    bookCounts: Map<Long, Int>,
    onDismiss: () -> Unit,
    onSelect: (Long?) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                item.book.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
            Text(
                "选择书籍所属分组",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Spacer(Modifier.height(8.dp))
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
                    ShelfGroupPickerRow(
                        label = group.name,
                        count = bookCounts[group.id] ?: 0,
                        selected = item.book.groupId == group.id,
                        onClick = { onSelect(group.id) }
                    )
                }
                if (groups.isEmpty()) {
                    Text(
                        "暂无分组，可在书架排序行的「分组」菜单中创建。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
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
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (count != null) {
                Text(
                    "$count 本书",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
