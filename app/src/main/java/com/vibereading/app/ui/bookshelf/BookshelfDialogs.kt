package com.vibereading.app.ui.bookshelf

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vibereading.app.data.image.BookImageStore
import com.vibereading.app.domain.model.BookGroup
import com.vibereading.app.domain.model.BookShelfItem
import com.vibereading.app.ui.components.AppAlertDialog
import com.vibereading.app.ui.components.AppContextMenu
import com.vibereading.app.ui.components.AppContextMenuDivider
import com.vibereading.app.ui.components.AppContextMenuOptionRow
import com.vibereading.app.ui.components.AppContextMenuRow
import com.vibereading.app.ui.components.AppContextMenuSubHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 上下文菜单内的页：主操作 / 移动到分组 / 本书原文语言。后两者同卡片内就地展开。 */
private enum class BookMenuPage { ACTIONS, GROUP, LANGUAGE }

/**
 * 书籍长按 / 列表「⋯」的上下文菜单（iOS 风锚定浮层）：
 * 紧凑书本摘要 + 分组动作，只保留单行标题；移动到分组 / 原文语言在同一卡片内（UIMenu 子菜单）
 * 就地展开，不切到另一种底部面板或遮罩。
 */
@Composable
internal fun BookActionsMenu(
    item: BookShelfItem,
    groups: List<BookGroup>,
    bookCounts: Map<Long, Int>,
    anchorRect: Rect,
    onDismiss: () -> Unit,
    onOpenBook: () -> Unit,
    onSelectGroup: (Long?) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onSelectCover: () -> Unit,
    onSearchCover: () -> Unit,
    onRemoveCover: () -> Unit,
    onDelete: () -> Unit
) {
    var page by remember(item.book.id) { mutableStateOf(BookMenuPage.ACTIONS) }
    // 内嵌封面备份是否存在：决定菜单显示「恢复原封面」还是「移除封面」（与 VM 用同一判据）。
    // 磁盘 stat 放 IO，菜单打开时只查一次；查询完成前不渲染该行，避免文案从「移除」跳成「恢复」
    val canRestoreCover by produceState<Boolean?>(
        initialValue = null,
        key1 = item.book.id,
        key2 = item.book.coverPath
    ) {
        value = withContext(Dispatchers.IO) {
            BookImageStore.canRestoreEmbeddedCover(item.book.id, item.book.coverPath)
        }
    }
    AppContextMenu(
        anchorRect = anchorRect,
        onDismissRequest = {
            page = BookMenuPage.ACTIONS
            onDismiss()
        },
        // 子菜单里按返回键先回主菜单，再按一次才关闭整个浮层
        onBackPress = {
            if (page != BookMenuPage.ACTIONS) {
                page = BookMenuPage.ACTIONS
                true
            } else {
                false
            }
        }
    ) {
        when (page) {
            BookMenuPage.GROUP -> {
                AppContextMenuSubHeader(
                    title = "移动到分组",
                    supporting = item.book.title,
                    onBack = { page = BookMenuPage.ACTIONS }
                )
                AppContextMenuDivider()
                AppContextMenuOptionRow(
                    title = "未分组",
                    selected = item.book.groupId == null,
                    onClick = { onSelectGroup(null) }
                )
                groups.forEach { group ->
                    AppContextMenuOptionRow(
                        title = group.name,
                        selected = item.book.groupId == group.id,
                        trailingText = "${bookCounts[group.id] ?: 0} 本",
                        onClick = { onSelectGroup(group.id) }
                    )
                }
            }

            BookMenuPage.LANGUAGE -> {
                AppContextMenuSubHeader(
                    title = "本书原文语言",
                    supporting = item.book.title,
                    onBack = { page = BookMenuPage.ACTIONS }
                )
                AppContextMenuDivider()
                listOf("zh" to "中文原版", "en" to "英文原版").forEach { (lang, label) ->
                    AppContextMenuOptionRow(
                        title = label,
                        selected = item.book.sourceLanguage == lang,
                        onClick = { onSelectLanguage(lang) }
                    )
                }
            }

            BookMenuPage.ACTIONS -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val coverShape = RoundedCornerShape(4.dp)
                    Box(
                        modifier = Modifier
                            .width(26.dp)
                            .height(26.dp / ShelfMetrics.CoverAspect)
                            .shadow(
                                elevation = 2.dp,
                                shape = coverShape,
                                ambientColor = Color.Black.copy(alpha = 0.06f),
                                spotColor = Color.Black.copy(alpha = 0.10f)
                            )
                            .clip(coverShape)
                    ) {
                        BookCover(
                            title = item.book.title,
                            coverPath = item.book.coverPath,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            item.book.title,
                            style = ShelfTypography.menuTitle,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(1.dp))
                        Text(
                            "${item.book.totalChapters} 章 · 已译 ${item.translatedCount} 章",
                            style = ShelfTypography.menuMeta,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                AppContextMenuDivider()
                AppContextMenuRow(
                    title = "开始阅读",
                    icon = Icons.Outlined.PlayArrow,
                    iconTint = MaterialTheme.colorScheme.primary,
                    onClick = onOpenBook
                )
                AppContextMenuDivider()
                AppContextMenuRow(
                    title = "本书原文语言",
                    icon = Icons.Outlined.Translate,
                    showChevron = true,
                    onClick = { page = BookMenuPage.LANGUAGE }
                )
                AppContextMenuRow(
                    title = "移动到分组",
                    icon = Icons.Outlined.Folder,
                    showChevron = true,
                    onClick = { page = BookMenuPage.GROUP }
                )
                AppContextMenuDivider()
                AppContextMenuRow(
                    title = if (item.book.coverPath == null) "设置封面" else "更换封面",
                    icon = Icons.Outlined.Image,
                    onClick = onSelectCover
                )
                AppContextMenuRow(
                    title = "搜索封面",
                    icon = Icons.Outlined.Search,
                    onClick = onSearchCover
                )
                val restoreCover = canRestoreCover
                if (item.book.coverPath != null && restoreCover != null) {
                    AppContextMenuRow(
                        title = if (restoreCover) "恢复原封面" else "移除封面",
                        icon = if (restoreCover) Icons.Outlined.Restore else Icons.Outlined.HideImage,
                        onClick = onRemoveCover
                    )
                }
                AppContextMenuDivider()
                AppContextMenuRow(
                    title = "删除",
                    icon = Icons.Outlined.Delete,
                    tint = MaterialTheme.colorScheme.error,
                    iconTint = MaterialTheme.colorScheme.error,
                    onClick = onDelete
                )
            }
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
    AppAlertDialog(
        title = "删除书籍",
        message = "确定要删除《${item.book.title}》吗？书籍内容、译文、进度和封面插图将被移除且不可恢复；已累计的阅读时长会保留在统计中。",
        confirmText = "删除",
        onConfirm = { onConfirm(item) },
        onDismissRequest = onDismiss,
        destructive = true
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
    AppAlertDialog(
        title = "修正原文语言",
        message = "将《${item.book.title}》的原文语言改为「${if (targetLang == "en") "英文原版" else "中文原版"}」？\n\n此操作会清空本书已生成的章节译文，并重置阅读模式为对应原文。",
        confirmText = "确认",
        onConfirm = { onConfirm(item, targetLang) },
        onDismissRequest = onDismiss,
        destructive = true
    )
}
