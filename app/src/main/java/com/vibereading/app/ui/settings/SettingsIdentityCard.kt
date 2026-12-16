package com.vibereading.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.BuildConfig
import com.vibereading.app.R
import com.vibereading.app.ui.components.SoftCard

/**
 * 译读身份卡：品牌图标 + 名称 + 版本（+ 可选副标题），点击进入关于页。
 * 方案 A 去掉旧波浪装饰与大面积渐变，收成一张干净的白色圆角卡片。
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
            IdentityCardContent(showChevron = true, showTagline = showTagline)
        }
    } else {
        SoftCard(
            modifier = cardModifier,
            corner = 24.dp,
            contentPadding = PaddingValues(0.dp)
        ) {
            IdentityCardContent(showChevron = false, showTagline = showTagline)
        }
    }
}

@Composable
private fun IdentityCardContent(
    showChevron: Boolean,
    showTagline: Boolean
) {
    val primary = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
                drawRoundRect(
                    brush = Brush.linearGradient(
                        listOf(primary.copy(alpha = 0.78f), primary)
                    ),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx())
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_brand_mark),
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onPrimary
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "译读",
                fontSize = 15.5.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (showTagline) {
                Text(
                    "用 AI 让阅读没有语言的边界",
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(1.dp))
            Text(
                "v${BuildConfig.VERSION_NAME}",
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (showChevron) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
