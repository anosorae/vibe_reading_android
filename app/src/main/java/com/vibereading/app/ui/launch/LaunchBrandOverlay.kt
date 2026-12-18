package com.vibereading.app.ui.launch

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vibereading.app.R
import com.vibereading.app.ui.theme.IndigoColors
import kotlinx.coroutines.delay

/**
 * 进程级「品牌页只播一次」标记。
 *
 * 冷启动播一次；旋转不重播（`savedInstanceState != null` 时 MainActivity 本来就不放品牌页），
 * 这里再兜一层：系统在没有 savedInstanceState 的情况下重建 Activity 时也不重播。
 */
object LaunchBrandState {
    @Volatile
    var played: Boolean = false
}

/** 品牌页时间线：系统启动页图标原地承接 → 名称淡入 → 停留 → 整页淡出露出书架。 */
private const val NAME_DELAY_MS = 120L
private const val NAME_FADE_MS = 220
private const val HOLD_MS = 600L
private const val FADE_OUT_MS = 260

/**
 * 与系统启动页图标框同尺寸，图标才不跳动。
 *
 * AOSP 的启动页图标框实测是 **192dp**（Pixel 7 / API 35 上量得 191.6dp，且居中于窗口）；
 * 这个尺寸定义在 SystemUI 里、App 读不到，所以写死实测值。OEM 若用别的尺寸，
 * 系统启动页淡出与品牌页淡入之间会有一处轻微大小差，由淡入淡出吸收。
 *
 * 画面比例另有讲究：系统启动页把视口按 288dp 显示并居中裁剪到 192dp 窗口
 * （实测，改固有尺寸/视口都改变不了该口径），全图画在启动页会被裁掉边缘。
 * 因此启动页专用矢量 `ic_splash_icon` 把画面预缩到视口中心（生成脚本里的
 * SPLASH 变换），裁剪后正好呈现全图；品牌页用同源全图矢量 `ic_brand_icon`
 * 按 192dp 全图渲染——两边呈现同一张全图，交接时无比例突变。
 */
private val BrandIconSize = 192.dp
private val NameGap = 28.dp

/**
 * 冷启动品牌页：盖在 App 首帧之上，图标与系统启动页是同一张图、同一个位置，
 * 所以系统启动页淡出时看起来是「同一枚图标继续停留」，随后整页淡出露出书架。
 *
 * [backgroundColor] 必须传**启动窗口底色**（`launch_background_light/dark`），
 * 不能用 `MaterialTheme.colorScheme.background`：用户换主题色后页面底色会变，
 * 品牌页若跟着变，就会在系统启动页 → 品牌页之间跳一下。底色差异由淡出过渡自然吸收。
 */
@Composable
fun LaunchBrandOverlay(
    backgroundColor: Color,
    onFirstFrame: () -> Unit,
    onFinished: () -> Unit
) {
    val overlayAlpha = remember { Animatable(1f) }
    val textAlpha = remember { Animatable(0f) }
    // 文字颜色按启动底色亮度直接决定，不依赖 MaterialTheme：冷启动首帧主题可能尚未就绪，
    // 避免深色底上压深字（或反之）看不清。
    val darkBackground = backgroundColor.luminance() < 0.5f
    val titleColor = if (darkBackground) Color.White else IndigoColors.Charcoal
    val subtitleColor = if (darkBackground) {
        Color.White.copy(alpha = 0.72f)
    } else {
        IndigoColors.WarmGray
    }
    LaunchedEffect(Unit) {
        // 时间线必须锚在「首帧真正画出来」之后：慢设备上从组合完成到上屏可能隔好几秒，
        // 按组合时刻计时的话品牌页会在上屏前就播完，用户完全看不到。
        withFrameNanos { }
        withFrameNanos { }
        // 品牌页已上屏：放掉系统启动页（图标与底色完全一致，视觉上是同一张图在延续）
        onFirstFrame()
        LaunchBrandState.played = true
        delay(NAME_DELAY_MS)
        textAlpha.animateTo(1f, tween(NAME_FADE_MS, easing = FastOutSlowInEasing))
        delay(HOLD_MS)
        overlayAlpha.animateTo(0f, tween(FADE_OUT_MS, easing = FastOutSlowInEasing))
        onFinished()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundColor)
            .graphicsLayer { alpha = overlayAlpha.value }
            // 品牌页期间吞掉触摸，避免点到底下还没露出来的页面
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
    ) {
        // 全图矢量按 192dp 渲染：与系统启动页（预缩画面经居中裁剪后呈现的全图）
        // 比例、位置完全一致，交接时图标原地不动、无突变。
        Image(
            painter = painterResource(R.drawable.ic_brand_icon),
            contentDescription = null,
            modifier = Modifier.align(Alignment.Center).size(BrandIconSize)
        )
        // 文字从图标下缘往下排：用 TopCenter + 显式偏移，不能用 Center 偏移
        // （Center 偏移是按文字块自身中心定位，文字一多就会压到图标上）
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = maxHeight / 2 + BrandIconSize / 2 + NameGap)
                .graphicsLayer { alpha = textAlpha.value },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "译读",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = titleColor
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "用双语，阅读更大的世界",
                style = MaterialTheme.typography.bodyMedium,
                color = subtitleColor
            )
        }
    }
}
