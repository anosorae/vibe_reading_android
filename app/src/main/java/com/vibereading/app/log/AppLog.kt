package com.vibereading.app.log

import android.widget.Toast

/** 一条运行日志；[id] 进程内单调递增，作为日志列表的稳定唯一 key。 */
data class LogEntry(
    val id: Long,
    val time: Long,
    val message: String,
    val throwable: Throwable?
)

/**
 * 内存运行日志：最新在前、上限 100 条的环形缓冲。
 *
 * 每条记录同步镜像到 [LogUtils] 文件日志；[putNotSave] 跳过文件写入，
 * 供 [LogUtils] 自身出错时调用以避免递归。崩溃捕获见 [CrashHandler]。
 *
 * 参照 legado `AppLog` 设计，去掉 splitties 与 recordLog 开关，默认全量记录。
 */
object AppLog {

    private const val MAX_SIZE = 100

    private val logLock = Any()
    private val mLogs = arrayListOf<LogEntry>()
    private var nextId = 0L

    /** 只读快照，newest-first。与写入共用锁，避免并发写入时取到不一致快照。 */
    val logs: List<LogEntry> get() = synchronized(logLock) { mLogs.toList() }

    fun init(context: android.content.Context) {
        LogContext.init(context)
    }

    fun put(message: String?, throwable: Throwable? = null, toast: Boolean = false) =
        record(message, throwable, toast, persist = true)

    /** 不写入文件日志，仅记录到内存，避免 [LogUtils] 出错时递归。 */
    fun putNotSave(message: String?, throwable: Throwable? = null, toast: Boolean = false) =
        record(message, throwable, toast, persist = false)

    private fun record(message: String?, throwable: Throwable?, toast: Boolean, persist: Boolean) {
        message ?: return
        if (toast) toastOnUi(message)
        // 锁只包住内存环形缓冲写入，不把文件日志编码/入队放在锁内，避免多线程日志互相阻塞。
        synchronized(logLock) {
            if (mLogs.size >= MAX_SIZE) mLogs.removeLastOrNull()
            mLogs.add(0, LogEntry(nextId++, System.currentTimeMillis(), message, throwable))
        }
        if (persist) {
            LogUtils.d(
                "AppLog",
                if (throwable == null) message else "$message\n${throwable.stackTraceToString()}"
            )
        }
        if (com.vibereading.app.BuildConfig.DEBUG) {
            val caller = Thread.currentThread().stackTrace.elementAtOrNull(3)?.className ?: "AppLog"
            android.util.Log.e(caller, message, throwable)
        }
    }

    fun clear() {
        synchronized(logLock) { mLogs.clear() }
    }

    private fun toastOnUi(message: String) {
        runCatching { Toast.makeText(LogContext.get(), message, Toast.LENGTH_LONG).show() }
            .onFailure { AppLog.putNotSave("显示日志提示失败", it) }
    }
}
