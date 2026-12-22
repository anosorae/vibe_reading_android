package com.vibereading.app.log

import android.content.Context
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** 进程级应用上下文与后台执行器，供日志各组件共享，避免每个文件各自持有 Context。 */
internal object LogContext {
    @Volatile
    private var app: Context? = null

    fun init(context: Context) {
        if (app == null) app = context.applicationContext
    }

    fun get(): Context =
        app ?: error("LogContext 未初始化，请在 Application.onCreate 中调用")
}

/** 日志队列上限：异常日志风暴时丢弃最旧的待写记录，避免无界堆积持续耗电/吃内存。 */
private const val LOG_QUEUE_CAPACITY = 1024

/**
 * 单线程后台执行器：文件日志写入与过期文件清理，调用线程不阻塞在 I/O。
 * 有界队列 + 丢最旧策略，防止高频日志把任务与 LogRecord 无限堆积。
 */
internal val logExecutor: ExecutorService = ThreadPoolExecutor(
    1,
    1,
    0L,
    TimeUnit.MILLISECONDS,
    LinkedBlockingQueue<Runnable>(LOG_QUEUE_CAPACITY),
    ThreadFactory { r -> Thread(r, "vibe-log").apply { isDaemon = true } },
    ThreadPoolExecutor.DiscardOldestPolicy()
)
