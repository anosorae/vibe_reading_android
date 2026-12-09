package com.vibereading.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.domain.model.ReplaceRule
import com.vibereading.app.ui.components.AppSwitch

/**
 * 替换净化规则列表页（二级菜单）：分组筛选、规则排序/启停/编辑/删除与添加 FAB。
 *
 * 与总开关/导入导出分开放置，导入入口不再被长规则列表压到页面底部。
 */
@Composable
fun TextReplaceRuleListScreen(vm: TextRuleViewModel, onBack: () -> Unit) {
    val state by vm.uiState.collectAsState()
    val scrollState = rememberScrollState()
    var showGroupManage by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<ReplaceRule?>(null) }

    // 编辑态下系统返回先回列表，不要直接退出规则列表页。
    BackHandler(enabled = state.draft != null) { vm.cancelEdit() }

    // 列表滚到下方再点「添加规则」时，编辑页不能继承滚动位置把顶部字段顶出屏幕；
    // 保存/删除后回到列表也回到顶部，方便看到提示条。
    LaunchedEffect(state.draft != null, state.notice) { scrollState.scrollTo(0) }

    SettingsDetailScaffold(
        title = "规则列表",
        subtitle = when {
            !state.loaded -> "正在读取规则…"
            state.rules.isEmpty() -> "还没有规则"
            else -> "共 ${state.rules.size} 条，按列表顺序链式执行"
        },
        onBack = onBack,
        scrollState = scrollState,
        floatingActionButton = {
            // 规则一多时底部按钮要滑很久才能点到；FAB 常驻，编辑态隐藏。
            if (state.loaded && state.draft == null && state.rules.isNotEmpty()) {
                FloatingActionButton(
                    onClick = vm::startNew,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = "添加规则",
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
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
                existingGroups = state.groups,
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
                title = "规则",
                subtitle = when {
                    state.rules.isEmpty() -> "规则会按列表顺序链式执行"
                    state.groupFilter == RuleGroupFilter.All -> "共 ${state.rules.size} 条，按列表顺序链式执行"
                    else -> "当前分组 ${state.visibleRules.size} 条 / 共 ${state.rules.size} 条"
                },
                icon = Icons.Outlined.FormatListNumbered,
                iconTint = MaterialTheme.colorScheme.primary
            ) {
                if (state.rules.isEmpty()) {
                    EmptyRulesHint(onAdd = vm::startNew)
                } else {
                    RuleGroupFilterRow(
                        state = state,
                        onSelect = vm::setGroupFilter,
                        onManage = { showGroupManage = true }
                    )
                    Spacer(Modifier.height(10.dp))
                    if (state.visibleRules.isEmpty()) {
                        FilteredEmptyHint(onShowAll = { vm.setGroupFilter(RuleGroupFilter.All) })
                    } else {
                        state.visibleRules.forEachIndexed { index, rule ->
                            if (index > 0) SectionDivider()
                            val globalIndex = state.rules.indexOfFirst { it.id == rule.id }
                            RuleRow(
                                index = if (globalIndex >= 0) globalIndex else index,
                                rule = rule,
                                canMoveUp = index > 0,
                                canMoveDown = index < state.visibleRules.lastIndex,
                                onToggle = { enabled -> vm.setEnabledForRule(rule.id, enabled) },
                                onMoveUp = { vm.move(rule.id, -1) },
                                onMoveDown = { vm.move(rule.id, 1) },
                                onEdit = { vm.edit(rule.id) },
                                onDelete = { pendingDelete = rule }
                            )
                        }
                    }
                }
            }
        }
        // 给右下角 FAB 留出滚动余量，末条规则不会被遮住。
        Spacer(Modifier.height(96.dp))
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

    if (showGroupManage) {
        TextRuleGroupManageDialog(
            groups = state.groups,
            rules = state.rules,
            onRename = vm::renameGroup,
            onDelete = vm::deleteGroup,
            onDismiss = { showGroupManage = false }
        )
    }
}

@Composable
private fun RuleGroupFilterRow(
    state: TextRuleUiState,
    onSelect: (RuleGroupFilter) -> Unit,
    onManage: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RuleGroupChip(
                label = "全部",
                selected = state.groupFilter == RuleGroupFilter.All,
                onClick = { onSelect(RuleGroupFilter.All) },
                count = state.rules.size
            )
            val enabledCount = state.rules.count { it.isEnabled }
            RuleGroupChip(
                label = "启用",
                selected = state.groupFilter == RuleGroupFilter.Enabled,
                onClick = { onSelect(RuleGroupFilter.Enabled) },
                count = enabledCount
            )
            RuleGroupChip(
                label = "未启用",
                selected = state.groupFilter == RuleGroupFilter.Disabled,
                onClick = { onSelect(RuleGroupFilter.Disabled) },
                count = state.rules.size - enabledCount
            )
            val ungroupedCount = state.rules.count { it.groupName == null }
            if (ungroupedCount > 0) {
                RuleGroupChip(
                    label = "未分组",
                    selected = state.groupFilter == RuleGroupFilter.Ungrouped,
                    onClick = { onSelect(RuleGroupFilter.Ungrouped) },
                    count = ungroupedCount
                )
            }
            state.groups.forEach { group ->
                RuleGroupChip(
                    label = group,
                    selected = state.groupFilter == RuleGroupFilter.Named(group),
                    onClick = { onSelect(RuleGroupFilter.Named(group)) },
                    count = state.rules.count { it.groupName == group }
                )
            }
        }
        if (state.groups.isNotEmpty()) {
            TextButton(
                onClick = onManage,
                modifier = Modifier.padding(start = 4.dp)
            ) {
                Text("管理", fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun FilteredEmptyHint(onShowAll: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "此筛选下暂无规则",
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        TextButton(onClick = onShowAll) {
            Text("查看全部规则", fontSize = 12.sp)
        }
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
            "例如把「请收藏本站」替换为空，或回到上一页从文件/网络导入规则 JSON。",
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
    var actionsExpanded by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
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
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onEdit)
            )
            Spacer(Modifier.width(8.dp))
            AppSwitch(checked = rule.isEnabled, onCheckedChange = onToggle)
            Spacer(Modifier.width(2.dp))
            Box {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable { actionsExpanded = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = "更多操作",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(
                    expanded = actionsExpanded,
                    onDismissRequest = { actionsExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("上移") },
                        enabled = canMoveUp,
                        onClick = {
                            actionsExpanded = false
                            onMoveUp()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("下移") },
                        enabled = canMoveDown,
                        onClick = {
                            actionsExpanded = false
                            onMoveDown()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("编辑") },
                        onClick = {
                            actionsExpanded = false
                            onEdit()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            actionsExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
        Text(
            ruleSummary(rule),
            fontSize = 11.sp,
            lineHeight = 15.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(Modifier.height(5.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PatternCapsule(
                label = "查",
                value = rule.pattern,
                modifier = Modifier.weight(1f)
            )
            PatternCapsule(
                label = "替",
                value = rule.replacement.ifEmpty { "（删除匹配内容）" },
                muted = rule.replacement.isEmpty(),
                modifier = Modifier.weight(1f)
            )
        }

        if (validationError != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                validationError,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        val scopeText = scopeSummary(rule)
        if (scopeText != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                scopeText,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 查找/替换各自一枚胶囊：单字符标签 + 单行等宽内容，详情交给编辑器。 */
@Composable
private fun PatternCapsule(
    label: String,
    value: String,
    muted: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                modifier = Modifier.width(16.dp),
                fontSize = 10.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                value,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                fontFamily = FontFamily.Monospace,
                color = if (muted) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

private fun ruleSummary(rule: ReplaceRule): String = buildList {
    add(if (rule.isRegex) "正则" else "纯文本")
    if (rule.scopeContent) add("正文")
    if (rule.scopeTitle) add("标题")
    if (!rule.scopeContent && !rule.scopeTitle) add("未选择作用面")
    if (rule.scope.isNullOrBlank() && rule.excludeScope.isNullOrBlank()) add("全部书籍")
    rule.groupName?.let { add(it) }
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
