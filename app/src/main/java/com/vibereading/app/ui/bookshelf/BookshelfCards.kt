package com.vibereading.app.ui.bookshelf

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vibereading.app.domain.model.BookShelfItem

/**
 * 网格书卡（方案 A）：封面直接落在页面底色上，不套白色卡片容器；
 * 下方依次是书名、章节/百分比一行、4dp 渐变进度条。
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
    val read = readChapters(item.progress, book.totalChapters)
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
                    elevation = 10.dp,
                    shape = coverShape,
                    ambientColor = Color.Black.copy(alpha = 0.08f),
                    spotColor = Color.Black.copy(alpha = 0.13f)
                )
                .clip(coverShape)
        ) {
            BookCover(title = book.title, coverPath = book.coverPath, modifier = Modifier.fillMaxSize())
        }
        Text(
            book.title,
            style = ShelfTypography.cardTitle,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 10.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val chapterLabel = when {
                book.totalChapters <= 0 -> "尚未开始"
                read > 0 -> "$read/${book.totalChapters} 章"
                else -> "尚未开始"
            }
            Text(
                chapterLabel,
                style = ShelfTypography.cardMeta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                percentLabel(item.progress),
                style = ShelfTypography.cardNumeric,
                color = MaterialTheme.colorScheme.primary
            )
        }
        ShelfProgressBar(
            progress = item.progress,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
        )
    }
}

/**
 * 列表行（方案 A）：与网格共用同一套「无白卡」语言——封面平铺在页面底色上，
 * 行间用一条从文字起点开始的极细内缩分隔线区分，不再给每本书套一个带投影的白色厚卡。
 * 信息也收敛为三层：书名 / 当前章 / 进度条 + 百分比，去掉重复的章节数说明。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookRow(
    item: BookShelfItem,
    onClick: () -> Unit,
    onLongClick: (Rect) -> Unit,
    onMoreClick: (Rect) -> Unit,
    showDivider: Boolean,
    coverModifier: Modifier = Modifier
) {
    val book = item.book
    val coverShape = RoundedCornerShape(ShelfMetrics.ListCoverCorner)
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.boundsInRoot() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = ShelfMetrics.ListRowMinHeight)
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
                        elevation = 3.dp,
                        shape = coverShape,
                        ambientColor = Color.Black.copy(alpha = 0.05f),
                        spotColor = Color.Black.copy(alpha = 0.08f)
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
                Spacer(Modifier.height(3.dp))
                Text(
                    item.lastReadChapterTitle ?: "尚未开始阅读",
                    style = ShelfTypography.rowMeta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(9.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ShelfProgressBar(
                        progress = item.progress,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(ShelfMetrics.ProgressPercentGap))
                    Text(
                        percentLabel(item.progress),
                        style = ShelfTypography.rowNumeric,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            ListMoreButton(onClick = { onMoreClick(bounds) })
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = ShelfMetrics.ListDividerInset),
                thickness = 0.6.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
            )
        }
    }
}

/**
 * 进度条：4dp 圆头轨道 + 主色渐变填充，最窄 4dp（刚开始读也仍有一枚圆点）。
 * 用 Canvas 而不是 `LinearProgressIndicator`：需要精确的轨道厚度与渐变填充。
 */
@Composable
private fun ShelfProgressBar(progress: Float, modifier: Modifier = Modifier) {
    // 轨道用完整 outline：主题契约保证 outline 对页面/卡片底色 ≥3:1
    // （黛蓝浅色页面底 4.13:1 / 白卡 4.37:1，深色页面底 6.16:1 / 卡片 5.33:1），
    // 旧版 0.28 alpha 只有约 1.4:1，未读轨道几乎看不见。
    val track = MaterialTheme.colorScheme.outline
    val primary = MaterialTheme.colorScheme.primary
    val minFillPx = with(LocalDensity.current) { ShelfMetrics.ProgressMinFill.toPx() }
    Canvas(modifier = modifier.height(ShelfMetrics.ProgressTrackHeight)) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(color = track, cornerRadius = radius)
        val filled = progressFillWidth(size.width, progress, minFillPx)
        if (filled > 0f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(primary.copy(alpha = 0.72f), primary),
                    startX = 0f,
                    endX = size.width
                ),
                size = Size(filled, size.height),
                cornerRadius = radius
            )
        }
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
