package com.vibereading.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.vibereading.app.ui.theme.LocalStableSystemBarInsets
import kotlin.math.roundToInt

/**
 * iOS 风上下文菜单（长按/更多操作弹出）：靠近触发元素的小圆角浮层。
 *
 * 与底部 Action Sheet 不同，它是**紧凑的锚定浮层**——没有全宽通栏、没有图标 + 副标题
 * + 箭头的设置列表混排；调用方只放分组操作行与细分隔线即可。
 * 位置由 [anchorRect]（触发元素的 root 坐标）决定：优先在下方，空间不足翻到上方，
 * 水平方向以元素中心对齐并夹在安全区内。
 */
@Composable
fun AppContextMenu(
    anchorRect: Rect,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    /** 子菜单页吞掉返回键时返回 true（回到父菜单）；返回 false 或无回调则关闭浮层。 */
    onBackPress: (() -> Boolean)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val density = LocalDensity.current
    val stableInsets = LocalStableSystemBarInsets.current
    val marginPx = with(density) { 12.dp.roundToPx() }
    val gapPx = with(density) { 8.dp.roundToPx() }
    val topInsetPx = with(density) { stableInsets.getTop(this) }
    val bottomInsetPx = with(density) { stableInsets.getBottom(this) }
    val positionProvider = remember(anchorRect, marginPx, gapPx, topInsetPx, bottomInsetPx) {
        ContextMenuPositionProvider(
            anchor = anchorRect,
            marginPx = marginPx,
            gapPx = gapPx,
            topInsetPx = topInsetPx,
            bottomInsetPx = bottomInsetPx
        )
    }
    val appear = remember { Animatable(0f) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        appear.animateTo(1f, tween(durationMillis = 140))
        focusRequester.requestFocus()
    }
    val topInsetDp = with(density) { topInsetPx.toDp() }
    val bottomInsetDp = with(density) { bottomInsetPx.toDp() }
    val maxHeight = (LocalConfiguration.current.screenHeightDp.dp - topInsetDp - bottomInsetDp - 24.dp)
        .coerceAtLeast(240.dp)
    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(
            focusable = true,
            dismissOnClickOutside = true,
            // 返回键由内容根节点接管：子页先回父菜单，父页才关闭浮层。
            // Popup 自身的 dismissOnBackPress 会直接关闭整个浮层，无法区分层级。
            dismissOnBackPress = false
        )
    ) {
        Box(
            modifier = Modifier.onPreviewKeyEvent { event ->
                if (event.key == Key.Back) {
                    if (event.type == KeyEventType.KeyDown) {
                        if (onBackPress?.invoke() != true) onDismissRequest()
                    }
                    true
                } else {
                    false
                }
            }
        ) {
            Surface(
                modifier = modifier
                    .width(268.dp)
                    .heightIn(max = maxHeight)
                    .graphicsLayer {
                        val p = appear.value
                        alpha = p
                        scaleX = 0.94f + 0.06f * p
                        scaleY = 0.94f + 0.06f * p
                    },
                shape = RoundedCornerShape(20.dp),
                color = appCardColor(),
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 0.dp,
                shadowElevation = 16.dp,
                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .focusable()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 6.dp),
                    content = content
                )
            }
        }
    }
}

/**
 * 上下文菜单操作行：图标 + 单行标题，48dp 最小热区，不放副标题。
 * 只有会展开二级子菜单的项目传 `showChevron = true`（iOS UIMenu 的右箭头）；
 * 直接执行的动作保持无箭头。
 */
@Composable
fun AppContextMenuRow(
    title: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    showChevron: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
                tint = iconTint
            )
            Spacer(Modifier.width(11.dp))
        }
        Text(
            title,
            fontSize = 14.5.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (showChevron) {
            Spacer(Modifier.width(6.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
            )
        }
    }
}

/**
 * 上下文菜单子页头：返回箭头 + 子页标题 + 书本名（占两行，高度与主菜单书本头一致）。
 * 在同一个浮层卡片内返回上一层，不新开底部面板、不切换遮罩/容器。
 */
@Composable
fun AppContextMenuSubHeader(
    title: String,
    supporting: String,
    onBack: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onBack)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = "返回",
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 14.5.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(1.dp))
            Text(
                supporting,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 上下文菜单单选行（分组 / 原文语言）：左侧保留与主菜单图标同宽的勾选列（未选中为空位），
 * 让二级子页的标题起点与主菜单动作文字严格对齐；右侧可选数量说明。
 */
@Composable
fun AppContextMenuOptionRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    trailingText: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(17.dp), contentAlignment = Alignment.Center) {
            if (selected) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
        Spacer(Modifier.width(11.dp))
        Text(
            title,
            fontSize = 14.5.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (trailingText != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                trailingText,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 上下文菜单分组分隔：细线内缩，不用通栏粗线。 */
@Composable
fun AppContextMenuDivider() {
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 12.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        )
    }
}

/** 统一下拉菜单外观（排序/分组筛选等）：与卡片、上下文菜单同一圆角与描边。 */
@Composable
fun AppDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(16.dp),
        containerColor = appCardColor(),
        tonalElevation = 0.dp,
        shadowElevation = 10.dp,
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        content = content
    )
}

private class ContextMenuPositionProvider(
    private val anchor: Rect,
    private val marginPx: Int,
    private val gapPx: Int,
    private val topInsetPx: Int,
    private val bottomInsetPx: Int
) : PopupPositionProvider {
    /**
     * 主菜单首次算出的左上角。同一浮层内切到较矮（或较高）的子菜单时沿用此位置，
     * 避免整张卡片因高度变化被重新摆放而跳动；仅在子菜单过高超出安全区时做最小避让。
     */
    private var lockedTopLeft: IntOffset? = null

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val minX = marginPx
        val maxX = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(minX)
        val minY = topInsetPx + marginPx
        val maxY = (windowSize.height - bottomInsetPx - marginPx - popupContentSize.height)
            .coerceAtLeast(minY)
        val preferred = lockedTopLeft ?: run {
            val x = (anchor.center.x - popupContentSize.width / 2f)
                .roundToInt()
                .coerceIn(minX, maxX)
            val below = anchor.bottom.roundToInt() + gapPx
            val above = anchor.top.roundToInt() - gapPx - popupContentSize.height
            val y = (if (below <= maxY) below else above).coerceIn(minY, maxY)
            IntOffset(x, y).also { lockedTopLeft = it }
        }
        return IntOffset(
            preferred.x.coerceIn(minX, maxX),
            preferred.y.coerceIn(minY, maxY)
        )
    }
}
