package com.vibereading.app.ui.bookshelf

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.data.image.BookImageStore
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 书架封面：有 [coverPath]（EPUB 内置封面落盘，ADR-002 D6）时加载真实封面，
 * 失败/为空回退程序化渐变占位（按书名 hash 选色 → 横排书名 → 顶亮底暗层次）。
 * 按当前布局宽度取目标宽做 inSampleSize 降采样，避免书架上多本大封面同时解码撑爆内存；
 * 图片本身不带 contentDescription（周围已有书名文本，避免 TalkBack 重复朗读）。
 */
@Composable
fun BookCover(
    title: String,
    modifier: Modifier = Modifier,
    coverPath: String? = null
) {
    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val targetWidthPx = if (constraints.hasBoundedWidth) {
            with(density) { maxWidth.toPx().roundToInt() }.coerceAtLeast(0)
        } else {
            0
        }
        val bitmap by produceState<Bitmap?>(
            initialValue = null,
            key1 = coverPath,
            key2 = targetWidthPx
        ) {
            value = coverPath?.let { path ->
                withContext(Dispatchers.IO) { BookImageStore.loadCover(path, targetWidthPx) }
            }
        }

        val cover = bitmap
        if (cover != null) {
            Image(
                bitmap = cover.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            GradientCover(title = title, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * 渐变占位封面：按书名 hash 从色板选一组渐变色 → 横排书名。
 * 尺寸自适应：大封面（网格）显示完整书名；小缩略图（列表/统计）不塞会被折断的
 * 极小书名字，而是放一枚极简书本图标，避免「send _sa mple」这种碎字。
 */
@Composable
private fun GradientCover(title: String, modifier: Modifier = Modifier) {
    val palette = CoverPalettes.PALETTE
    val (from, to) = palette[(title.hashCode() % palette.size + palette.size) % palette.size]
    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val compact = maxWidth < 64.dp
        val medium = maxWidth < 92.dp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        colors = listOf(from, to),
                        start = Offset(0f, 0f),
                        end = Offset(widthPx, heightPx)
                    )
                )
        ) {
            // 极轻的顶亮/底暗渐变，让纯色占位封面有一点纸质层次（不加书脊白条）
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.10f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.10f)
                            )
                        )
                    )
            )
            if (compact) {
                Icon(
                    Icons.AutoMirrored.Outlined.MenuBook,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.88f),
                    modifier = Modifier.align(Alignment.Center).size(18.dp)
                )
            } else {
                Text(
                    text = title,
                    color = Color.White.copy(alpha = 0.94f),
                    fontSize = if (medium) 10.5.sp else 12.5.sp,
                    lineHeight = if (medium) 14.sp else 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(
                            horizontal = if (medium) 8.dp else 12.dp,
                            vertical = if (medium) 8.dp else 10.dp
                        )
                )
            }
        }
    }
}

/**
 * 封面渐变色板：暖棕 / 冷绿 / 蓝灰 / 墨青 / 酒红 等低饱和组合。
 *
 * 对比度依据：纯白 0.94 文字叠在顶部 10% 白色高光后的最亮端，8 组渐变对比度为
 * 4.73–6.44:1（均 ≥4.5:1）；色相与明度比例沿用原色板，仅整体压暗一档，
 * 避免浅色渐变上的白字只有 3.4 左右不达标。调色后请用同一口径复算。
 */
private object CoverPalettes {
    val PALETTE = listOf(
        Color(0xFF613F30) to Color(0xFF40291E),   // 暖棕
        Color(0xFF4B644F) to Color(0xFF2B3B2F),   // 冷绿
        Color(0xFF3F5976) to Color(0xFF27374B),   // 蓝灰
        Color(0xFF345657) to Color(0xFF213A3B),   // 墨青
        Color(0xFF6C4040) to Color(0xFF472929),   // 酒红
        Color(0xFF554972) to Color(0xFF372E4E),   // 紫灰
        Color(0xFF705537) to Color(0xFF4B3721),   // 驼金
        Color(0xFF42554B) to Color(0xFF2A3932)    // 松绿
    )
}
