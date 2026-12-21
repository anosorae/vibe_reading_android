package com.vibereading.app.ui.reader.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.domain.model.Chapter
import com.vibereading.app.domain.parser.TextPurifier
import com.vibereading.app.log.AppLog
import com.vibereading.app.ui.reader.ReaderLayoutSpec
import com.vibereading.app.ui.reader.chapterHeaderText
import com.vibereading.app.ui.reader.pagination.BookWindow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 阅读页页眉/页脚（视觉覆盖层，对齐 Legado view_book_page 的 ll_header / ll_footer）：
 * - 页眉（左上）：章节号 · 章节名
 * - 页脚（左下）：当前页 / 本章总页（对齐 Legado page 提示：index+1/pageSize）
 * - 页脚（右下）：时间 + 电量图标（系统电池长方形：外框 + 正极头 + 按比例填充，
 *   不显示百分比数字，避免与阅读进度混淆）
 *
 * 只叠在分页 pager 之上、不参与排版测量、不缩排版内容区（与原文气泡/弹窗一致），
 * 显示在用户边距条带内；卷页位图不渲染页眉/页脚（对齐 Legado 位图只有正文）。
 * 时间/电量用系统受保护广播 TIME_TICK + BATTERY_CHANGED 动态注册（无需导出标记），
 * 对齐 Legado TimeBatteryReceiver。
 */
@Composable
fun PageInfoOverlays(
    window: BookWindow,
    chapters: List<Chapter>,
    activeChapterId: Long?,
    pagerState: PagerState,
    layout: ReaderLayoutSpec,
    purifier: TextPurifier? = null
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val palette = layout.palette

    // 时间 / 电量（对齐 Legado TimeBatteryReceiver）
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var battery by remember { mutableIntStateOf(initialBattery(context)) }

    DisposableEffect(context) {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_TIME_TICK -> now = System.currentTimeMillis()
                    Intent.ACTION_BATTERY_CHANGED -> {
                        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                        if (level >= 0) battery = level
                    }
                }
            }
        }
        context.registerReceiver(receiver, filter)
        onDispose { context.unregisterReceiver(receiver) }
    }

    val chapterIndex = chapters.indexOfFirst { it.id == activeChapterId }
    val inBook = chapterIndex in chapters.indices
    // 当前页/本章总页（章内相对页，ADR-001 无全局页索引）。
    // 本章整章排版未完成（打开书籍前缀排版续排中）时总页数未定：只显示当前页，
    // 排版完成由 refreshWindow 重组带出完整「当前页/总页」，避免总页数渐变跳变。
    val chapterLayoutComplete = activeChapterId != null && window.isChapterLayoutComplete(activeChapterId)
    val totalPages = activeChapterId?.let { window.pageCountInChapter(it) } ?: 0
    val currentPage = window.pageInChapterOfPage(pagerState.currentPage)
    val pageTip = when {
        totalPages <= 0 -> ""
        chapterLayoutComplete -> "${currentPage + 1}/$totalPages"
        else -> "${currentPage + 1}"
    }
    val tipColor = palette.bodyText.copy(alpha = 0.7f)

    // 系统栏/挖孔用缓存值（不随沉浸式切换变化），与排版几何一致
    val statusBarDp = with(density) { layout.geometry.statusBarPx.toDp() }
    val navBarDp = with(density) { layout.geometry.navBarPx.toDp() }
    val cutoutLeftDp = with(density) { layout.cutoutLeftPx.toDp() }
    val cutoutRightDp = with(density) { layout.cutoutRightPx.toDp() }
    // 正文内容区边界（与排版几何一致：contentTop = statusBar + padV, contentBottom = navBar + padV）
    val contentTopDp = statusBarDp + layout.paddingV.dp
    val contentBottomDp = navBarDp + layout.paddingV.dp
    // 12sp 单行文字高度（用于推算页眉/页脚离正文区间距）
    val overlayTextHeightDp = 16.dp
    // 锚点退让量：手势导航设备（如小米 HyperOS）底部 inset 可能不足 16dp，
    // 推算结果为负会让 Compose padding 直接抛 IllegalArgumentException，必须钳到 0
    // （负数语义本就是「贴边」，与上文允许叠入系统栏区域的取舍一致）
    val headerOffsetDp = (contentTopDp - layout.headerContentGap.dp - overlayTextHeightDp).coerceAtLeast(0.dp)
    val footerOffsetDp = (contentBottomDp - layout.footerContentGap.dp - overlayTextHeightDp).coerceAtLeast(0.dp)

    Box(modifier = Modifier.fillMaxSize()) {
        // ── 页眉（左上）：章节号 · 章节名 ──
        // 以正文区顶部为锚点向上退让：文字底边 = contentTop - gap，文字顶边 = contentTop - gap - textHeight
        // 若 margin 不够，文字可少量叠入系统栏区域（边到边模式下状态栏半透明，可接受）
        Text(
            text = if (inBook) chapterHeaderText(chapters, chapterIndex, purifier) else "",
            fontSize = 12.sp,
            color = tipColor,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(
                    top = headerOffsetDp,
                    start = maxOf(layout.paddingH.dp, cutoutLeftDp)
                )
        )

        // ── 页脚（左下）：当前页 / 本章总页 ──
        // 以正文区底部为锚点向下退让：文字顶边 = contentBottom - gap，文字底边 = contentBottom - gap - textHeight
        Text(
            text = pageTip,
            fontSize = 12.sp,
            color = tipColor,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(
                    bottom = footerOffsetDp,
                    start = maxOf(layout.paddingH.dp, cutoutLeftDp)
                )
        )

        // ── 页脚（右下）：时间 + 电量图标 ──
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(
                    bottom = footerOffsetDp,
                    end = maxOf(layout.paddingH.dp, cutoutRightDp)
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = timeFormat.format(Date(now)),
                fontSize = 12.sp,
                color = tipColor
            )
            Spacer(Modifier.width(8.dp))
            BatteryIcon(level = battery, color = tipColor)
        }
    }
}

/** 页脚电量图标：系统状态栏电池的长方形样式（外框 + 正极头 + 按 0..100% 比例填充）。 */
@Composable
private fun BatteryIcon(
    level: Int,
    color: Color,
    modifier: Modifier = Modifier
) {
    val clamped = level.coerceIn(0, 100)
    Canvas(
        modifier = modifier
            .size(width = 19.dp, height = 9.dp)
            .semantics { contentDescription = "电量 $clamped%" }
    ) {
        val strokePx = 1.dp.toPx()
        val nubWidthPx = 1.dp.toPx()
        val bodyWidthPx = size.width - nubWidthPx
        val cornerPx = 1.2.dp.toPx()
        // 电池主体外框：偏方正的圆角长方形描边
        drawRoundRect(
            color = color,
            topLeft = Offset(strokePx / 2f, strokePx / 2f),
            size = Size(bodyWidthPx - strokePx, size.height - strokePx),
            cornerRadius = CornerRadius(cornerPx),
            style = Stroke(width = strokePx)
        )
        // 右侧正极头（贴着外框的小方块）
        val nubHeightPx = 3.5.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(bodyWidthPx - strokePx / 2f, (size.height - nubHeightPx) / 2f),
            size = Size(nubWidthPx + strokePx / 2f, nubHeightPx),
            cornerRadius = CornerRadius(0.5.dp.toPx())
        )
        // 内部电量填充：从左侧起按比例延伸，与外框保持 1dp 间隙
        val padPx = strokePx + 1.dp.toPx()
        val innerMaxWidth = (bodyWidthPx - 2f * padPx).coerceAtLeast(0f)
        val innerHeight = (size.height - 2f * padPx).coerceAtLeast(0f)
        if (clamped > 0 && innerMaxWidth > 0f && innerHeight > 0f) {
            val fillWidth = (innerMaxWidth * clamped / 100f)
                .coerceAtLeast(1.dp.toPx())
                .coerceAtMost(innerMaxWidth)
            drawRoundRect(
                color = color,
                topLeft = Offset(padPx, padPx),
                size = Size(fillWidth, innerHeight),
                cornerRadius = CornerRadius(0.5.dp.toPx())
            )
        }
    }
}

/** 时间格式（对齐 Legado AppConst.timeFormat："HH:mm"）。 */
private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

/** 初始电量：BatteryManager 属性查询（对齐 Legado TimeBatteryReceiver 的默认 100 兜底）。 */
private fun initialBattery(context: Context): Int =
    try {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.coerceIn(0, 100) ?: 100
    } catch (e: Exception) {
        AppLog.put("读取初始电量失败，暂用默认值，等待电量广播更新", e)
        100
    }
