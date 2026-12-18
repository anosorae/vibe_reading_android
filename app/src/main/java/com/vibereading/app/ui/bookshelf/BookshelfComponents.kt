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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
@OptIn(ExperimentalComposeUiApi::class)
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
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(searchExpanded) {
        if (searchExpanded) {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }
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
                trailingIcon = if (searchText.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = { onSearchTextChange("") },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "清除搜索",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    null
                },
                singleLine = true,
                shape = RoundedCornerShape(20.dp),
                textStyle = ShelfTypography.searchText,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = appCardColor(),
                    unfocusedContainerColor = appCardColor(),
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .focusRequester(focusRequester)
            )
        }
    }
}

@Composable
internal fun BoxScope.BookshelfContent(
    state: BookshelfUiState,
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
    // 网格与列表各自保留滚动状态，同时把「首个可见项偏移」映射为排序行收紧进度；
    // 两个视图共用同一套收紧逻辑，切换布局时状态不会丢。
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()
    val collapseDistancePx = with(LocalDensity.current) {
        ShelfMetrics.SortRowCollapseDistance.toPx()
    }
    val collapseFraction: () -> Float = {
        val offsetPx = if (state.layout == "grid") {
            if (gridState.firstVisibleItemIndex > 0) collapseDistancePx
            else gridState.firstVisibleItemScrollOffset.toFloat()
        } else {
            if (listState.firstVisibleItemIndex > 0) collapseDistancePx
            else listState.firstVisibleItemScrollOffset.toFloat()
        }
        sortRowCollapseFraction(offsetPx, collapseDistancePx)
    }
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
                collapseFraction = collapseFraction,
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
                        emptyFilterMessage(state),
                        style = ShelfTypography.emptyBody,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                state.layout == "grid" -> BooksGrid(
                    state = gridState,
                    items = state.filteredItems,
                    coverTransition = coverTransition,
                    bottomChromePadding = bottomChromePadding,
                    onOpenBook = onOpenBook,
                    onLongClickBook = onLongClickBook
                )

                else -> BooksList(
                    state = listState,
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
private fun emptyFilterMessage(state: BookshelfUiState): String {
    val query = state.searchQuery
    return when {
        query.isNotBlank() -> "没有匹配「$query」的书籍"
        state.groupFilter == ShelfGroupFilter.UNGROUPED -> "未分组还没有书籍"
        state.groupFilter > 0 -> {
            val groupName = state.groups.firstOrNull { it.id == state.groupFilter }?.name
            if (groupName != null) "「$groupName」分组还没有书籍" else "该分组还没有书籍"
        }
        else -> "没有可显示的书籍"
    }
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
                style = ShelfTypography.emptyTitle,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "点击右下角 + 上传 TXT / EPUB 书籍",
                style = ShelfTypography.emptyBody,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun BooksGrid(
    state: LazyGridState,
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
            state = state,
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            // 底部余量给玻璃底栏：最后一排书卡能完整滚出栏体
            contentPadding = PaddingValues(
                start = ShelfMetrics.PagePadding,
                end = ShelfMetrics.PagePadding,
                top = 0.dp,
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
    state: LazyListState,
    items: List<BookShelfItem>,
    coverTransition: @Composable (Long) -> Modifier,
    bottomChromePadding: Dp,
    onOpenBook: (Long) -> Unit,
    onLongClickBook: (BookShelfItem, Rect) -> Unit,
    onMoreClickBook: (BookShelfItem, Rect) -> Unit
) {
    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ShelfMetrics.PagePadding,
            end = ShelfMetrics.PagePadding,
            top = 0.dp,
            bottom = bottomChromePadding + 12.dp
        )
    ) {
        items(items, key = { it.book.id }) { item ->
            BookRow(
                item = item,
                onClick = { onOpenBook(item.book.id) },
                onLongClick = { rect -> onLongClickBook(item, rect) },
                onMoreClick = { rect -> onMoreClickBook(item, rect) },
                coverModifier = coverTransition(item.book.id)
            )
        }
    }
}

@Composable
internal fun BoxScope.ShelfMessageBanner(message: ShelfMessage?) {
    // 退出动画期间 message 已置空，保留最后一条非空消息让横幅滑出时仍有内容
    val display = remember { mutableStateOf<ShelfMessage?>(null) }
    LaunchedEffect(message) {
        if (message != null) display.value = message
    }
    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn() + slideInVertically { -it },
        exit = fadeOut() + slideOutVertically { -it },
        modifier = Modifier.align(Alignment.TopCenter).padding(16.dp)
    ) {
        display.value?.let { shown ->
            val failed = shown.isError
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (failed) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.secondaryContainer,
                tonalElevation = 4.dp
            ) {
                Text(
                    shown.text,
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
 *
 * 视觉上仍是 34dp 高胶囊，但外层点击热区有 48dp 高（满足最小触摸目标）；
 * 胶囊背景用 drawBehind 在 48dp 热区里居中绘制，顶部对齐统计页首张卡片；
 * 列表向下滚动时整行从 61dp 收紧到 48dp，顶部留白收掉同时胶囊视觉上提（触控热区不缩）。
 */
@Composable
private fun SortBar(
    sort: String,
    sortOrder: String,
    groups: List<BookGroup>,
    groupFilter: Long,
    collapseFraction: () -> Float,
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
    val collapse = collapseFraction()
    val topPadding = ShelfMetrics.SortRowTopPadding * (1f - collapse)
    val bottomPadding = ShelfMetrics.SortRowBottomPadding * (1f - collapse)
    val pillLift = ShelfMetrics.SortPillMaxLift * collapse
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
                top = topPadding,
                bottom = bottomPadding
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        PillContainer(pillColor = pillColor, pillLift = pillLift) {
            Row(
                modifier = Modifier.height(ShelfMetrics.SortRowTouchHeight),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .height(ShelfMetrics.SortRowTouchHeight)
                        .width(40.dp)
                        .clip(CircleShape)
                        .clickable(
                            onClickLabel = if (isDesc) "切换为升序" else "切换为降序",
                            role = Role.Button
                        ) { onToggleOrder(if (isDesc) SortOrder.ASC else SortOrder.DESC) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.SwapVert,
                        contentDescription = "按${currentLabel}${if (isDesc) "降序" else "升序"}",
                        modifier = Modifier.size(15.dp).pillLift(pillLift),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box {
                    Row(
                        modifier = Modifier
                            .height(ShelfMetrics.SortRowTouchHeight)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClickLabel = "选择排序方式", role = Role.Button) {
                                menuExpanded = true
                            }
                            .padding(start = 2.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.pillLift(pillLift),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                currentLabel,
                                style = ShelfTypography.pillLabel,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 84.dp)
                            )
                            Icon(
                                Icons.Filled.ArrowDropDown,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    AppDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        options.forEach { (key, label) ->
                            DropdownMenuItem(
                                text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.semantics { selected = sort == key },
                                onClick = { menuExpanded = false; onSort(key) }
                            )
                        }
                    }
                }
            }
        }
        GroupFilterMenu(
            groups = groups,
            groupFilter = groupFilter,
            onSelect = onSelectGroupFilter,
            onManage = onManageGroups,
            pillColor = pillColor,
            pillLift = pillLift
        )
    }
}

/** 仅移动胶囊内视觉内容，不改变外层 48dp 点击热区（避免上提后与顶栏按钮热区重叠）。 */
private fun Modifier.pillLift(lift: Dp): Modifier = graphicsLayer {
    translationY = -lift.toPx()
}

/** 48dp 点击热区 + 34dp 胶囊底；胶囊底随 [pillLift] 上提，内部内容由调用方同步上移。 */
@Composable
private fun PillContainer(
    pillColor: Color,
    modifier: Modifier = Modifier,
    pillLift: Dp = 0.dp,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .height(ShelfMetrics.SortRowTouchHeight)
            .drawBehind {
                val pillHeightPx = ShelfMetrics.SortPillHeight.toPx()
                val centeredTop = (size.height - pillHeightPx) / 2f
                val top = (centeredTop - pillLift.toPx()).coerceIn(0f, centeredTop)
                drawRoundRect(
                    color = pillColor,
                    topLeft = Offset(0f, top),
                    size = Size(size.width, pillHeightPx),
                    cornerRadius = CornerRadius(pillHeightPx / 2f, pillHeightPx / 2f)
                )
            },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun GroupFilterMenu(
    groups: List<BookGroup>,
    groupFilter: Long,
    onSelect: (Long) -> Unit,
    onManage: () -> Unit,
    pillColor: Color,
    pillLift: Dp
) {
    var expanded by remember { mutableStateOf(false) }
    val pillShape = RoundedCornerShape(17.dp)
    Box {
        PillContainer(pillColor = pillColor, pillLift = pillLift) {
            Row(
                modifier = Modifier
                    .height(ShelfMetrics.SortRowTouchHeight)
                    .clip(pillShape)
                    .clickable(onClickLabel = "选择分组", role = Role.Button) { expanded = true }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.pillLift(pillLift),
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
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        AppDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("全部分组") },
                modifier = Modifier.semantics { selected = groupFilter == ShelfGroupFilter.ALL },
                onClick = { expanded = false; onSelect(ShelfGroupFilter.ALL) }
            )
            DropdownMenuItem(
                text = { Text("未分组") },
                modifier = Modifier.semantics { selected = groupFilter == ShelfGroupFilter.UNGROUPED },
                onClick = { expanded = false; onSelect(ShelfGroupFilter.UNGROUPED) }
            )
            groups.forEach { group ->
                DropdownMenuItem(
                    text = { Text(group.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.semantics { selected = groupFilter == group.id },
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
