package com.vibereading.app.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.vibereading.app.ui.bookshelf.BookCover
import com.vibereading.app.ui.bookshelf.percentLabel
import com.vibereading.app.ui.components.AppPageTitle
import com.vibereading.app.ui.components.AppSegmentedControl
import com.vibereading.app.ui.components.SoftCard
import com.vibereading.app.ui.theme.FunctionalColors
import com.vibereading.app.ui.theme.LocalStableSystemBarInsets
import java.time.LocalDate

/**
 * 统计 Tab 页（方案 A · 晴空 iOS 极简）：本周 / 近 30 天阅读头牌卡 + 书库四格 + 最近阅读。
 * 页面左右 20dp、24dp 圆角白卡；左上角只有大标题，不挂任何小字副标题。
 */
@Composable
internal fun StatisticsScreen(
    vm: StatisticsViewModel,
    onOpenBook: (Long) -> Unit,
    bottomChromePadding: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val state by vm.uiState.collectAsState()
    val stableInsets = LocalStableSystemBarInsets.current

    LifecycleStartEffect(vm) {
        vm.onForeground()
        onStopOrDispose { vm.onBackground() }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = stableInsets
    ) { padding ->
        val stats = state.stats
        val hasReadingHistory = stats.totalSeconds > 0L
        when {
            state.isLoading -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 20.dp)
            ) {
                Spacer(Modifier.height(10.dp))
                AppPageTitle("统计")
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }
            stats.bookCount == 0 && !hasReadingHistory ->
                StatsEmptyContent(Modifier.fillMaxSize().padding(padding))
            else -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
            ) {
                Spacer(Modifier.height(10.dp))
                AppPageTitle("统计")
                Spacer(Modifier.height(14.dp))
                ReadingTimeCard(stats)
                // 删空书架后只保留历史阅读时长，书库概览与最近阅读不再展示空壳
                if (stats.bookCount > 0) {
                    SectionTitle("书库")
                    OverviewGridCard(stats)
                }
                if (stats.recent.isNotEmpty()) {
                    SectionTitle("最近阅读")
                    RecentReadingCard(stats, onOpenBook)
                }
                // AppShell 的玻璃底栏悬浮在内容上方；预留「底栏 + 呼吸」的完整滚动余量
                Spacer(Modifier.height(bottomChromePadding + 8.dp))
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        title,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.1).sp,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 9.dp)
    )
}

/** 阅读时长头牌卡：大数字 + 7 天自然周 / 30 天滚动柱状图 + 今日/累计/日均三列。 */
@Composable
private fun ReadingTimeCard(stats: ReadingStats) {
    var windowDays by rememberSaveable { mutableIntStateOf(7) }
    val today = LocalDate.ofEpochDay(stats.todayEpochDay)
    val todayIndex = if (windowDays == 7) today.dayOfWeek.value - 1 else windowDays - 1
    val heroSeconds = if (windowDays == 7) {
        stats.weekSeconds
    } else {
        windowTotal(stats.dailyTotals, stats.todayEpochDay, windowDays)
    }
    val rangeLabel = if (windowDays == 7) "本周" else "近 $windowDays 天"
    SoftCard(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (windowDays == 7) "本周阅读" else "近 30 天阅读",
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            AppSegmentedControl(
                options = listOf("7 天", "30 天"),
                selectedIndex = if (windowDays == 7) 0 else 1,
                onSelect = { windowDays = if (it == 0) 7 else 30 },
                fontSize = 11.5.sp,
                lineHeight = 15.sp
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            formatReadingDuration(heroSeconds),
            fontSize = 31.sp,
            lineHeight = 38.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        if (stats.totalSeconds == 0L) {
            Box(
                modifier = Modifier.fillMaxWidth().height(110.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "暂无时长记录",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val series = remember(stats.dailyTotals, stats.todayEpochDay, windowDays) {
                if (windowDays == 7) {
                    weekSeries(stats.dailyTotals, stats.todayEpochDay)
                } else {
                    dailySeries(stats.dailyTotals, stats.todayEpochDay, windowDays)
                }
            }
            val chartDescription =
                "${rangeLabel}阅读时长柱状图，总计 ${formatReadingDuration(heroSeconds)}"
            DailyBarsChart(
                series = series,
                todayIndex = todayIndex,
                description = chartDescription,
                modifier = Modifier.fillMaxWidth().height(110.dp)
            )
            Spacer(Modifier.height(8.dp))
            ChartDayLabels(stats.todayEpochDay, windowDays)
        }
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HeroStat(
                label = "今日",
                value = formatReadingDuration(stats.todaySeconds),
                modifier = Modifier.weight(1f)
            )
            HeroStatDivider()
            HeroStat(
                label = "累计",
                value = formatReadingDuration(stats.totalSeconds),
                modifier = Modifier.weight(1f).padding(start = 14.dp)
            )
            HeroStatDivider()
            HeroStat(
                label = "日均",
                value = formatReadingDuration(stats.avgDailySeconds),
                modifier = Modifier.weight(1f).padding(start = 14.dp)
            )
        }
    }
}

@Composable
private fun HeroStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            value,
            fontSize = 16.5.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.2).sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HeroStatDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(30.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    )
}

/** 柱状图横轴标签：7 天固定周一至周日；30 天稀疏标日期，今天有日期并高亮。 */
@Composable
private fun ChartDayLabels(todayEpochDay: Long, windowDays: Int) {
    val today = LocalDate.ofEpochDay(todayEpochDay)
    val todayIndex = if (windowDays == 7) today.dayOfWeek.value - 1 else windowDays - 1
    val firstDayEpochDay = todayEpochDay - windowDays + 1
    val weekLabels = listOf("一", "二", "三", "四", "五", "六", "日")
    val sparseIndices = remember(windowDays) {
        if (windowDays == 7) emptySet() else setOf(0, 7, 14, 21, windowDays - 1)
    }
    Row(Modifier.fillMaxWidth()) {
        repeat(windowDays) { index ->
            val isToday = index == todayIndex
            val text = when {
                windowDays == 7 -> weekLabels[index]
                index in sparseIndices -> {
                    val date = LocalDate.ofEpochDay(firstDayEpochDay + index)
                    "${date.monthValue}/${date.dayOfMonth}"
                }
                else -> ""
            }
            // 首尾标签贴边对齐，避免稀疏日期在窄屏下溢出图表边界或与邻近标签重叠
            val horizontalAlign = when {
                windowDays == 7 -> Alignment.CenterHorizontally
                index == 0 -> Alignment.Start
                index == windowDays - 1 -> Alignment.End
                else -> Alignment.CenterHorizontally
            }
            Text(
                text,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                color = if (isToday) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                softWrap = false,
                maxLines = 1,
                modifier = Modifier
                    .weight(1f)
                    .wrapContentWidth(align = horizontalAlign, unbounded = true)
            )
        }
    }
}

/** 迷你柱状图：有记录的天画主色浅化柱，今天用主色渐变高亮；无记录的天画描边色小桩。 */
@Composable
private fun DailyBarsChart(
    series: List<Long>,
    todayIndex: Int,
    description: String,
    modifier: Modifier = Modifier
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val dimmedColor = activeColor.copy(alpha = 0.38f)
    // 空日小桩用 outline（各主题亮/暗卡片上非文字对比均 ≥3:1）
    val emptyColor = MaterialTheme.colorScheme.outline
    Canvas(modifier = modifier.semantics { this.contentDescription = description }) {
        val maxSeconds = series.max().coerceAtLeast(1L)
        val slot = size.width / series.size
        val gap = 2.dp.toPx()
        val maxBar = 18.dp.toPx()
        val barWidth = (slot - gap).coerceAtMost(maxBar).coerceAtLeast(2.dp.toPx())
        val stub = 3.dp.toPx()
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
        series.forEachIndexed { index, seconds ->
            val barHeight = if (seconds > 0L) {
                (seconds.toFloat() / maxSeconds * (size.height - stub)).coerceAtLeast(stub * 2f)
            } else {
                stub
            }
            val left = index * slot + (slot - barWidth) / 2f
            val top = size.height - barHeight
            if (index == todayIndex) {
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(activeColor.copy(alpha = 0.72f), activeColor),
                        startY = top,
                        endY = size.height
                    ),
                    topLeft = Offset(left, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = corner
                )
            } else {
                drawRoundRect(
                    color = if (seconds > 0L) dimmedColor else emptyColor,
                    topLeft = Offset(left, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = corner
                )
            }
        }
    }
}

/** 书库概览：藏书 / 在读 / 读到末章 / 章节总量，常规一行四列，窄屏或大字号切为 2×2。 */
@Composable
private fun OverviewGridCard(stats: ReadingStats) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val twoByTwo = maxWidth < 320.dp || fontScale > 1.3f
        val cells = listOf(
            OverviewStat(
                value = formatStatCount(stats.bookCount),
                label = "藏书",
                dotColor = MaterialTheme.colorScheme.primary
            ),
            OverviewStat(
                value = formatStatCount(stats.readingCount),
                label = "在读",
                dotColor = FunctionalColors.Green
            ),
            OverviewStat(
                value = formatStatCount(stats.reachedEndCount),
                label = "读到末章",
                dotColor = FunctionalColors.Orange
            ),
            OverviewStat(
                value = formatStatCount(stats.totalChapters),
                label = "章节总量",
                dotColor = MaterialTheme.colorScheme.secondary
            )
        )
        SoftCard(contentPadding = PaddingValues(horizontal = 6.dp, vertical = 16.dp)) {
            if (twoByTwo) {
                Column {
                    OverviewGridRow(cells.subList(0, 2))
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                    )
                    OverviewGridRow(cells.subList(2, 4))
                }
            } else {
                OverviewGridRow(cells)
            }
        }
    }
}

private data class OverviewStat(
    val value: String,
    val label: String,
    val dotColor: Color
)

@Composable
private fun OverviewGridRow(cells: List<OverviewStat>) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        cells.forEachIndexed { index, cell ->
            if (index > 0) StatCellDivider()
            StatCell(
                value = cell.value,
                label = cell.label,
                dotColor = cell.dotColor,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun StatCell(
    value: String,
    label: String,
    dotColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            value,
            fontSize = 24.sp,
            lineHeight = 29.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                label,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StatCellDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(30.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    )
}

/** 最近阅读：小封面缩略图 + 书名/进度说明 + 右侧百分比。 */
@Composable
private fun RecentReadingCard(stats: ReadingStats, onOpenBook: (Long) -> Unit) {
    SoftCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp)) {
        stats.recent.forEachIndexed { index, item ->
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onOpenBook(item.bookId) }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val thumbShape = RoundedCornerShape(8.dp)
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 50.dp)
                        .shadow(
                            elevation = 4.dp,
                            shape = thumbShape,
                            ambientColor = Color.Black.copy(alpha = 0.06f),
                            spotColor = Color.Black.copy(alpha = 0.10f)
                        )
                        .clip(thumbShape)
                ) {
                    BookCover(
                        title = item.title,
                        coverPath = item.coverPath,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        item.title,
                        fontSize = 14.5.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(3.dp))
                    val caption = buildString {
                        append("已读 ${item.readChapters}/${item.totalChapters} 章")
                        if (item.translatedCount > 0) append(" · 已译 ${item.translatedCount} 章")
                        if (item.seconds > 0L) append(" · 累读 ${formatReadingDuration(item.seconds)}")
                    }
                    Text(
                        caption,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    percentLabel(item.progress),
                    fontSize = 13.5.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun StatsEmptyContent(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.background(MaterialTheme.colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Outlined.BarChart,
                contentDescription = null,
                modifier = Modifier.size(42.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "还没有可统计的内容",
            fontSize = 18.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "先去书架导入一本书，阅读轨迹会在这里汇聚。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
