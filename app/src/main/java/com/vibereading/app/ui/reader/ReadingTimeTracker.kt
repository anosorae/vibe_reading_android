package com.vibereading.app.ui.reader

import android.os.SystemClock
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 阅读时长计时器（阅读器内，每本书一个实例，随 ReaderViewModel 存亡）。
 *
 * 口径（grilling 定案，2026-09）：
 * - 阅读器前台即计时；任何触摸交互（翻页/滚动/选词/点按钮/打开面板）重置空闲计时器，
 *   连续 [IDLE_TIMEOUT_SECONDS] 无交互则暂停，直到下一次交互恢复——规则只有一条，无特判；
 * - 心跳式落库：累计满 [HEARTBEAT_SECONDS] 秒即 UPSERT 一次增量，崩溃/强杀最多丢一个心跳；
 * - 只统计 App 内阅读，Web 伴读不计入（伴读端没有可靠的上报通道）；
 * - 跨午夜的心跳按提交时刻的当天归属，无需会话区间表。
 *
 * 唤醒策略（2026-12 性能优化）：不再每秒 delay 空转，而是按时间戳记账、事件驱动：
 * - 只在「下一次心跳边界 / 空闲截止」中较早者安排一次定时结算；
 * - 前后台切换与空闲时取消定时任务（后台/空闲零唤醒），交互恢复时再安排；
 * - [onInteraction] 高频调用只更新上次交互时间戳（活动计时段已在跑时不结算、不重建协程），
 *   实际时长统一在定时结算 / 前后台切换 / flush 时按真实经过时间累加，不丢也不重复计。
 *
 * 全部状态只在主线程触碰（定时器、交互回调、flush 均来自 UI 线程协程）；
 * 落库经 [sink] 异步/挂起进行，UPSERT 只做加法、与顺序无关。
 */
class ReadingTimeTracker(
    private val bookId: Long,
    private val scope: CoroutineScope,
    private val sink: suspend (bookId: Long, epochDay: Long, deltaSeconds: Long) -> Unit,
    private val elapsedRealtimeMs: () -> Long = SystemClock::elapsedRealtime,
    private val currentEpochDay: () -> Long = { LocalDate.now().toEpochDay() }
) {
    companion object {
        /** 空闲暂停阈值（秒）：超过此时长无任何交互则停止计时。 */
        const val IDLE_TIMEOUT_SECONDS = 120L

        /** 心跳周期（秒）：累计满该秒数落库一次。 */
        const val HEARTBEAT_SECONDS = 60L

        private const val MS_PER_SECOND = 1_000L
        private const val IDLE_TIMEOUT_MS = IDLE_TIMEOUT_SECONDS * MS_PER_SECOND
        private const val HEARTBEAT_MS = HEARTBEAT_SECONDS * MS_PER_SECOND
    }

    private var started = false
    private var foreground = true
    private var lastInteractionMs = 0L

    /** 当前活动计时段起点；null = 未启动 / 后台 / 空闲，此时不累计时间也不保留定时唤醒。 */
    private var activeStartMs: Long? = null

    /** 尚未换算为整秒落盘的累计活动毫秒（交互/后台/心跳/flush 之间保留余量，避免少计）。 */
    private var accruedMs = 0L

    private var timerJob: Job? = null

    /** 首屏内容就绪后启动；书籍加载失败则永不启动（不计时）。 */
    fun start() {
        if (started) return
        started = true
        val now = elapsedRealtimeMs()
        // 打开即视为一次交互：开始阅读的头两分钟不空等第一次触摸
        lastInteractionMs = now
        if (foreground) {
            activeStartMs = now
            scheduleNextWake()
        }
    }

    /**
     * 任何触摸/翻页/跳转交互：更新空闲计时截止点。
     * UI 线程高频调用（拖动 MOVE 会连续触发），活动计时段已在运行时只写一次时间戳，
     * 不结算、不取消/重建定时任务；空闲中则从此刻恢复计时并安排下一次唤醒。
     */
    fun onInteraction() {
        if (!started) return
        val now = elapsedRealtimeMs()
        lastInteractionMs = now
        if (foreground && activeStartMs == null) {
            activeStartMs = now
            scheduleNextWake()
        }
    }

    /** ON_START：恢复计时（不把后台时间计入；沿用上次交互的 2 分钟窗口）。 */
    fun onForeground() {
        if (foreground) return
        foreground = true
        if (!started) return
        val now = elapsedRealtimeMs()
        if (activeStartMs == null && now < lastInteractionMs + IDLE_TIMEOUT_MS) {
            activeStartMs = now
            scheduleNextWake()
        }
    }

    /** ON_STOP：同步暂停计时并停掉定时任务；余量由调用方随后 flush，不等待写库再改变前后台状态。 */
    fun onBackground() {
        if (!foreground) return
        if (started) settle(elapsedRealtimeMs())
        foreground = false
        activeStartMs = null
        cancelTimer()
    }

    /** 退出阅读器前：落盘余量（挂起直至写入完成，调用方在返回导航前 await）。 */
    suspend fun flush() {
        if (!started) return
        settle(elapsedRealtimeMs())
        val deltaSeconds = accruedMs / MS_PER_SECOND
        if (deltaSeconds <= 0L) return
        accruedMs -= deltaSeconds * MS_PER_SECOND
        sink(bookId, currentEpochDay(), deltaSeconds)
    }

    /**
     * 单测可手动触发的结算入口（兼容旧测试语义）；生产路径由定时唤醒调用。
     * 结算到当前时刻，满心跳则落库并重新安排下一次唤醒。
     */
    internal fun tick() = onTimerFired()

    private fun onTimerFired() {
        if (!started || !foreground) return
        val now = elapsedRealtimeMs()
        settle(now)
        if (accruedMs >= HEARTBEAT_MS) {
            val deltaSeconds = accruedMs / MS_PER_SECOND
            accruedMs -= deltaSeconds * MS_PER_SECOND
            if (deltaSeconds > 0L) {
                val epochDay = currentEpochDay()
                scope.launch { sink(bookId, epochDay, deltaSeconds) }
            }
        }
        scheduleNextWake()
    }

    /**
     * 把 [activeStartMs] 到当前时刻的活动时间并入 [accruedMs]。
     * 超过空闲截止只计到截止点，避免长延迟唤醒后多计或把无交互时间算进来。
     */
    private fun settle(now: Long) {
        val start = activeStartMs ?: return
        if (!foreground) {
            activeStartMs = null
            return
        }
        val idleDeadline = lastInteractionMs + IDLE_TIMEOUT_MS
        val end = minOf(now, idleDeadline)
        if (end > start) accruedMs += end - start
        // 未到空闲截止则计时段续到此刻；到达/越过截止即进入空闲，等下一次交互再恢复。
        activeStartMs = if (now < idleDeadline) now else null
    }

    /** 按「下一次心跳边界 / 空闲截止」中较早者安排唯一一次唤醒；空闲或后台不保留任务。 */
    private fun scheduleNextWake() {
        cancelTimer()
        if (!started || !foreground) return
        val now = elapsedRealtimeMs()
        val segmentStart = activeStartMs ?: return
        val idleDeadline = lastInteractionMs + IDLE_TIMEOUT_MS
        if (now >= idleDeadline) {
            settle(now)
            activeStartMs = null
            return
        }
        val activeElapsedMs = (now - segmentStart).coerceAtLeast(0L)
        val msUntilHeartbeat = (HEARTBEAT_MS - accruedMs - activeElapsedMs).coerceAtLeast(1L)
        val msUntilIdle = (idleDeadline - now).coerceAtLeast(1L)
        val delayMs = minOf(msUntilHeartbeat, msUntilIdle)
        timerJob = scope.launch {
            delay(delayMs)
            timerJob = null
            onTimerFired()
        }
    }

    private fun cancelTimer() {
        timerJob?.cancel()
        timerJob = null
    }
}
