package com.vibereading.app.ui.reader

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 阅读时长计时器：事件驱动实现（只在心跳/空闲边界唤醒），用虚拟时钟推进，
 * 断言空闲暂停、前后台暂停/恢复、心跳落库、flush 余量与跨午夜归属等结构化行为。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReadingTimeTrackerTest {

    private var day = 20686L

    private val writes = mutableListOf<Triple<Long, Long, Long>>() // (bookId, epochDay, delta)

    private fun TestScope.newTracker(
        sinkOverride: (suspend (Long, Long, Long) -> Unit)? = null
    ): ReadingTimeTracker =
        ReadingTimeTracker(
            bookId = 7L,
            scope = backgroundScope,
            sink = sinkOverride ?: { bookId, epochDay, delta ->
                writes += Triple(bookId, epochDay, delta)
            },
            elapsedRealtimeMs = { testScheduler.currentTime },
            currentEpochDay = { day }
        )

    /** 推进虚拟时间并执行到点任务（事件驱动实现只在心跳/空闲边界有定时任务）。 */
    private fun TestScope.elapse(seconds: Long) {
        advanceTimeBy(seconds * 1_000L)
        runCurrent()
    }

    @Test
    fun `持续交互时满一个心跳即落库`() = runTest {
        val tracker = newTracker()
        tracker.start()
        elapse(30)
        tracker.onInteraction()
        elapse(30)
        // 第 60 秒累计满心跳，立即落库
        assertEquals(listOf(Triple(7L, day, 60L)), writes)
        elapse(60)
        assertEquals(2, writes.size)
        assertEquals(60L, writes.last().third)
    }

    @Test
    fun `空闲两分钟后暂停直到下一次交互恢复`() = runTest {
        val tracker = newTracker()
        tracker.start()
        // 1..120 秒：与上次交互（start）间隔不超过 2 分钟，累计两个心跳；
        // 第 120 秒正好是空闲截止点，仍计入并落库
        elapse(120)
        assertEquals(2, writes.size)
        // 空闲后不再累计、不再保留定时唤醒
        elapse(300)
        assertEquals(2, writes.size)
        // 恢复交互后从 0 重新累计，再满 60 秒才落库
        tracker.onInteraction()
        elapse(59)
        assertEquals(2, writes.size)
        elapse(1)
        assertEquals(3, writes.size)
        assertEquals(60L, writes.last().third)
    }

    @Test
    fun `高频交互不改变累计进度且不会重复计`() = runTest {
        val tracker = newTracker()
        tracker.start()
        elapse(50)
        // 模拟拖动期间高频交互：只更新空闲截止点，不丢已累计的 50 秒，也不额外计时
        repeat(100) {
            advanceTimeBy(10L)
            tracker.onInteraction()
        }
        // 50s + 1s = 51s，未满心跳
        elapse(1)
        assertTrue(writes.isEmpty())
        // 到第 60 秒仍按真实经过时间落第一个心跳
        elapse(9)
        assertEquals(listOf(Triple(7L, day, 60L)), writes)
    }

    @Test
    fun `后台同步暂停并通过 flush 落盘余量`() = runTest {
        val tracker = newTracker()
        tracker.start()
        elapse(45)
        tracker.onBackground()
        tracker.flush()
        assertEquals(listOf(Triple(7L, day, 45L)), writes)
        // 后台期间（无交互也不计数）：不产生任何写入
        elapse(120)
        assertEquals(1, writes.size)
        // 回前台并交互：从零开始累计，余量已落盘不重复
        tracker.onForeground()
        tracker.onInteraction()
        elapse(59)
        assertEquals(1, writes.size) // 59 < 60 未满心跳
        elapse(1)
        assertEquals(2, writes.size)
        assertEquals(60L, writes.last().third)
    }

    @Test
    fun `回前台后在原空闲窗口内恢复计时且不越过截止点`() = runTest {
        val tracker = newTracker()
        tracker.start()
        elapse(100) // 第 60 秒落一次心跳
        assertEquals(1, writes.size)
        tracker.onBackground()
        tracker.flush() // 落盘 40 秒余量
        assertEquals(listOf(60L, 40L), writes.map { it.third })
        elapse(10) // 后台不累计：t=110
        // 上次交互在 t=0，空闲截止 t=120：恢复后只累计 10 秒，不额外重置窗口
        tracker.onForeground()
        elapse(10)
        tracker.flush()
        assertEquals(listOf(60L, 40L, 10L), writes.map { it.third })
        // 已过空闲截止，继续等待也不再累计
        elapse(60)
        tracker.flush()
        assertEquals(3, writes.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `后台写入挂起期间返回前台仍继续累计`() = runTest {
        val writeGate = CompletableDeferred<Unit>()
        val tracker = newTracker(
            sinkOverride = { bookId, epochDay, delta ->
                writeGate.await()
                writes += Triple(bookId, epochDay, delta)
            }
        )
        tracker.start()
        runCurrent()
        advanceTimeBy(45_000)
        runCurrent()
        val pause = launch {
            tracker.onBackground()
            tracker.flush()
        }
        runCurrent()
        advanceTimeBy(10_000)
        runCurrent()

        tracker.onForeground()
        tracker.onInteraction()
        writeGate.complete(Unit)
        pause.join()
        advanceTimeBy(10_000)
        runCurrent()
        tracker.flush()

        assertEquals(listOf(45L, 10L), writes.map { it.third })
    }

    @Test
    fun `跨午夜心跳按提交时刻当天归属`() = runTest {
        val tracker = newTracker()
        tracker.start()
        elapse(59)
        day = 20687L // 午夜已过
        elapse(1)
        assertEquals(listOf(Triple(7L, 20687L, 60L)), writes)
    }

    @Test
    fun `未 start 时 tick 与 flush 均为 no-op`() = runTest {
        val tracker = newTracker()
        repeat(120) {
            advanceTimeBy(1_000)
            tracker.tick()
        }
        tracker.onBackground()
        tracker.onForeground()
        tracker.onInteraction()
        tracker.flush()
        assertTrue(writes.isEmpty())
    }
}
