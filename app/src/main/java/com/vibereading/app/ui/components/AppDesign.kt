package com.vibereading.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.ui.theme.LocalIsDarkTheme

/**
 * 方案 A（晴空 · iOS 极简）的全局布局 token。
 *
 * 所有 App 侧页面（书架 / 统计 / 设置及其二级页、底部弹层）只从这里取边距、
 * 圆角与行高；不要在各页面重新写一套 20/24/14/48 字面量。阅读器是独立视觉世界，
 * 不强制套用这里的 token。
 */
object AppLayout {
    /** 一级页、二级页、弹层的左右留白 */
    val PagePadding = 20.dp

    /** 内容卡片圆角（SoftCard 默认 24dp） */
    val CardCorner = 24.dp

    /** 列表行最小高度与左右内边距 */
    val RowMinHeight = 48.dp
    val RowHorizontalPadding = 16.dp

    /** 输入框 / 按钮 / 步进器等控件的统一圆角 */
    val ControlCorner = 14.dp

    /** 底部弹层顶部圆角 */
    val SheetCorner = 24.dp
}

/** 统一控件圆角（输入框 / 按钮 / 分段胶囊）。 */
val AppControlShape = RoundedCornerShape(AppLayout.ControlCorner)

/**
 * App 侧卡片/弹层/胶囊底色：浅色用纯白（surfaceContainerLowest），
 * 深色用比页面底色高一档的 surfaceContainerLow —— 深色方案里 Lowest 与 background
 * 同值，直接用会让卡片、弹层和浮动胶囊在暗色中“消失”。
 */
@Composable
fun appCardColor(): Color = if (LocalIsDarkTheme.current) {
    MaterialTheme.colorScheme.surfaceContainerLow
} else {
    MaterialTheme.colorScheme.surfaceContainerLowest
}

/** 所有“分组小字”的唯一文本样式（卡片外左上角、弹层区块标题等）。 */
@Composable
fun AppSectionCaption(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/**
 * App 侧底部弹层容器：白底 + 24dp 顶部大圆角，与卡片同一视觉语言。
 * 阅读器内的弹层有独立暖纸皮肤，不走这里；其余 App 页面禁止直接调用 ModalBottomSheet。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        shape = RoundedCornerShape(topStart = AppLayout.SheetCorner, topEnd = AppLayout.SheetCorner),
        containerColor = appCardColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        // material3 1.4.0 的 sheet 会按当前 offset 消耗 top inset 回灌给内容测量：
        // offset → 顶部 insets padding → sheet 测量高度 → 锚点位置 → snap 回 offset，
        // 内容接近满屏时构成测量反馈环（面板持续抖动）。固定只保留底部 inset，切断耦合。
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom) },
        content = content
    )
}

/** 弹层标题：标题 17sp 半粗体 + 可选的一行次级信息。 */
@Composable
fun AppSheetHeader(
    title: String,
    supporting: String? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = AppLayout.PagePadding)) {
        Text(
            title,
            fontSize = 17.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (supporting != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                supporting,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 弹层操作行：15.5sp 标题 / 12.5sp 说明 / 48dp 最小行高，左右 20dp 与弹层头
 * [AppSheetHeader] 对齐是刻意设计（不改成 16dp）；
 * 默认行尾带浅色箭头；`showChevron = false` 用于纯执行动作（开始阅读/删除等）。
 */
@Composable
fun AppSheetActionRow(
    title: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    supporting: String? = null,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    showChevron: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = AppLayout.RowMinHeight)
            .padding(horizontal = AppLayout.PagePadding, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = iconTint
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 15.5.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (supporting != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    supporting,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (showChevron) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** 弹层行间分隔线：与列表内分隔线一致，左右 20dp 留白、0.6dp 细线。 */
@Composable
fun AppSheetDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier.padding(horizontal = AppLayout.PagePadding),
        thickness = 0.6.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
    )
}
