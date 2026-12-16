package com.vibereading.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vibereading.app.ui.theme.LocalIsDarkTheme

/**
 * 设计系统的标准内容卡（方案 A · 晴空 iOS 极简）：
 * 纯白卡面 + 24dp 大圆角 + 柔和低对比度投影 + 默认 24dp 内容内边距。
 * 列表卡传 `PaddingValues(0.dp)`，由列表行自己控制左右 16dp 内边距与通栏分隔线。
 */
@Composable
fun SoftCard(
    modifier: Modifier = Modifier,
    corner: Dp = 24.dp,
    contentPadding: PaddingValues = PaddingValues(24.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    softCardBox(modifier, corner) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

/** 可点击变体（整卡点击，如「关于」身份卡）。 */
@Composable
fun SoftCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    corner: Dp = 24.dp,
    contentPadding: PaddingValues = PaddingValues(24.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    clickableSoftCardBox(onClick, modifier, corner) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

@Composable
private fun softCardBox(
    modifier: Modifier,
    corner: Dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(corner)
    Card(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 10.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.05f),
                spotColor = Color.Black.copy(alpha = 0.08f)
            ),
        shape = shape,
        border = if (LocalIsDarkTheme.current) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        } else {
            null
        },
        colors = CardDefaults.cardColors(
            containerColor = appCardColor()
        ),
        content = content
    )
}

@Composable
private fun clickableSoftCardBox(
    onClick: () -> Unit,
    modifier: Modifier,
    corner: Dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(corner)
    Card(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 10.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.05f),
                spotColor = Color.Black.copy(alpha = 0.08f)
            ),
        shape = shape,
        border = if (LocalIsDarkTheme.current) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        } else {
            null
        },
        colors = CardDefaults.cardColors(
            containerColor = appCardColor()
        ),
        content = content
    )
}

