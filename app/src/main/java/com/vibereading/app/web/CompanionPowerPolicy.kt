package com.vibereading.app.web

/**
 * Web 伴读服务的电源保活策略（纯逻辑，不依赖 Android API，时钟与定时回调可注入以便单测）。
 *
 * 锁只按活跃状态持有：
 * - 服务启动时短暂获取锁以服务首次访问；空闲（无已鉴权请求且无运行中翻译任务）达到
 *   [idleTimeoutMs] 后自动释放 WakeLock 与 WifiLock，不再全天候常驻；
 * - 任一带 Token 的伴读请求（来自 NanoHTTPD 工作线程）立即刷新空闲计时，若此前已空闲释放则
 *   重新获取锁；翻译任务活跃期间绝不按空闲释放，任务结束后从该时刻重新计算空闲；
 * - [leaseRenewIntervalMs] > 0 时，持锁期间按该间隔调用 [renewLocks] 刷新系统超时租约
 *   （WakeLock 使用带超时的 acquire 作为兜底，避免长期活跃会话被系统超时悄悄释放）。
 *
 * 所有状态迁移都在同一把锁内串行完成，[acquireLocks] / [releaseLocks] / [renewLocks] /
 * [log] 会在持锁期间同步回调；回调只做非重入的锁操作 / 日志，不得再回调本策略。
 */
class CompanionPowerPolicy(
    private val clockMs: () -> Long,
    private val scheduler: TimeoutScheduler,
    private val hasRunningTranslations: () -> Boolean,
    private val acquireLocks: () -> Unit,
    private val releaseLocks: () -> Unit,
    private val renewLocks: () -> Unit = {},
    private val idleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS,
    private val leaseRenewIntervalMs: Long = 0L,
    private val log: (String) -> Unit = {}
) {

    /** 单一定时器抽象：实现负责在重新 [schedule] 或 [cancel] 时撤销旧计时。 */
    interface TimeoutScheduler {
        fun schedule(delayMs: Long, task: () -> Unit)
        fun cancel()
    }

    private val lock = Any()
    private var started = false
    private var destroyed = false
    private var held = false
    private var translationActive = false
    private var importActive = false
    private var lastActivityMs = 0L
    private var lastLeaseRenewMs = 0L
    private var releasedByIdle = false

    /** 当前策略是否持有保活锁（单测与诊断用）。 */
    val isLockHeld: Boolean
        get() = synchronized(lock) { held }

    init {
        require(idleTimeoutMs > 0L) { "idleTimeoutMs 必须大于 0" }
        require(leaseRenewIntervalMs >= 0L) { "leaseRenewIntervalMs 不能为负" }
    }

    /** 服务启动完成：首次持锁并开始计时；若已有翻译任务在跑则直接进入翻译保活。 */
    fun onServiceStarted() {
        synchronized(lock) {
            if (destroyed || started) return
            started = true
            val now = clockMs()
            lastActivityMs = now
            translationActive = hasRunningTranslations()
            importActive = false
            val alreadyHeld = held
            if (!held) {
                held = true
                acquireLocks()
                lastLeaseRenewMs = now
            } else {
                // 服务器开始监听后、onServiceStarted 前已有请求先触发了获取：
                // 以启动时刻作为后续租约起点。
                lastLeaseRenewMs = now
            }
            if (translationActive && alreadyHeld && leaseRenewIntervalMs > 0L) {
                renewLocks()
            }
            scheduleNextLocked(now)
        }
    }

    /**
     * 已鉴权请求到达（可能来自任意线程）：刷新空闲截止时间；若锁已因空闲释放则立即重新获取。
     * 连续请求只续期不重复获取，也不逐请求写日志。
     */
    fun onRequestActivity() {
        synchronized(lock) {
            if (destroyed) return
            val now = clockMs()
            lastActivityMs = now
            if (!held) {
                held = true
                acquireLocks()
                lastLeaseRenewMs = now
                if (releasedByIdle) {
                    releasedByIdle = false
                    log("Web 伴读服务：收到伴读请求，重新获取保活锁")
                }
            }
            if (started) scheduleNextLocked(now)
        }
    }

    /** 翻译任务活跃状态变化：活跃期间保持锁并取消空闲释放；结束后重新开始空闲计时。 */
    fun onTranslationActivity(active: Boolean) {
        synchronized(lock) {
            if (destroyed) return
            val changed = translationActive != active
            translationActive = active
            applyTaskActivity(translationActive || importActive, changed, "翻译任务运行，重新获取保活锁")
        }
    }

    /** 书籍导入活跃状态变化：大文件解析期间同样不按空闲释放锁。 */
    fun onImportActivity(active: Boolean) {
        synchronized(lock) {
            if (destroyed) return
            val changed = importActive != active
            importActive = active
            applyTaskActivity(translationActive || importActive, changed, "导入任务运行，重新获取保活锁")
        }
    }

    private fun applyTaskActivity(active: Boolean, changed: Boolean, acquireLog: String) {
        if (!started) return
        val now = clockMs()
        if (active) {
            if (!held) {
                held = true
                acquireLocks()
                lastLeaseRenewMs = now
                if (releasedByIdle) {
                    releasedByIdle = false
                    log("Web 伴读服务：$acquireLog")
                }
            } else if (changed && leaseRenewIntervalMs > 0L) {
                // 进入任务保活时刷新一次系统租约，确保长任务不依赖上一次空闲期的旧租约。
                renewLocks()
                lastLeaseRenewMs = now
            }
            scheduleNextLocked(now)
        } else {
            if (changed) lastActivityMs = now
            scheduleNextLocked(now)
        }
    }

    /**
     * 定时器到期（由 [TimeoutScheduler] 在主线程回调）。
     * 先判断空闲释放：释放前再同步查一次 [hasRunningTranslations]，与状态流回调竞争时
     * 也不会在翻译刚开始的瞬间错误释放锁；随后处理系统租约续期。
     */
    fun onTimerFired() {
        synchronized(lock) {
            if (destroyed || !started || !held) return
            val now = clockMs()
            if (!translationActive && !importActive && now >= lastActivityMs + idleTimeoutMs) {
                if (hasRunningTranslations()) {
                    translationActive = true
                    if (leaseRenewIntervalMs > 0L) {
                        renewLocks()
                        lastLeaseRenewMs = now
                    }
                } else {
                    releaseIdleLocked()
                    return
                }
            }
            if (leaseRenewIntervalMs > 0L && now - lastLeaseRenewMs >= leaseRenewIntervalMs) {
                renewLocks()
                lastLeaseRenewMs = now
            }
            scheduleNextLocked(now)
        }
    }

    /** 服务销毁：取消定时器并释放锁；之后任何回调都不再重新获取。 */
    fun onDestroyed() {
        synchronized(lock) {
            if (destroyed) return
            destroyed = true
            started = false
            scheduler.cancel()
            translationActive = false
            importActive = false
            if (held) {
                held = false
                releaseLocks()
            }
            releasedByIdle = false
        }
    }

    private fun releaseIdleLocked() {
        held = false
        releasedByIdle = true
        scheduler.cancel()
        releaseLocks()
        log("Web 伴读服务：空闲超时（${idleTimeoutMs}ms），释放保活锁")
    }

    /**
     * 计算下一次需要处理的最早截止时间：空闲释放截止（仅在非翻译态）与系统租约续期截止。
     * 租约截止按累计持有时间推进，不会被高频请求活动重置，避免持续轮询把续期无限推迟。
     */
    private fun scheduleNextLocked(now: Long) {
        if (destroyed || !started || !held) {
            scheduler.cancel()
            return
        }
        val idleDelay = if (!translationActive && !importActive) {
            (lastActivityMs + idleTimeoutMs - now).coerceAtLeast(0L)
        } else {
            null
        }
        val leaseDelay = if (leaseRenewIntervalMs > 0L) {
            (lastLeaseRenewMs + leaseRenewIntervalMs - now).coerceAtLeast(0L)
        } else {
            null
        }
        val nextDelay = when {
            idleDelay == null -> leaseDelay
            leaseDelay == null -> idleDelay
            else -> minOf(idleDelay, leaseDelay)
        }
        if (nextDelay == null) {
            scheduler.cancel()
        } else {
            scheduler.schedule(nextDelay) { onTimerFired() }
        }
    }

    companion object {
        /** 无请求且无翻译任务约 2 分钟后释放保活锁。 */
        const val DEFAULT_IDLE_TIMEOUT_MS = 2 * 60 * 1000L

        /** 系统 WakeLock 超时兜底为 10 分钟，按 4 分钟间隔续租留足余量。 */
        const val DEFAULT_LEASE_RENEW_INTERVAL_MS = 4 * 60 * 1000L
    }
}
