package com.vibereading.app.ui.bookshelf

import android.graphics.BitmapFactory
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
import com.vibereading.app.log.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 书架封面：有 [coverPath]（EPUB 内置封面落盘，ADR-002 D6）时加载真实封面，
 * 失败/为空回退程序化渐变占位（按书名 hash 选色 → 横排书名 → 书脊高光）。
 */
@Composable
fun BookCover(
    title: String,
    modifier: Modifier = Modifier,
    coverPath: String? = null
) {
    val bitmap = coverPath?.let { path ->
        produceState<android.graphics.Bitmap?>(initialValue = null, key1 = path) {
            value = withContext(Dispatchers.IO) {
                try {
                    BookImageStore.coverFile(path).takeIf { it.exists() }
                        ?.let { BitmapFactory.decodeFile(it.absolutePath) }
                } catch (e: Exception) {
                    AppLog.put("封面解码失败，回退渐变占位: $path", e)
                    null
                }
            }
        }.value
    }

    Box(modifier = modifier) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = title,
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

/** 封面渐变色板：暖棕 / 冷绿 / 蓝灰 / 墨青 / 酒红 等低饱和组合。 */
private object CoverPalettes {
    val PALETTE = listOf(
        Color(0xFF8A5A44) to Color(0xFF5C3A2B),   // 暖棕
        Color(0xFF6B8F71) to Color(0xFF3E5543),   // 冷绿
        Color(0xFF5B7FA8) to Color(0xFF384F6B),   // 蓝灰
        Color(0xFF4A7B7D) to Color(0xFF2F5354),   // 墨青
        Color(0xFF9A5B5B) to Color(0xFF663A3A),   // 酒红
        Color(0xFF7A6BA0) to Color(0xFF4E4270),   // 紫灰
        Color(0xFFA07A4E) to Color(0xFF6B4F2F),   // 驼金
        Color(0xFF5E7A6B) to Color(0xFF3C5247)    // 松绿
    )
}
