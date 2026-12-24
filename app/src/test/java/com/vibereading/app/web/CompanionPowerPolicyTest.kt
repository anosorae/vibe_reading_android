package com.vibereading.app.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Web 伴读保活锁策略（[CompanionPowerPolicy]）单测：时钟与定时器全部可控，
 * 覆盖启动获取、活动续期、空闲释放、释放后重新获取、翻译任务保持与销毁清理。
 */
class CompanionPowerPolicyTest {

    private var now = 10_000L
    private var runningTranslations = false
    private val acquired = mutableListOf<Long>()
    private val released = mutableListOf<Long>()
    private val renewed = mutableListOf<Long>()
    private val logs = mutableListOf<String>()

    private var pendingAt: Long? = null
    private var pendingTask: (() -> Unit)? = null
    private var scheduleCount = 0

    private val scheduler = object : CompanionPowerPolicy.TimeoutScheduler {
        override fun schedule(delayMs: Long, task: () -> Unit) {
            scheduleCount++
            pendingAt = now + delayMs
            pendingTask = task
        }

        override fun cancel() {
            pendingAt = null
            pendingTask = null
        }
    }

    private fun policy(
        idleTimeoutMs: Long = 120_000L,
        leaseRenewIntervalMs: Long = 0L
    ) = CompanionPowerPolicy(
        clockMs = { now },
        scheduler = scheduler,
        hasRunningTranslations = { runningTranslations },
        acquireLocks = { acquired += now },
        releaseLocks = { released += now },
        renewLocks = { renewed += now },
        idleTimeoutMs = idleTimeoutMs,
        leaseRenewIntervalMs = leaseRenewIntervalMs,
        log = { logs += it }
    )

    /** 推进时钟并触发途中到期的定时回调（模拟主线程 Handler 的单一定时器行为）。 */
    private fun advanceBy(ms: Long) {
        val target = now + ms
        while (true) {
            val task = pendingTask
            val due = pendingAt
            if (task == null || due == null || due > target) break
            now = due
            pendingTask = null
            pendingAt = null
            task()
        }
        now = target
    }

    @Test
    fun `启动即获取保活锁并按空闲时长安排释放`() {
        val p = policy()

        p.onServiceStarted()

        assertEquals(1, acquired.size)
        assertEquals(0, released.size)
        assertTrue(p.isLockHeld)
        assertEquals(now + 120_000L, pendingAt)
        // 启动获取不额外写日志（已有「Web 伴读服务已启动」日志）
        assertTrue(logs.isEmpty())
    }

    @Test
    fun `活跃请求刷新空闲计时且不重复获取锁也不逐请求打日志`() {
        val p = policy()
        p.onServiceStarted()

        advanceBy(100_000L)
        p.onRequestActivity()
        assertEquals(1, acquired.size)
        assertEquals(now + 120_000L, pendingAt)

        // 原空闲截止（启动后 120s）已过，但请求已续期，不应释放
        advanceBy(100_000L)
        assertEquals(0, released.size)
        assertTrue(p.isLockHeld)

        advanceBy(20_000L)
        assertEquals(1, released.size)
        assertFalse(p.isLockHeld)
        assertEquals(1, logs.size)
        assertTrue(logs.single().contains("释放"))
    }

    @Test
    fun `空闲超时自动释放并取消定时`() {
        val p = policy()
        p.onServiceStarted()

        advanceBy(120_000L)

        assertEquals(1, released.size)
        assertFalse(p.isLockHeld)
        assertNull(pendingTask)
        assertTrue(logs.single().contains("空闲超时"))

        // 已释放后即使有迟到定时回调也不会重复释放
        p.onTimerFired()
        assertEquals(1, released.size)
    }

    @Test
    fun `默认空闲超时为两分钟`() {
        assertEquals(120_000L, CompanionPowerPolicy.DEFAULT_IDLE_TIMEOUT_MS)
    }

    @Test
    fun `空闲释放后新请求立即重新获取并重置空闲计时`() {
        val p = policy()
        p.onServiceStarted()
        advanceBy(120_000L)
        assertEquals(1, released.size)

        p.onRequestActivity()

        assertEquals(2, acquired.size)
        assertTrue(p.isLockHeld)
        assertEquals(now + 120_000L, pendingAt)
        assertTrue(logs.last().contains("重新获取"))

        // 重复请求不会重复 acquire / 打日志
        val logCount = logs.size
        p.onRequestActivity()
        assertEquals(2, acquired.size)
        assertEquals(logCount, logs.size)

        advanceBy(120_000L)
        assertEquals(2, released.size)
    }

    @Test
    fun `翻译任务活跃期间空闲到期也不释放且结束后重新计时`() {
        val p = policy(idleTimeoutMs = 1_000L)
        p.onServiceStarted()

        p.onTranslationActivity(true)
        advanceBy(10_000L)
        assertEquals(0, released.size)
        assertTrue(p.isLockHeld)

        p.onTranslationActivity(false)
        advanceBy(999L)
        assertEquals(0, released.size)
        advanceBy(1L)
        assertEquals(1, released.size)
        assertFalse(p.isLockHeld)
    }

    @Test
    fun `空闲到期时协调器仍有运行中任务即使未收到状态回调也不释放`() {
        val p = policy(idleTimeoutMs = 1_000L)
        p.onServiceStarted()

        // 模拟任务刚开始、状态流回调尚未到达主线程的竞态窗口
        runningTranslations = true
        advanceBy(1_000L)
        assertEquals(0, released.size)
        assertTrue(p.isLockHeld)

        // 进入翻译保活路径后不再按旧空闲计时释放
        advanceBy(5_000L)
        assertEquals(0, released.size)

        runningTranslations = false
        p.onTranslationActivity(false)
        advanceBy(1_000L)
        assertEquals(1, released.size)
    }

    @Test
    fun `持续活跃请求期间按固定租约间隔续期且不重置租约起点`() {
        val p = policy(idleTimeoutMs = 120_000L, leaseRenewIntervalMs = 60_000L)
        p.onServiceStarted()

        // 每 30 秒一次请求：空闲不会触发，但租约仍按首次获取时间每 60 秒续期一次
        advanceBy(30_000L)
        p.onRequestActivity()
        assertEquals(0, renewed.size)

        advanceBy(30_000L)
        p.onRequestActivity()
        assertEquals(1, renewed.size)

        advanceBy(30_000L)
        p.onRequestActivity()
        advanceBy(30_000L)
        p.onRequestActivity()

        assertEquals(2, renewed.size)
        assertEquals(1, acquired.size)
        assertEquals(0, released.size)
        assertTrue(scheduleCount > 0)
    }

    @Test
    fun `翻译运行中即使没有网页请求也会定期续租`() {
        val p = policy(idleTimeoutMs = 1_000L, leaseRenewIntervalMs = 5_000L)
        p.onServiceStarted()

        p.onTranslationActivity(true)
        val afterEnter = renewed.size
        advanceBy(10_000L)

        // 10 秒内经过 5s、10s 两个租约点（进入翻译时已刷新一次）
        assertEquals(afterEnter + 2, renewed.size)
        assertEquals(0, released.size)
        assertEquals(1, acquired.size)
    }

    @Test
    fun `服务销毁释放锁并取消定时且忽略后续回调`() {
        val p = policy()
        p.onServiceStarted()

        p.onDestroyed()

        assertEquals(1, released.size)
        assertFalse(p.isLockHeld)
        assertNull(pendingTask)

        p.onRequestActivity()
        p.onTranslationActivity(true)
        p.onTimerFired()
        assertEquals(1, acquired.size)
        assertEquals(1, released.size)

        // 重复销毁不重复 release
        p.onDestroyed()
        assertEquals(1, released.size)
    }

    @Test
    fun `翻译任务活跃时锁已释放则会立即重新获取`() {
        val p = policy(idleTimeoutMs = 1_000L)
        p.onServiceStarted()
        advanceBy(1_000L)
        assertEquals(1, released.size)

        runningTranslations = true
        p.onTranslationActivity(true)

        assertEquals(2, acquired.size)
        assertTrue(p.isLockHeld)
        assertTrue(logs.last().contains("重新获取"))

        advanceBy(5_000L)
        assertEquals(1, released.size)
    }

    @Test
    fun `导入任务活跃期间不按空闲释放，结束后重新开始空闲计时`() {
        val p = policy(idleTimeoutMs = 1_000L)
        p.onServiceStarted()
        p.onImportActivity(true)

        advanceBy(5_000L)
        assertTrue(p.isLockHeld)
        assertEquals(0, released.size)

        p.onImportActivity(false)
        advanceBy(999L)
        assertTrue(p.isLockHeld)
        advanceBy(1L)
        assertEquals(1, released.size)
    }
}
