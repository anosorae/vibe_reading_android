package com.vibereading.app.ui.bookshelf

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vibereading.app.domain.model.BookShelfItem

/**
 * 网格书卡：封面直接落在页面底色上，不套白色卡片容器；封面下只保留
 * 两行书名与一行灰色进度小字，去掉进度条与主色百分比，让 3 列网格更透气。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookGridCard(
    item: BookShelfItem,
    onClick: () -> Unit,
    onLongClick: (Rect) -> Unit,
    coverHeight: Dp,
    coverModifier: Modifier = Modifier
) {
    val book = item.book
    val coverShape = RoundedCornerShape(ShelfMetrics.CardCorner)
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = "打开书籍",
                onLongClickLabel = "更多操作",
                role = Role.Button,
                onClick = onClick,
                onLongClick = { onLongClick(bounds) }
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(coverHeight)
                .then(coverModifier)
                .shadow(
                    elevation = 4.dp,
                    shape = coverShape,
                    ambientColor = Color.Black.copy(alpha = 0.05f),
                    spotColor = Color.Black.copy(alpha = 0.08f)
                )
                .clip(coverShape)
        ) {
            BookCover(title = book.title, coverPath = book.coverPath, modifier = Modifier.fillMaxSize())
        }
        Text(
            book.title,
            style = ShelfTypography.cardTitle,
            color = MaterialTheme.colorScheme.onSurface,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 10.dp)
        )
        Text(
            gridProgressLabel(item.progress, book.totalChapters),
            style = ShelfTypography.cardMeta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 5.dp)
        )
    }
}

/**
 * 列表行：与网格共用无白卡语言——52dp 封面 + 三行文字（书名 / 当前章 / 进度说明），
 * 行间不加分隔线，靠上下留白区分；行尾 ⋯ 保持 48dp 触控热区垂直居中。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookRow(
    item: BookShelfItem,
    onClick: () -> Unit,
    onLongClick: (Rect) -> Unit,
    onMoreClick: (Rect) -> Unit,
    coverModifier: Modifier = Modifier
) {
    val book = item.book
    val coverShape = RoundedCornerShape(ShelfMetrics.ListCoverCorner)
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = "打开书籍",
                onLongClickLabel = "更多操作",
                role = Role.Button,
                onClick = onClick,
                onLongClick = { onLongClick(bounds) }
            )
            .padding(vertical = ShelfMetrics.ListRowVerticalPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(ShelfMetrics.ListCoverWidth)
                .height(ShelfMetrics.ListCoverWidth / ShelfMetrics.CoverAspect)
                .then(coverModifier)
                .shadow(
                    elevation = 2.dp,
                    shape = coverShape,
                    ambientColor = Color.Black.copy(alpha = 0.04f),
                    spotColor = Color.Black.copy(alpha = 0.06f)
                )
                .clip(coverShape)
        ) {
            BookCover(title = book.title, coverPath = book.coverPath, modifier = Modifier.fillMaxSize())
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = ShelfMetrics.ListContentGap)
        ) {
            Text(
                book.title,
                style = ShelfTypography.rowTitle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(7.dp))
            Text(
                item.lastReadChapterTitle?.takeIf { it.isNotBlank() } ?: "尚未开始阅读",
                style = ShelfTypography.rowMeta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                listProgressLabel(item.progress, book.totalChapters),
                style = ShelfTypography.rowMetaSecondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        ListMoreButton(onClick = { onMoreClick(bounds) })
    }
}

/** 列表行尾的更多按钮：48dp 点击热区（图标仍 18dp）、垂直居中、弱化色。 */
@Composable
private fun ListMoreButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Filled.MoreVert,
            contentDescription = "更多操作",
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
        )
    }
}
