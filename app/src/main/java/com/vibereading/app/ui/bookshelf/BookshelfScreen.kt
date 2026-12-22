package com.vibereading.app.ui.bookshelf

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vibereading.app.domain.model.BookShelfItem
import com.vibereading.app.log.AppLog
import com.vibereading.app.ui.theme.LocalStableSystemBarInsets

@OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    ExperimentalComposeUiApi::class
)
@Composable
fun BookshelfScreen(
    vm: BookshelfViewModel,
    onOpenBook: (Long) -> Unit,
    coverTransition: @Composable (Long) -> Modifier = { Modifier },
    bottomChromePadding: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // 菜单只存书籍 id + 锚点：书籍条目从最新 state 派生，避免删除/更新后仍渲染旧快照
    var menuBookId by remember { mutableStateOf<Long?>(null) }
    var menuAnchor by remember { mutableStateOf<Rect?>(null) }
    val menuBook = menuBookId?.let { id -> state.items.firstOrNull { it.book.id == id } }
    val closeBookMenu = {
        menuBookId = null
        menuAnchor = null
    }
    // 旋转/分屏改变窗口尺寸后旧锚点失效，直接关闭菜单
    val configuration = LocalConfiguration.current
    LaunchedEffect(configuration.screenWidthDp, configuration.screenHeightDp) {
        closeBookMenu()
    }
    // 菜单指向的书已不在列表（例如在别处被删除）时自动收起
    LaunchedEffect(menuBookId, menuBook) {
        if (menuBookId != null && menuBook == null) closeBookMenu()
    }
    var confirmDeleteBook by remember { mutableStateOf<BookShelfItem?>(null) }
    var confirmSourceLang by remember { mutableStateOf<Pair<BookShelfItem, String>?>(null) }
    var groupManageVisible by remember { mutableStateOf(false) }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    val expanded = searchExpanded || state.searchQuery.isNotBlank()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    // 返回键先收起搜索并清空关键词，而不是退出书架/切 Tab
    BackHandler(enabled = expanded) {
        searchExpanded = false
        vm.setSearchQuery("")
        focusManager.clearFocus()
        keyboardController?.hide()
    }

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

    // 外部应用「打开方式 / 分享」导入成功：自动进入阅读器打开新书。
    // ＋按钮上传不置位这个标记，行为与之前一致。
    val pendingOpenBookId = state.pendingOpenBookId
    LaunchedEffect(pendingOpenBookId) {
        val bookId = pendingOpenBookId ?: return@LaunchedEffect
        vm.consumePendingOpenBook()
        onOpenBook(bookId)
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
                searchExpanded = expanded,
                searchText = state.searchQuery,
                layout = state.layout,
                onSearchTextChange = vm::setSearchQuery,
                onToggleSearch = {
                    if (expanded) {
                        searchExpanded = false
                        vm.setSearchQuery("")
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    } else {
                        searchExpanded = true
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
                coverTransition = coverTransition,
                bottomChromePadding = bottomChromePadding,
                onOpenBook = onOpenBook,
                onLongClickBook = { item, anchor ->
                    menuBookId = item.book.id
                    menuAnchor = anchor
                },
                onMoreClickBook = { item, anchor ->
                    menuBookId = item.book.id
                    menuAnchor = anchor
                },
                onSort = vm::switchSort,
                onToggleOrder = vm::switchSortOrder,
                onSelectGroupFilter = vm::selectGroupFilter,
                onManageGroups = { groupManageVisible = true }
            )
            ShelfMessageBanner(message = message)
        }
    }

    // 分组选择子菜单/分组管理面板的书籍数从全量书架条目派生，不额外查库
    val groupBookCounts = remember(state.items) {
        state.items.mapNotNull { it.book.groupId }.groupingBy { it }.eachCount()
    }

    val item = menuBook
    val anchor = menuAnchor
    if (item != null && anchor != null) {
        BookActionsMenu(
            item = item,
            groups = state.groups,
            bookCounts = groupBookCounts,
            anchorRect = anchor,
            onDismiss = closeBookMenu,
            onOpenBook = {
                closeBookMenu()
                onOpenBook(item.book.id)
            },
            onSelectGroup = { groupId ->
                vm.assignGroup(item.book.id, groupId)
                closeBookMenu()
            },
            onSelectLanguage = { lang ->
                closeBookMenu()
                if (lang != item.book.sourceLanguage) confirmSourceLang = item to lang
            },
            onSelectCover = {
                pendingCoverBookId = item.book.id
                closeBookMenu()
                coverLauncher.launch(arrayOf("image/*"))
            },
            onSearchCover = {
                closeBookMenu()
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
                closeBookMenu()
                vm.removeCover(item.book.id)
            },
            onDelete = {
                closeBookMenu()
                confirmDeleteBook = item
            }
        )
    }

    DeleteBookDialog(
        item = confirmDeleteBook,
        onDismiss = { confirmDeleteBook = null },
        onConfirm = { bookItem ->
            vm.deleteBook(bookItem.book.id)
            confirmDeleteBook = null
        }
    )
    ConfirmSourceLanguageDialog(
        selection = confirmSourceLang,
        onDismiss = { confirmSourceLang = null },
        onConfirm = { bookItem, targetLang ->
            vm.correctSourceLanguage(bookItem.book.id, targetLang)
            confirmSourceLang = null
        }
    )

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
}
