package com.vibereading.app.ui.bookshelf

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.vibereading.app.domain.model.BookShelfItem
import com.vibereading.app.log.AppLog
import com.vibereading.app.ui.theme.LocalIsDarkTheme
import com.vibereading.app.ui.theme.LocalStableSystemBarInsets
import com.vibereading.app.ui.theme.applySystemBarAppearance

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun BookshelfScreen(
    vm: BookshelfViewModel,
    onOpenBook: (Long) -> Unit,
    coverTransition: @Composable (Long) -> Modifier = { Modifier },
    bottomChromePadding: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val state by vm.uiState.collectAsState()
    val context = LocalContext.current

    var menuBook by remember { mutableStateOf<BookShelfItem?>(null) }
    var confirmDeleteBook by remember { mutableStateOf<BookShelfItem?>(null) }
    var sourceLangPickerBook by remember { mutableStateOf<BookShelfItem?>(null) }
    var confirmSourceLang by remember { mutableStateOf<Pair<BookShelfItem, String>?>(null) }
    var groupManageVisible by remember { mutableStateOf(false) }
    var groupPickerBook by remember { mutableStateOf<BookShelfItem?>(null) }
    var searchExpanded by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }

    // 封面图片选择器：image/* 走 SAF（零权限）；pendingCoverBookId 记住长按的是哪本书，
    // 因为选择器返回时菜单已关闭、menuBook 已置空
    var pendingCoverBookId by remember { mutableStateOf<Long?>(null) }
    val coverLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val bookId = pendingCoverBookId
        pendingCoverBookId = null
        if (uri != null && bookId != null) vm.setCover(context, bookId, uri)
    }

    val message = state.shelfMessage
    LaunchedEffect(message) {
        if (message != null) {
            kotlinx.coroutines.delay(4000)
            vm.clearMessage()
        }
    }

    // 外部应用「打开方式 / 分享」导入成功：自动进入阅读器打开新书。
    // ＋按钮上传不置位这个标记，行为与之前一致。
    val pendingOpenBookId = state.pendingOpenBookId
    LaunchedEffect(pendingOpenBookId) {
        val bookId = pendingOpenBookId ?: return@LaunchedEffect
        vm.consumePendingOpenBook()
        onOpenBook(bookId)
    }

    // 从阅读器返回时确保系统栏恢复（安全网：阅读器 onDispose 异步延迟时的兜底）。
    // 部分 Android 15 设备上 controller.show() 会清掉 appearance 位，恢复后立刻补回图标明暗。
    val restoreView = LocalView.current
    val restoreActivity = context as? Activity
    val isDarkTheme = LocalIsDarkTheme.current
    LaunchedEffect(isDarkTheme) {
        restoreActivity?.window?.let { window ->
            val controller = WindowCompat.getInsetsController(window, restoreView)
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            applySystemBarAppearance(window, restoreView, dark = isDarkTheme)
            restoreView.post { applySystemBarAppearance(window, restoreView, dark = isDarkTheme) }
        }
    }

    // 稳定系统栏 insets：沉浸式切换时不归零，防止从阅读器返回时布局跳动
    val stableInsets = LocalStableSystemBarInsets.current

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = stableInsets,
        topBar = {
            BookshelfTopBar(
                stableInsets = stableInsets,
                searchExpanded = searchExpanded,
                searchText = searchText,
                layout = state.layout,
                onSearchTextChange = {
                    searchText = it
                    vm.setSearchQuery(it)
                },
                onToggleSearch = {
                    searchExpanded = !searchExpanded
                    if (!searchExpanded) {
                        searchText = ""
                        vm.setSearchQuery("")
                    }
                },
                onToggleLayout = {
                    vm.switchLayout(if (state.layout == "grid") "list" else "grid")
                }
            )
        }
    ) { padding ->
        // 方案 A 去掉背景插画：页面底色保持干净，玻璃底栏直接浮在内容之上。
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            BookshelfContent(
                state = state,
                searchText = searchText,
                coverTransition = coverTransition,
                bottomChromePadding = bottomChromePadding,
                onOpenBook = onOpenBook,
                onLongClickBook = { menuBook = it },
                onMoreClickBook = { menuBook = it },
                onSort = vm::switchSort,
                onToggleOrder = vm::switchSortOrder,
                onSelectGroupFilter = vm::selectGroupFilter,
                onManageGroups = { groupManageVisible = true }
            )
            ShelfMessageBanner(message = message)
        }
    }

    menuBook?.let { item ->
        BookActionsSheet(
            item = item,
            groups = state.groups,
            onDismiss = { menuBook = null },
            onOpenBook = {
                menuBook = null
                onOpenBook(item.book.id)
            },
            onSelectSourceLanguage = {
                sourceLangPickerBook = item
                menuBook = null
            },
            onMoveToGroup = {
                groupPickerBook = item
                menuBook = null
            },
            onSelectCover = {
                pendingCoverBookId = item.book.id
                menuBook = null
                coverLauncher.launch(arrayOf("image/*"))
            },
            onSearchCover = {
                menuBook = null
                runCatching {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://www.baidu.com/s?wd=${Uri.encode(item.book.title)}")
                        )
                    )
                }.onFailure { e ->
                    AppLog.put("搜索封面：打开浏览器失败 book=${item.book.id}", e)
                    Toast.makeText(context, "未找到可用的浏览器", Toast.LENGTH_SHORT).show()
                }
            },
            onRemoveCover = {
                menuBook = null
                vm.removeCover(item.book.id)
            },
            onDelete = {
                menuBook = null
                confirmDeleteBook = item
            }
        )
    }

    DeleteBookDialog(
        item = confirmDeleteBook,
        onDismiss = { confirmDeleteBook = null },
        onConfirm = { item ->
            vm.deleteBook(item.book.id)
            confirmDeleteBook = null
        }
    )
    SourceLanguagePickerDialog(
        item = sourceLangPickerBook,
        onDismiss = { sourceLangPickerBook = null },
        onConfirm = { item, picked ->
            sourceLangPickerBook = null
            if (picked != item.book.sourceLanguage) confirmSourceLang = item to picked
        }
    )
    ConfirmSourceLanguageDialog(
        selection = confirmSourceLang,
        onDismiss = { confirmSourceLang = null },
        onConfirm = { item, targetLang ->
            vm.correctSourceLanguage(item.book.id, targetLang)
            confirmSourceLang = null
        }
    )

    // 分组管理/选择面板的书籍数从全量书架条目派生，不额外查库
    val groupBookCounts = remember(state.items) {
        state.items.mapNotNull { it.book.groupId }.groupingBy { it }.eachCount()
    }
    if (groupManageVisible) {
        ShelfGroupManageSheet(
            groups = state.groups,
            bookCounts = groupBookCounts,
            onDismiss = { groupManageVisible = false },
            onCreate = vm::createGroup,
            onRename = vm::renameGroup,
            onDelete = vm::deleteGroup,
            onMove = vm::moveGroup
        )
    }
    groupPickerBook?.let { item ->
        ShelfGroupPickerSheet(
            item = item,
            groups = state.groups,
            bookCounts = groupBookCounts,
            onDismiss = { groupPickerBook = null },
            onSelect = { groupId ->
                vm.assignGroup(item.book.id, groupId)
                groupPickerBook = null
            }
        )
    }
}
