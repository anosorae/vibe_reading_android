package com.vibereading.app.ui.bookshelf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vibereading.app.domain.model.BookShelfItem
import com.vibereading.app.ui.components.appCardColor

/**
 * 网格书卡（方案 A）：封面直接落在页面底色上，不套白色卡片容器；
 * 下方依次是书名、章节/百分比一行、4dp 渐变进度条。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookGridCard(
    item: BookShelfItem,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    coverHeight: Dp,
    coverModifier: Modifier = Modifier
) {
    val book = item.book
    val read = readChapters(item.progress, book.totalChapters)
    val coverShape = RoundedCornerShape(ShelfMetrics.CardCorner)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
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

/** 列表行：同一套轻材质语言，白色圆角卡内放宽信息密度。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookRow(
    item: BookShelfItem,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    coverModifier: Modifier = Modifier
) {
    val book = item.book
    val read = readChapters(item.progress, book.totalChapters)
    val coverShape = RoundedCornerShape(8.dp)
    Surface(
        modifier = Modifier.fillMaxWidth().combinedClickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
            onLongClick = onLongClick
        ),
        shape = RoundedCornerShape(20.dp),
        color = appCardColor(),
        shadowElevation = 4.dp
    ) {
        Row(modifier = Modifier.padding(12.dp)) {
            val coverWidth = 54.dp
            Box(
                modifier = Modifier
                    .width(coverWidth)
                    .height(coverWidth / ShelfMetrics.CoverAspect)
                    .then(coverModifier)
                    .shadow(6.dp, coverShape)
                    .clip(coverShape)
            ) {
                BookCover(title = book.title, coverPath = book.coverPath, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        book.title,
                        style = ShelfTypography.rowTitle,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    ListMoreButton(onMoreClick)
                }
                Text(
                    item.lastReadChapterTitle ?: "未开始阅读",
                    style = ShelfTypography.cardMeta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    buildString {
                        append("共 ${book.totalChapters} 章")
                        if (read > 0) append(" · 已读 $read 章")
                        if (item.translatedCount > 0) append(" · 已译 ${item.translatedCount} 章")
                    },
                    style = ShelfTypography.cardMeta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ShelfProgressBar(
                        progress = item.progress,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(ShelfMetrics.ProgressPercentGap))
                    Text(
                        percentLabel(item.progress),
                        style = ShelfTypography.cardNumeric,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * 进度条：4dp 圆头轨道 + 主色渐变填充，最窄 4dp（刚开始读也仍有一枚圆点）。
 * 用 Canvas 而不是 `LinearProgressIndicator`：需要精确的轨道厚度与渐变填充。
 */
@Composable
private fun ShelfProgressBar(progress: Float, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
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

/** 列表行尾的更多按钮。 */
@Composable
private fun ListMoreButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Filled.MoreVert,
            contentDescription = "更多操作",
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
