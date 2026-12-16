package com.vibereading.app.ui.bookshelf

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.domain.model.BookGroup
import com.vibereading.app.domain.model.BookShelfItem
import com.vibereading.app.domain.model.ShelfGroupFilter
import com.vibereading.app.ui.components.AppDropdownMenu
import com.vibereading.app.ui.components.AppPageTitle
import com.vibereading.app.ui.components.GlassCircleButton
import com.vibereading.app.ui.components.appCardColor
import com.vibereading.app.ui.theme.LocalIsDarkTheme

/**
 * 书架顶栏：大标题「书架」+ 两个玻璃圆钮（搜索、布局切换）。
 * 去掉旧版品牌副标题：标题下不挂任何小字说明。
 */
@Composable
internal fun BookshelfTopBar(
    stableInsets: WindowInsets,
    searchExpanded: Boolean,
    searchText: String,
    layout: String,
    onSearchTextChange: (String) -> Unit,
    onToggleSearch: () -> Unit,
    onToggleLayout: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            // 只吃顶部（横向留给刘海屏）。用整份 stableInsets 会把导航栏高度也加进来。
            .windowInsetsPadding(stableInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(start = ShelfMetrics.HeaderPadding, end = ShelfMetrics.HeaderPadding, top = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppPageTitle("书架", modifier = Modifier.weight(1f))
            GlassCircleButton(
                icon = Icons.Filled.Search,
                contentDescription = "搜索",
                onClick = onToggleSearch
            )
            Spacer(Modifier.width(ShelfMetrics.HeaderButtonGap))
            GlassCircleButton(
                // 图标画的是「切过去会变成什么」，不是当前状态
                icon = if (layout == "grid") Icons.AutoMirrored.Filled.FormatListBulleted else Icons.Filled.GridView,
                contentDescription = if (layout == "grid") "切换列表" else "切换网格",
                onClick = onToggleLayout
            )
        }
        AnimatedVisibility(visible = searchExpanded, enter = fadeIn(), exit = fadeOut()) {
            TextField(
                value = searchText,
                onValueChange = onSearchTextChange,
                placeholder = {
                    Text(
                        "搜索书名",
                        style = ShelfTypography.searchText,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(20.dp),
                textStyle = ShelfTypography.searchText,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = appCardColor(),
                    unfocusedContainerColor = appCardColor(),
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
            )
        }
    }
}

@Composable
internal fun BoxScope.BookshelfContent(
    state: BookshelfUiState,
    searchText: String,
    coverTransition: @Composable (Long) -> Modifier,
    bottomChromePadding: Dp,
    onOpenBook: (Long) -> Unit,
    onLongClickBook: (BookShelfItem, Rect) -> Unit,
    onMoreClickBook: (BookShelfItem, Rect) -> Unit,
    onSort: (String) -> Unit,
    onToggleOrder: (String) -> Unit,
    onSelectGroupFilter: (Long) -> Unit,
    onManageGroups: () -> Unit
) {
    when {
        // 首帧数据未到：骨架屏顶住版面，避免先闪一下空态
        state.isInitialLoading -> ShelfSkeleton()

        state.isLoading -> CircularProgressIndicator(
            modifier = Modifier.align(Alignment.Center),
            color = MaterialTheme.colorScheme.primary
        )

        state.items.isEmpty() -> EmptyShelf()
        else -> Column(modifier = Modifier.fillMaxSize()) {
            SortBar(
                sort = state.sort,
                sortOrder = state.sortOrder,
                groups = state.groups,
                groupFilter = state.groupFilter,
                onSort = onSort,
                onToggleOrder = onToggleOrder,
                onSelectGroupFilter = onSelectGroupFilter,
                onManageGroups = onManageGroups
            )
            when {
                state.filteredItems.isEmpty() -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        emptyFilterMessage(state, searchText),
                        style = ShelfTypography.pillSecondary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                state.layout == "grid" -> BooksGrid(
                    items = state.filteredItems,
                    coverTransition = coverTransition,
                    bottomChromePadding = bottomChromePadding,
                    onOpenBook = onOpenBook,
                    onLongClickBook = onLongClickBook
                )

                else -> BooksList(
                    items = state.filteredItems,
                    coverTransition = coverTransition,
                    bottomChromePadding = bottomChromePadding,
                    onOpenBook = onOpenBook,
                    onLongClickBook = onLongClickBook,
                    onMoreClickBook = onMoreClickBook
                )
            }
        }
    }
}

/**
 * 空结果文案：搜索优先；否则区分「未分组 / 指定分组还没有书」，
 * 避免用户误以为书被删了。
 */
private fun emptyFilterMessage(state: BookshelfUiState, searchText: String): String = when {
    searchText.isNotBlank() -> "没有匹配「$searchText」的书籍"
    state.groupFilter == ShelfGroupFilter.UNGROUPED -> "未分组还没有书籍"
    state.groupFilter > 0 -> {
        val groupName = state.groups.firstOrNull { it.id == state.groupFilter }?.name
        if (groupName != null) "「$groupName」分组还没有书籍" else "该分组还没有书籍"
    }
    else -> "没有可显示的书籍"
}

@Composable
private fun EmptyShelf() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.AutoMirrored.Filled.MenuBook,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.outline
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "书架空空如也",
                fontSize = 18.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "点击右下角 + 上传 TXT / EPUB 书籍",
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun BooksGrid(
    items: List<BookShelfItem>,
    coverTransition: @Composable (Long) -> Modifier,
    bottomChromePadding: Dp,
    onOpenBook: (Long) -> Unit,
    onLongClickBook: (BookShelfItem, Rect) -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val columns = shelfColumns(maxWidth)
        val cardWidth = shelfCardWidth(maxWidth, columns)
        val coverHeight = cardWidth / ShelfMetrics.CoverAspect
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            // 底部余量给玻璃底栏：最后一排书卡能完整滚出栏体
            contentPadding = PaddingValues(
                start = ShelfMetrics.PagePadding,
                end = ShelfMetrics.PagePadding,
                top = 2.dp,
                bottom = bottomChromePadding + 12.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(ShelfMetrics.GridSpacing),
            verticalArrangement = Arrangement.spacedBy(ShelfMetrics.GridRowSpacing)
        ) {
            items(items, key = { it.book.id }) { item ->
                BookGridCard(
                    item = item,
                    onClick = { onOpenBook(item.book.id) },
                    onLongClick = { rect -> onLongClickBook(item, rect) },
                    coverHeight = coverHeight,
                    coverModifier = coverTransition(item.book.id)
                )
            }
        }
    }
}

@Composable
private fun BooksList(
    items: List<BookShelfItem>,
    coverTransition: @Composable (Long) -> Modifier,
    bottomChromePadding: Dp,
    onOpenBook: (Long) -> Unit,
    onLongClickBook: (BookShelfItem, Rect) -> Unit,
    onMoreClickBook: (BookShelfItem, Rect) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ShelfMetrics.PagePadding,
            end = ShelfMetrics.PagePadding,
            top = 0.dp,
            bottom = bottomChromePadding + 12.dp
        )
    ) {
        itemsIndexed(items, key = { _, item -> item.book.id }) { index, item ->
            BookRow(
                item = item,
                onClick = { onOpenBook(item.book.id) },
                onLongClick = { rect -> onLongClickBook(item, rect) },
                onMoreClick = { rect -> onMoreClickBook(item, rect) },
                showDivider = index < items.lastIndex,
                coverModifier = coverTransition(item.book.id)
            )
        }
    }
}

@Composable
internal fun BoxScope.ShelfMessageBanner(message: String?) {
    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn() + slideInVertically { -it },
        exit = fadeOut() + slideOutVertically { -it },
        modifier = Modifier.align(Alignment.TopCenter).padding(16.dp)
    ) {
        if (message != null) {
            val failed = message.contains("失败")
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (failed) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.secondaryContainer,
                tonalElevation = 4.dp
            ) {
                Text(
                    message,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    color = if (failed) MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.onSecondaryContainer,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

/**
 * 排序/筛选行：两枚轻玻璃胶囊（排序、分组筛选）。
 * 「管理分组…」收在分组下拉末尾，保证没有分组时也有创建入口。
 */
@Composable
private fun SortBar(
    sort: String,
    sortOrder: String,
    groups: List<BookGroup>,
    groupFilter: Long,
    onSort: (String) -> Unit,
    onToggleOrder: (String) -> Unit,
    onSelectGroupFilter: (Long) -> Unit,
    onManageGroups: () -> Unit
) {
    val options = listOf(
        ShelfSort.RECENT to "最近阅读",
        ShelfSort.TITLE to "书名",
        ShelfSort.CREATED to "上传时间"
    )
    var menuExpanded by remember { mutableStateOf(false) }
    val currentLabel = options.firstOrNull { it.first == sort }?.second ?: "最近阅读"
    val isDesc = sortOrder == SortOrder.DESC
    val pillShape = RoundedCornerShape(17.dp)
    // 轻量浅灰胶囊：无描边、无投影，不与书封抢视觉重量
    val pillColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(
        alpha = if (LocalIsDarkTheme.current) 0.14f else 0.08f
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = ShelfMetrics.HeaderPadding,
                end = ShelfMetrics.HeaderPadding,
                top = ShelfMetrics.SortRowTopPadding,
                bottom = ShelfMetrics.SortRowBottomPadding
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = pillShape,
            color = pillColor,
            tonalElevation = 0.dp
        ) {
            Row(
                modifier = Modifier.height(34.dp).padding(start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable { onToggleOrder(if (isDesc) SortOrder.ASC else SortOrder.DESC) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.SwapVert,
                        contentDescription = "切换排序方向",
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { menuExpanded = true }
                            .padding(end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            currentLabel,
                            style = ShelfTypography.pillLabel,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Icon(
                            Icons.Filled.ArrowDropDown,
                            contentDescription = "排序方式",
                            modifier = Modifier.size(17.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AppDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        options.forEach { (key, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = { menuExpanded = false; onSort(key) }
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        GroupFilterMenu(
            groups = groups,
            groupFilter = groupFilter,
            onSelect = onSelectGroupFilter,
            onManage = onManageGroups,
            pillShape = pillShape,
            pillColor = pillColor
        )
    }
}

@Composable
private fun GroupFilterMenu(
    groups: List<BookGroup>,
    groupFilter: Long,
    onSelect: (Long) -> Unit,
    onManage: () -> Unit,
    pillShape: RoundedCornerShape,
    pillColor: Color
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            shape = pillShape,
            color = pillColor,
            tonalElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .height(34.dp)
                    .clip(pillShape)
                    .clickable { expanded = true }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    groupFilterLabel(groups, groupFilter),
                    style = ShelfTypography.pillSecondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 108.dp)
                )
                Spacer(Modifier.width(3.dp))
                Icon(
                    Icons.Filled.ArrowDropDown,
                    contentDescription = "选择分组",
                    modifier = Modifier.size(17.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        AppDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("全部分组") },
                onClick = { expanded = false; onSelect(ShelfGroupFilter.ALL) }
            )
            DropdownMenuItem(
                text = { Text("未分组") },
                onClick = { expanded = false; onSelect(ShelfGroupFilter.UNGROUPED) }
            )
            groups.forEach { group ->
                DropdownMenuItem(
                    text = { Text(group.name) },
                    onClick = { expanded = false; onSelect(group.id) }
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("管理分组…") },
                onClick = { expanded = false; onManage() }
            )
        }
    }
}

/** 分组筛选当前值 → 文案；分组被删除的瞬间回退到「全部分组」。 */
private fun groupFilterLabel(groups: List<BookGroup>, filter: Long): String = when (filter) {
    ShelfGroupFilter.ALL -> "全部分组"
    ShelfGroupFilter.UNGROUPED -> "未分组"
    else -> groups.firstOrNull { it.id == filter }?.name ?: "全部分组"
}
