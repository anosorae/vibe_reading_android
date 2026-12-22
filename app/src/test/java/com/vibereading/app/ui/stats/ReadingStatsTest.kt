package com.vibereading.app.ui.stats

import com.vibereading.app.domain.model.Book
import com.vibereading.app.domain.model.BookShelfItem
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** 统计聚合纯函数：断言结构化结果（计数、时长口径、序列、格式化），不涉及 UI。 */
class ReadingStatsTest {

    private fun item(
        id: Long,
        title: String = "书$id",
        totalChapters: Int = 10,
        translated: Int = 0,
        progress: Float = 0f,
        lastReadAt: Long = 0L
    ) = BookShelfItem(
        book = Book(
            id = id,
            title = title,
            totalChapters = totalChapters,
            lastReadAt = lastReadAt
        ),
        translatedCount = translated,
        progress = progress
    )

    // ── 藏书/章节计数 ──

    @Test
    fun `空书库全部为零且无最近阅读`() {
        val stats = readingStatsOf(emptyList())
        assertEquals(0, stats.bookCount)
        assertEquals(0, stats.totalChapters)
        assertEquals(0, stats.recent.size)
        assertEquals(0L, stats.totalSeconds)
        assertEquals(0L, stats.weekSeconds)
        assertEquals(0L, stats.avgDailySeconds)
    }

    @Test
    fun `混合书库的在读与读到末章计数`() {
        val stats = readingStatsOf(
            listOf(
                item(id = 1, totalChapters = 10, progress = 0f),    // 未开始
                item(id = 2, totalChapters = 100, progress = 0.5f), // 在读
                item(id = 3, totalChapters = 4, progress = 1f)      // 读到末章
            )
        )
        assertEquals(3, stats.bookCount)
        assertEquals(1, stats.readingCount)
        assertEquals(1, stats.reachedEndCount)
        assertEquals(114, stats.totalChapters)
    }

    // ── 阅读时长聚合口径 ──

    @Test
    fun `今日本周累计与活跃天均值`() {
        // today 取一个周一（2026-09-21 是周一）
        val today = LocalDate.of(2026, 9, 21).toEpochDay()
        assertEquals(0, LocalDate.ofEpochDay(today).dayOfWeek.value - 1) // 自检：周一
        val snapshot = ReadingTimeSnapshot(
            dailyTotals = mapOf(
                today - 10L to 600L,  // 上周：只进累计
                today - 3L to 1800L,  // 上周五：本周从今天（周一）起算，不算本周
                today to 3600L        // 今天
            ),
            todayEpochDay = today
        )
        val stats = readingStatsOf(emptyList(), snapshot)
        assertEquals(3600L, stats.todaySeconds)
        assertEquals(3600L, stats.weekSeconds)
        assertEquals(6000L, stats.totalSeconds)
        assertEquals(2000L, stats.avgDailySeconds) // 6000 ÷ 3 个有记录的天
    }

    @Test
    fun `未来日期记录被忽略且不参与任何口径`() {
        val today = LocalDate.of(2026, 9, 21).toEpochDay() // 周一
        val future = today + 5L
        val snapshot = ReadingTimeSnapshot(
            dailyTotals = mapOf(
                today - 1L to 120L, // 上周日：只进累计
                today to 60L,
                future to 999L
            ),
            todayEpochDay = today
        )
        val stats = readingStatsOf(emptyList(), snapshot)
        assertEquals(60L, stats.todaySeconds)
        assertEquals(60L, stats.weekSeconds)
        assertEquals(180L, stats.totalSeconds)
        assertEquals(90L, stats.avgDailySeconds) // 180 ÷ 2 个有记录的天（未来记录不计）
        assertEquals(setOf(today - 1L, today), stats.dailyTotals.keys)
    }

    @Test
    fun `本周从周一起算且含上周日不混入`() {
        // 2026-09-20 是周日；以它为 today，本周起于 09-14（周一）
        val sunday = LocalDate.of(2026, 9, 20).toEpochDay()
        val snapshot = ReadingTimeSnapshot(
            dailyTotals = mapOf(
                sunday - 7L to 100L,   // 上周一：不算本周
                sunday - 6L to 200L,   // 本周一
                sunday to 300L         // 今天（周日）
            ),
            todayEpochDay = sunday
        )
        val stats = readingStatsOf(emptyList(), snapshot)
        assertEquals(500L, stats.weekSeconds)
        assertEquals(300L, stats.todaySeconds)
    }

    @Test
    fun `滚动窗口序列补零且旧到新排列`() {
        val today = 100L
        val series = dailySeries(
            dailyTotals = mapOf(98L to 60L, 100L to 120L),
            todayEpochDay = today,
            windowDays = 7
        )
        assertEquals(listOf(0L, 0L, 0L, 0L, 60L, 0L, 120L), series)
        assertEquals(180L, windowTotal(mapOf(98L to 60L, 100L to 120L), today, 7))
    }

    @Test
    fun `滚动窗口总时长只统计近 30 天含今天`() {
        val today = 100L
        val totals = mapOf(
            69L to 999L, // today - 31：超出 30 天窗口
            70L to 500L, // today - 30：超出窗口（窗口从 today - 29 起）
            71L to 120L, // today - 29：窗口首日
            100L to 60L  // 今天
        )
        assertEquals(180L, windowTotal(totals, today, 30))
        assertEquals(0L, windowTotal(emptyMap(), today, 30))
    }

    @Test
    fun `自然周序列周中从周一到周日且未来补零`() {
        // 2026-09-23 是周三，本周一为 2026-09-21
        val today = LocalDate.of(2026, 9, 23).toEpochDay()
        val monday = today - 2L
        val previousSunday = monday - 1L
        val dailyTotals = mapOf(
            previousSunday to 555L, // 上周日：不属于本周
            monday to 100L,
            today to 300L,
            today + 2L to 999L // 未来日期：补零
        )
        val series = weekSeries(dailyTotals, today)
        assertEquals(listOf(100L, 0L, 300L, 0L, 0L, 0L, 0L), series)

        val stats = readingStatsOf(
            emptyList(),
            ReadingTimeSnapshot(dailyTotals = dailyTotals, todayEpochDay = today)
        )
        assertEquals(stats.weekSeconds, series.sum())
        assertEquals(400L, stats.weekSeconds)
    }

    @Test
    fun `自然周序列在周一与周日边界对齐`() {
        // 周一：今天就是本周第一天
        val monday = LocalDate.of(2026, 9, 21).toEpochDay()
        val mondaySeries = weekSeries(
            mapOf(monday - 1L to 999L, monday to 60L),
            monday
        )
        assertEquals(listOf(60L, 0L, 0L, 0L, 0L, 0L, 0L), mondaySeries)

        // 周日：今天落在序列最后一格
        val sunday = LocalDate.of(2026, 9, 20).toEpochDay()
        val sundayDaily = mapOf(
            sunday - 7L to 999L, // 上周日
            sunday - 6L to 30L,  // 本周一
            sunday to 60L        // 今天（周日）
        )
        val sundaySeries = weekSeries(sundayDaily, sunday)
        assertEquals(listOf(30L, 0L, 0L, 0L, 0L, 0L, 60L), sundaySeries)
        val stats = readingStatsOf(
            emptyList(),
            ReadingTimeSnapshot(dailyTotals = sundayDaily, todayEpochDay = sunday)
        )
        assertEquals(stats.weekSeconds, sundaySeries.sum())
        assertEquals(90L, stats.weekSeconds)
    }

    @Test
    fun `自然周序列跨年沿用同一周`() {
        // 2026-01-01 是周四，本周一为 2025-12-29
        val today = LocalDate.of(2026, 1, 1).toEpochDay()
        val monday = LocalDate.of(2025, 12, 29).toEpochDay()
        val series = weekSeries(
            mapOf(
                monday - 1L to 999L, // 2025-12-28 上周日
                monday to 100L,
                today to 200L
            ),
            today
        )
        assertEquals(listOf(100L, 0L, 0L, 200L, 0L, 0L, 0L), series)
        val stats = readingStatsOf(
            emptyList(),
            ReadingTimeSnapshot(
                dailyTotals = mapOf(monday to 100L, today to 200L),
                todayEpochDay = today
            )
        )
        assertEquals(stats.weekSeconds, series.sum())
        assertEquals(300L, stats.weekSeconds)
    }

    // ── 最近阅读 ──

    @Test
    fun `最近阅读按 lastReadAt 倒序并截断到上限，带本书时长`() {
        val items = (1..7).map { index ->
            item(id = index.toLong(), totalChapters = 20, translated = index, progress = 0.1f * index,
                lastReadAt = index * 100L)
        }
        val snapshot = ReadingTimeSnapshot(
            dailyTotals = emptyMap(),
            bookTotals = mapOf(7L to 3600L, 3L to 90L)
        )
        val stats = readingStatsOf(items, snapshot)
        assertEquals(ReadingStats.RECENT_LIMIT, stats.recent.size)
        // 最近的是 id 7..3；未读过的书（lastReadAt = 0）不进入列表
        assertEquals(listOf(7L, 6L, 5L, 4L, 3L), stats.recent.map { it.bookId })
        assertEquals(3600L, stats.recent.first().seconds)
        assertEquals(90L, stats.recent.last().seconds)
        assertEquals(0L, stats.recent[1].seconds) // 无记录的书为 0，展示层隐藏「累读」
        // 已读章节数与书架徽标同一口径（progress × 总章数四舍五入：0.3 × 20 = 6）
        assertEquals(6, stats.recent.last().readChapters)
    }

    @Test
    fun `lastReadAt 为零的书不进入最近阅读`() {
        val stats = readingStatsOf(
            listOf(
                item(id = 1, progress = 0.5f, lastReadAt = 0L),
                item(id = 2, progress = 0f, lastReadAt = 500L)
            )
        )
        assertEquals(listOf(2L), stats.recent.map { it.bookId })
    }

    @Test
    fun `已删除书的历史时长计入总时长但不进入最近阅读`() {
        val today = LocalDate.of(2026, 9, 21).toEpochDay()
        val stats = readingStatsOf(
            items = listOf(item(id = 2L, progress = 0.5f, lastReadAt = 500L)),
            time = ReadingTimeSnapshot(
                dailyTotals = mapOf(today to 300L),
                bookTotals = mapOf(1L to 999L, 2L to 60L),
                todayEpochDay = today
            )
        )
        assertEquals(1, stats.bookCount)
        assertEquals(300L, stats.totalSeconds)
        assertEquals(300L, stats.todaySeconds)
        assertEquals(listOf(2L), stats.recent.map { it.bookId })
        assertEquals(60L, stats.recent.single().seconds)
    }

    // ── 格式化 ──

    @Test
    fun `时长格式化按中文习惯`() {
        assertEquals("0 分", formatReadingDuration(0L))
        assertEquals("不足 1 分钟", formatReadingDuration(59L))
        assertEquals("1 分", formatReadingDuration(60L))
        assertEquals("42 分", formatReadingDuration(42L * 60L + 59L))
        assertEquals("1 小时", formatReadingDuration(3600L))
        assertEquals("3 小时 24 分", formatReadingDuration(3L * 3600L + 24L * 60L))
    }

    @Test
    fun `数字格式化按中文习惯折算万与亿`() {
        assertEquals("0", formatStatCount(0))
        assertEquals("9999", formatStatCount(9999))
        assertEquals("1万", formatStatCount(10000))
        assertEquals("1.2万", formatStatCount(12345))
        assertEquals("3万", formatStatCount(30000))
        assertEquals("12.3万", formatStatCount(123456))
        assertEquals("1亿", formatStatCount(100_000_000))
        assertEquals("1.2亿", formatStatCount(123_456_789))
        assertEquals("1.5亿", formatStatCount(150_000_000))
        assertEquals("10亿", formatStatCount(1_000_000_000))
        assertEquals("21.5亿", formatStatCount(Int.MAX_VALUE))
    }

    @Test
    fun `数字格式化在非英语 Locale 下仍使用点号`() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.FRANCE)
            assertEquals("1.2万", formatStatCount(12345))
            assertEquals("1.2亿", formatStatCount(123_456_789))
        } finally {
            Locale.setDefault(original)
        }
    }
}
