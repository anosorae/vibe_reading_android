package com.vibereading.app.ui.bookshelf

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/** 骨架屏占位行数：两行足够顶住首屏版面，数据到达后整体替换。 */
private const val SKELETON_ROWS = 2

/**
 * 书架首帧骨架屏：Room 数据到达前用占位封面顶住版面，
 * 避免品牌页淡出后先闪一下「书架空空如也」。
 *
 * 列数/列宽/封面比例与真实网格走同一套纯函数（[shelfColumns] / [shelfCardWidth] /
 * [ShelfMetrics.CoverAspect]），所以改网格度量时骨架屏自动跟上。
 */
@Composable
internal fun ShelfSkeleton(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val columns = shelfColumns(maxWidth)
        val cardWidth = shelfCardWidth(maxWidth, columns)
        val coverHeight = cardWidth / ShelfMetrics.CoverAspect
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 与真实内容一致：顶栏下方先让出排序行展开态高度（顶部留白 + 48dp 热区 + 底部留白）
                .padding(
                    start = ShelfMetrics.PagePadding,
                    end = ShelfMetrics.PagePadding,
                    top = ShelfMetrics.SortRowTopPadding +
                        ShelfMetrics.SortRowTouchHeight + ShelfMetrics.SortRowBottomPadding
                ),
            verticalArrangement = Arrangement.spacedBy(ShelfMetrics.GridRowSpacing)
        ) {
            repeat(SKELETON_ROWS) {
                Row(horizontalArrangement = Arrangement.spacedBy(ShelfMetrics.GridSpacing)) {
                    repeat(columns) {
                        Column(Modifier.width(cardWidth)) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(coverHeight)
                                    .clip(RoundedCornerShape(ShelfMetrics.CardCorner))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            )
                            Spacer(Modifier.height(10.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth(0.86f)
                                    .height(26.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            )
                            Spacer(Modifier.height(7.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth(0.52f)
                                    .height(10.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            )
                        }
                    }
                }
            }
        }
    }
}
