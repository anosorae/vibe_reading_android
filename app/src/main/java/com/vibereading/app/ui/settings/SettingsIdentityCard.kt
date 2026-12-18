package com.vibereading.app.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.BuildConfig
import com.vibereading.app.R
import com.vibereading.app.ui.components.SoftCard

/**
 * 译读身份卡：直接复用桌面自适应图标的 background + foreground 图层（与 Launcher 图标同源），
 * 按圆角方形裁切 + 极细边界托底，不再用主色渐变 + 单色书本标另画一个假图标。
 *
 * - `我的`页底部入口（默认紧凑形态）：和设置列表同一套行结构——真实 App 图标在左，
 *   标题与右侧版本号同行，行尾箭头；版本号作为右侧值而不是另起一行小字。
 * - 关于页品牌头（`showTagline = true`）：Apple 式居中品牌块——大图标、应用名、
 *   标语、版本号，克制留白。
 */
@Composable
internal fun SettingsIdentityCard(
    onClick: (() -> Unit)? = null,
    showTagline: Boolean = true
) {
    val cardModifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp)
    if (onClick != null) {
        SoftCard(
            onClick = onClick,
            modifier = cardModifier,
            corner = 24.dp,
            contentPadding = PaddingValues(0.dp)
        ) {
            if (showTagline) IdentityHero()
            else IdentityEntryRow()
        }
    } else {
        SoftCard(
            modifier = cardModifier,
            corner = 24.dp,
            contentPadding = PaddingValues(0.dp)
        ) {
            if (showTagline) IdentityHero()
            else IdentityEntryRow(showChevron = false)
        }
    }
}

/** `我的`页底部入口行：真实 App 图标 + 名称 + 右侧版本值 + 箭头，与其他设置行同高。 */
@Composable
private fun IdentityEntryRow(showChevron: Boolean = true) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BrandAppIcon(size = 44.dp)
        Spacer(Modifier.size(14.dp))
        Text(
            "译读",
            fontSize = 16.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Text(
            "版本 ${BuildConfig.VERSION_NAME}",
            fontSize = 13.5.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        if (showChevron) {
            Spacer(Modifier.size(6.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** 关于页品牌头：居中大图标 + 应用名 + 标语 + 版本，干净的 Apple About 页结构。 */
@Composable
private fun IdentityHero() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BrandAppIcon(size = 68.dp, elevation = 8.dp)
        Spacer(Modifier.height(14.dp))
        Text(
            "译读",
            fontSize = 20.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "用 AI 让阅读没有语言的边界",
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "版本 ${BuildConfig.VERSION_NAME}",
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            textAlign = TextAlign.Center
        )
    }
}

/**
 * 自适应图标画布是 108dp，而系统桌面蒙版只显示中心 72dp；身份卡要复现桌面图标的观感，
 * 需把两层按 108/72 = 1.5 倍放大并居中裁切，只露出中心 72dp 视口。
 */
private const val AdaptiveIconViewportScale = 108f / 72f

/**
 * 真实 App 图标：把自适应图标的 background / foreground 两层按圆角方形裁切渲染
 * （与 Launcher 图标同一份矢量源，按桌面可见的 72dp 视口取景）；白色书页底部落在白卡上时
 * 靠极细描边与软投影托出轮廓。
 */
@Composable
private fun BrandAppIcon(size: Dp, elevation: Dp = 2.dp) {
    val shape = RoundedCornerShape(percent = 22)
    val layerModifier = Modifier
        .fillMaxSize()
        .graphicsLayer {
            scaleX = AdaptiveIconViewportScale
            scaleY = AdaptiveIconViewportScale
        }
    Box(
        modifier = Modifier
            .size(size)
            .shadow(
                elevation = elevation,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.07f),
                spotColor = Color.Black.copy(alpha = 0.11f)
            )
            .clip(shape)
            .border(0.7.dp, Color.Black.copy(alpha = 0.08f), shape)
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_background),
            contentDescription = null,
            modifier = layerModifier
        )
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = layerModifier
        )
    }
}
