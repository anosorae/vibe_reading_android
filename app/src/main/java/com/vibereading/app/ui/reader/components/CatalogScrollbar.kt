package com.vibereading.app.ui.reader.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.vibereading.app.ui.reader.ReaderChromeColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val SCROLLBAR_TOUCH_WIDTH = 24.dp
private val SCROLLBAR_END_PADDING = 4.dp
private val SCROLLBAR_IDLE_WIDTH = 4.dp
private val SCROLLBAR_ACTIVE_WIDTH = 6.dp
private val SCROLLBAR_TRACK_WIDTH = 2.dp
private val SCROLLBAR_TRACK_PADDING = 6.dp
private val SCROLLBAR_MIN_THUMB_HEIGHT = 36.dp

/** 滚动条几何度量（全部为像素，坐标相对滚动条覆盖层）。 */
internal data class ScrollbarMetrics(
    val scrollable: Boolean,
    val totalItems: Int,
    val visibleItemCount: Int,
    val trackTopPx: Float,
    val trackHeightPx: Float,
    val thumbHeightPx: Float,
    val travelPx: Float,
    val fraction: Float
) {
    val thumbTopPx: Float get() = trackTopPx + travelPx * fraction
}

/**
 * 由 LazyColumn 的布局信息推导滚动条几何。
 *
 * 滑块视口比例 = 可见项数 / 总项数；最小高度保证上千章时仍可抓取。位置按首项索引 +
 * 首项在视口内的偏移比例映射到 `[0, 1]`，拖动时用同一分数反查目标项索引。
 */
internal fun computeScrollbarMetrics(
    totalItems: Int,
    visibleItemCount: Int,
    firstVisibleIndex: Int,
    firstVisibleOffsetPx: Float,
    firstVisibleSizePx: Float,
    viewportHeightPx: Float,
    minThumbHeightPx: Float,
    trackPaddingPx: Float
): ScrollbarMetrics {
    val trackHeightPx = (viewportHeightPx - 2f * trackPaddingPx).coerceAtLeast(0f)
    val scrollable = totalItems > visibleItemCount && visibleItemCount > 0 && trackHeightPx > 0f
    if (!scrollable) {
        return ScrollbarMetrics(
            scrollable = false,
            totalItems = totalItems,
            visibleItemCount = visibleItemCount,
            trackTopPx = trackPaddingPx,
            trackHeightPx = trackHeightPx,
            thumbHeightPx = 0f,
            travelPx = 0f,
            fraction = 0f
        )
    }
    val visibleFraction = visibleItemCount.toFloat() / totalItems.toFloat()
    val minThumb = minThumbHeightPx.coerceAtMost(trackHeightPx)
    val thumbHeightPx = (trackHeightPx * visibleFraction).coerceIn(minThumb, trackHeightPx)
    val travelPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)
    val maxFirstIndex = (totalItems - visibleItemCount).coerceAtLeast(1)
    val offsetFraction = if (firstVisibleSizePx > 0f) {
        (-firstVisibleOffsetPx / firstVisibleSizePx).coerceIn(0f, 1f)
    } else {
        0f
    }
    val firstProgress = (firstVisibleIndex + offsetFraction).coerceIn(0f, maxFirstIndex.toFloat())
    val fraction = (firstProgress / maxFirstIndex).coerceIn(0f, 1f)
    return ScrollbarMetrics(
        scrollable = true,
        totalItems = totalItems,
        visibleItemCount = visibleItemCount,
        trackTopPx = trackPaddingPx,
        trackHeightPx = trackHeightPx,
        thumbHeightPx = thumbHeightPx,
        travelPx = travelPx,
        fraction = fraction
    )
}

/** 拖动分数（0=顶部，1=底部）→ 列表首项索引。 */
internal fun scrollIndexForFraction(
    fraction: Float,
    totalItems: Int,
    visibleItemCount: Int
): Int {
    if (totalItems <= 0) return 0
    val maxFirstIndex = (totalItems - visibleItemCount).coerceAtLeast(0)
    if (maxFirstIndex <= 0) return 0
    return (fraction.coerceIn(0f, 1f) * maxFirstIndex).roundToInt().coerceIn(0, maxFirstIndex)
}

/** 滑块顶部位置 → 拖动分数（0=轨道顶，1=轨道底）。 */
internal fun fractionForThumbTop(
    thumbTopPx: Float,
    trackTopPx: Float,
    travelPx: Float
): Float = if (travelPx <= 0f) {
    0f
} else {
    ((thumbTopPx - trackTopPx) / travelPx).coerceIn(0f, 1f)
}

/**
 * 目录列表滚动条（覆盖层，挂在 LazyColumn 所在 Box 上并使用 `matchParentSize`）。
 *
 * - 列表可滚动时常驻显示；滑块最小高度保证上千章时仍可抓取；
 * - 按住滑块拖动保留抓取偏移；点按轨道则让滑块中心跳到手指位置；
 * - 拖动时显示 `labelForIndex(目标项索引)` 气泡并立即滚动列表到目标项；
 * - 手势只占右侧 24dp 窄条，尽量不挡章节行的点击。
 */
@Composable
internal fun CatalogScrollbar(
    listState: LazyListState,
    chrome: ReaderChromeColors,
    labelForIndex: (Int) -> String?,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val layoutInfo = listState.layoutInfo
    val visibleItems = layoutInfo.visibleItemsInfo
    val first = visibleItems.firstOrNull()
    val viewportHeightPx = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).toFloat()
    val metrics = computeScrollbarMetrics(
        totalItems = layoutInfo.totalItemsCount,
        visibleItemCount = visibleItems.size,
        firstVisibleIndex = first?.index ?: 0,
        firstVisibleOffsetPx = first?.offset?.toFloat() ?: 0f,
        firstVisibleSizePx = first?.size?.toFloat() ?: 0f,
        viewportHeightPx = viewportHeightPx,
        minThumbHeightPx = with(density) { SCROLLBAR_MIN_THUMB_HEIGHT.toPx() },
        trackPaddingPx = with(density) { SCROLLBAR_TRACK_PADDING.toPx() }
    )
    if (!metrics.scrollable) return

    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(metrics.fraction) }
    var dragIndex by remember { mutableIntStateOf(-1) }
    val geometryState = rememberUpdatedState(metrics)

    val scope = rememberCoroutineScope()
    var scrollJob by remember { mutableStateOf<Job?>(null) }

    val activeFraction = if (dragging) dragFraction else metrics.fraction
    val activeThumbTop = metrics.trackTopPx + metrics.travelPx * activeFraction
    val label = if (dragging && dragIndex >= 0) labelForIndex(dragIndex) else null

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val thumbWidth = if (dragging) {
                SCROLLBAR_ACTIVE_WIDTH.toPx()
            } else {
                SCROLLBAR_IDLE_WIDTH.toPx()
            }
            val barRight = size.width - SCROLLBAR_END_PADDING.toPx()
            if (dragging) {
                val trackWidth = SCROLLBAR_TRACK_WIDTH.toPx()
                val centerX = barRight - thumbWidth / 2f
                drawRoundRect(
                    color = chrome.divider,
                    topLeft = Offset(centerX - trackWidth / 2f, metrics.trackTopPx),
                    size = Size(trackWidth, metrics.trackHeightPx),
                    cornerRadius = CornerRadius(trackWidth / 2f)
                )
            }
            drawRoundRect(
                color = chrome.mutedText.copy(alpha = if (dragging) 0.9f else 0.55f),
                topLeft = Offset(barRight - thumbWidth, activeThumbTop),
                size = Size(thumbWidth, metrics.thumbHeightPx),
                cornerRadius = CornerRadius(thumbWidth / 2f)
            )
        }

        if (label != null) {
            val bubbleHeightPx = with(density) { 30.dp.toPx() }
            val thumbCenterY = activeThumbTop + metrics.thumbHeightPx / 2f
            val maxBubbleTop = (metrics.trackTopPx + metrics.trackHeightPx - bubbleHeightPx)
                .coerceAtLeast(metrics.trackTopPx)
            val bubbleTop = (thumbCenterY - bubbleHeightPx / 2f)
                .coerceIn(metrics.trackTopPx, maxBubbleTop)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(-28.dp.roundToPx(), bubbleTop.roundToInt()) }
                    .background(chrome.pillBg, RoundedCornerShape(10.dp))
                    .border(1.dp, chrome.divider, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = label,
                    color = chrome.text,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1
                )
            }
        }

        // 手势热区只占右侧 24dp，不拦截章节行主体点击
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(SCROLLBAR_TOUCH_WIDTH)
                .fillMaxHeight()
                .pointerInput(listState) {
                    fun applyDrag(fraction: Float, geometry: ScrollbarMetrics) {
                        dragFraction = fraction
                        val targetIndex = scrollIndexForFraction(
                            fraction, geometry.totalItems, geometry.visibleItemCount
                        )
                        dragIndex = targetIndex
                        scrollJob?.cancel()
                        scrollJob = scope.launch { listState.scrollToItem(targetIndex) }
                    }

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val geometry = geometryState.value
                        if (!geometry.scrollable || geometry.travelPx <= 0f) {
                            return@awaitEachGesture
                        }
                        val thumbTop = geometry.thumbTopPx
                        val onThumb = down.position.y in thumbTop..(thumbTop + geometry.thumbHeightPx)
                        val grabOffset = if (onThumb) {
                            down.position.y - thumbTop
                        } else {
                            geometry.thumbHeightPx / 2f
                        }
                        dragging = true
                        if (onThumb) {
                            dragFraction = geometry.fraction
                            dragIndex = scrollIndexForFraction(
                                geometry.fraction, geometry.totalItems, geometry.visibleItemCount
                            )
                        } else {
                            applyDrag(
                                fractionForThumbTop(
                                    down.position.y - grabOffset,
                                    geometry.trackTopPx,
                                    geometry.travelPx
                                ),
                                geometry
                            )
                        }
                        down.consume()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            if (change.position != change.previousPosition) {
                                val current = geometryState.value
                                applyDrag(
                                    fractionForThumbTop(
                                        change.position.y - grabOffset,
                                        current.trackTopPx,
                                        current.travelPx
                                    ),
                                    current
                                )
                                change.consume()
                            }
                        }
                        dragging = false
                        dragIndex = -1
                    }
                }
        )
    }
}
