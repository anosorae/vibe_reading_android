package com.vibereading.app.ui.stats

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.vibereading.app.data.local.AppDatabase
import com.vibereading.app.data.repository.BookRepository
import com.vibereading.app.data.repository.ReadingTimeRepository
import com.vibereading.app.domain.model.Chapter
import com.vibereading.app.newInMemoryDb
import com.vibereading.app.seedBookAndChapters
import com.vibereading.app.ui.theme.VibeReadingTheme
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 统计页冒烟：空库引导、时长卡与概览磁贴（数据经真实 Room 内存库流出，断言关键文案）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StatisticsScreenTest {

    @get:Rule val compose = createComposeRule()

    @Test
    fun `空书库显示引导文案`() {
        val db = newInMemoryDb()
        try {
            val vm = StatisticsViewModel(BookRepository(db.bookDao()), ReadingTimeRepository(db.readingTimeDao()))
            compose.setContent {
                VibeReadingTheme { StatisticsScreen(vm = vm, onOpenBook = {}) }
            }
            // Room 流在 IO 线程首发，等空库引导出现再断言，避免与加载态竞态
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("还没有可统计的内容").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("还没有可统计的内容").assertIsDisplayed()
        } finally {
            db.close()
        }
    }

    @Test
    fun `删空书库后仍显示历史阅读时长且不显示书库概览`() {
        runBlocking {
            val db = newInMemoryDb()
            try {
                seedBookAndChapters(db, bookId = 1L, chapterCount = 1)
                db.readingTimeDao().addSeconds(1L, LocalDate.now().toEpochDay(), 120L)
                db.bookDao().deleteById(1L)
                val vm = StatisticsViewModel(BookRepository(db.bookDao()), ReadingTimeRepository(db.readingTimeDao()))
                compose.setContent {
                    VibeReadingTheme { StatisticsScreen(vm = vm, onOpenBook = {}) }
                }
                compose.waitUntil(5_000) {
                    compose.onAllNodesWithText("本周阅读").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithText("本周阅读").assertIsDisplayed()
                compose.onNodeWithContentDescription("本周阅读时长柱状图，总计 2 分").assertExists()
                compose.onAllNodesWithText("2 分").assertCountEquals(4) // 头牌 + 今日/累计/日均
                compose.onAllNodesWithText("书库").assertCountEquals(0)
                compose.onAllNodesWithText("最近阅读").assertCountEquals(0)
                compose.onAllNodesWithText("还没有可统计的内容").assertCountEquals(0)
            } finally {
                db.close()
            }
        }
    }

    @Test
    fun `有书时显示时长卡与概览磁贴`() {
        runBlocking {
            val db = newInMemoryDb()
            try {
                seedBookAndChapters(db, bookId = 1L, chapterCount = 3)
                markAllChaptersDone(db)
                // 当天读满 2 分钟：时长卡应显示「2 分」，趋势图取代空态
                repeat(2) { db.readingTimeDao().addSeconds(1L, LocalDate.now().toEpochDay(), 60L) }
                val vm = StatisticsViewModel(BookRepository(db.bookDao()), ReadingTimeRepository(db.readingTimeDao()))
                compose.setContent {
                    VibeReadingTheme { StatisticsScreen(vm = vm, onOpenBook = {}) }
                }
                compose.waitUntil(5_000) {
                    compose.onAllNodesWithText("藏书").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithText("统计").assertIsDisplayed()
                compose.onNodeWithText("本周阅读").assertIsDisplayed()
                compose.onNodeWithContentDescription("本周阅读时长柱状图，总计 2 分").assertExists()
                // 头牌卡改成本周阅读在前、书库概览在后，小视口下书库/底部三列可能落出屏幕：断言已组合
                compose.onNodeWithText("藏书").assertExists()
                compose.onNodeWithText("今日").assertExists()
                compose.onAllNodesWithText("书库的阅读全景").assertCountEquals(0)
                compose.onAllNodesWithText("统计口径：阅读进度与已译章节为本地书库实时数据").assertCountEquals(0)
                compose.onNodeWithText("累计").assertExists()
                // 有记录（今日 2 分钟）时趋势区不再显示空态
                compose.onNodeWithText("暂无时长记录").assertDoesNotExist()
            } finally {
                db.close()
            }
        }
    }

    @Test
    fun `无时长记录时趋势区显示空态`() {
        runBlocking {
            val db = newInMemoryDb()
            try {
                seedBookAndChapters(db, bookId = 1L, chapterCount = 3)
                val vm = StatisticsViewModel(BookRepository(db.bookDao()), ReadingTimeRepository(db.readingTimeDao()))
                compose.setContent {
                    VibeReadingTheme { StatisticsScreen(vm = vm, onOpenBook = {}) }
                }
                compose.waitUntil(5_000) {
                    compose.onAllNodesWithText("暂无时长记录").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithText("本周阅读").assertExists()
                // 0 秒统一显示「0 分」：头牌大数字与今日/累计/日均三列共 4 处，不再出现「不足 1 分钟」
                compose.onAllNodesWithText("0 分").assertCountEquals(4)
                compose.onAllNodesWithText("不足 1 分钟").assertCountEquals(0)
                // 空态在卡片下部，Robolectric 视口可能折叠在屏外：断言已组合即可
                compose.onNodeWithText("暂无时长记录").assertExists()
            } finally {
                db.close()
            }
        }
    }

    @Test
    fun `7 天与 30 天切换联动头牌标题和总时长`() {
        runBlocking {
            val db = newInMemoryDb()
            try {
                seedBookAndChapters(db, bookId = 1L, chapterCount = 3)
                val today = LocalDate.now()
                val todayEpochDay = today.toEpochDay()
                // 今天 60 秒、20 天前 120 秒、40 天前 999 秒：
                // 本周（周一至今天）= 60 秒；近 30 天滚动窗口 = 60 + 120 = 180 秒
                db.readingTimeDao().addSeconds(1L, todayEpochDay, 60L)
                db.readingTimeDao().addSeconds(1L, todayEpochDay - 20L, 120L)
                db.readingTimeDao().addSeconds(1L, todayEpochDay - 40L, 999L)
                val vm = StatisticsViewModel(BookRepository(db.bookDao()), ReadingTimeRepository(db.readingTimeDao()))
                compose.setContent {
                    VibeReadingTheme { StatisticsScreen(vm = vm, onOpenBook = {}) }
                }
                compose.waitUntil(5_000) {
                    compose.onAllNodesWithText("藏书").fetchSemanticsNodes().isNotEmpty()
                }

                // 默认 7 天：自然周标签固定周一至周日，头牌与柱状图同口径
                compose.onNodeWithText("本周阅读").assertExists()
                compose.onAllNodesWithText("1 分").assertCountEquals(2) // 头牌大数字 + 今日
                compose.onNodeWithContentDescription("本周阅读时长柱状图，总计 1 分").assertExists()
                listOf("一", "二", "三", "四", "五", "六", "日").forEach { label ->
                    compose.onNodeWithText(label).assertExists()
                }

                compose.onNodeWithText("30 天").performClick()
                compose.onNodeWithText("近 30 天阅读").assertExists()
                compose.onNodeWithText("本周阅读").assertDoesNotExist()
                compose.onNodeWithText("3 分").assertExists()
                compose.onNodeWithContentDescription("近 30 天阅读时长柱状图，总计 3 分").assertExists()
                // 30 天稀疏标签必须包含今天并高亮，日期文字非空
                compose.onNodeWithText("${today.monthValue}/${today.dayOfMonth}").assertExists()
            } finally {
                db.close()
            }
        }
    }

    private suspend fun markAllChaptersDone(db: AppDatabase) {
        db.openHelper.writableDatabase.execSQL(
            "UPDATE chapters SET status = ${Chapter.STATUS_DONE}, translatedContent = '译文'"
        )
    }
}
