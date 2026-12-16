package com.vibereading.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.ui.theme.LocalIsDarkTheme

/**
 * iOS 风胶囊开关：无描边、灰色/主色轨道 + 白色圆钮。
 * 设计规范的 Toggle 标准形，设置页与 LLM 面板共用，不要再各自调 `SwitchDefaults`。
 */
@Composable
fun AppSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = appSwitchColors()
    )
}

@Composable
private fun appSwitchColors(): SwitchColors {
    val dark = LocalIsDarkTheme.current
    return SwitchDefaults.colors(
        checkedTrackColor = MaterialTheme.colorScheme.primary,
        checkedThumbColor = if (dark) MaterialTheme.colorScheme.onPrimary
        else MaterialTheme.colorScheme.surfaceContainerLowest,
        uncheckedTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
        uncheckedThumbColor = if (dark) MaterialTheme.colorScheme.onSurface
        else MaterialTheme.colorScheme.surfaceContainerLowest,
        checkedBorderColor = Color.Transparent,
        uncheckedBorderColor = Color.Transparent
    )
}

/**
 * 线性图标 + 浅色圆形底：设计规范的图标标准形。
 * 圆底色 = 图标色的 12% 透明度。
 */
@Composable
fun IconCircle(
    icon: ImageVector,
    tint: Color,
    circleSize: Dp,
    iconSize: Dp
) {
    Box(
        modifier = Modifier
            .size(circleSize)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/**
 * 一级页面大标题（书架 / 统计 / 设置共用）：34sp 粗体、不挂副标题。
 */
@Composable
fun AppPageTitle(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        modifier = modifier,
        fontSize = 34.sp,
        lineHeight = 41.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp,
        color = MaterialTheme.colorScheme.onBackground,
        maxLines = 1
    )
}

/**
 * 悬浮玻璃圆钮：书架顶栏搜索/布局切换、列表页返回钮共用。
 * 白底 + 细描边 + 低对比投影，和液态玻璃底栏同一套轻材质语言。
 */
@Composable
fun GlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 19.dp
) {
    val shape = CircleShape
    Surface(
        onClick = onClick,
        modifier = modifier
            .size(size)
            .shadow(
                elevation = 6.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.05f),
                spotColor = Color.Black.copy(alpha = 0.10f)
            ),
        shape = shape,
        color = appCardColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(iconSize))
        }
    }
}

/**
 * iOS 风分段控件：浅槽 + 选中白色浮起胶囊。
 * 主题模式（跟随系统/浅色/深色）、统计 7/30 天、日志双 Tab 共用。
 */
@Composable
fun AppSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = false,
    fontSize: TextUnit = 12.sp,
    lineHeight: TextUnit = 16.sp
) {
    val trackShape = RoundedCornerShape(9.dp)
    val dark = LocalIsDarkTheme.current
    val trackColor = if (dark) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f)
    }
    val selectedColor = if (dark) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }
    Row(
        modifier = modifier
            .clip(trackShape)
            .background(trackColor)
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val itemShape = RoundedCornerShape(7.dp)
            val itemModifier = if (fillWidth) Modifier.weight(1f) else Modifier
            Surface(
                onClick = { onSelect(index) },
                modifier = itemModifier.shadow(
                    elevation = if (selected) 1.dp else 0.dp,
                    shape = itemShape,
                    ambientColor = Color.Black.copy(alpha = 0.08f),
                    spotColor = Color.Black.copy(alpha = 0.12f)
                ),
                shape = itemShape,
                color = if (selected) selectedColor else Color.Transparent,
                contentColor = if (selected) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant
            ) {
                Box(
                    modifier = (if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * 二级页紧凑导航头：圆形返回钮 + 行内标题 + 行尾动作。
 * 对应 iOS 从大标题页 push 进去后收起的 inline title，和一级页「大标题 + 卡片」
 * 共用同一套玻璃圆钮、字体与 20dp 边距，避免二级页像另一套 App。
 */
@Composable
fun DetailPageHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Row(
            modifier = Modifier.heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassCircleButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "返回",
                onClick = onBack,
                size = 38.dp,
                iconSize = 18.dp
            )
            Spacer(Modifier.width(10.dp))
            Text(
                title,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.1).sp,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
                maxLines = 1
            )
            actions()
        }
        if (subtitle != null) {
            Text(
                subtitle,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 48.dp, top = 1.dp)
            )
        }
    }
}
