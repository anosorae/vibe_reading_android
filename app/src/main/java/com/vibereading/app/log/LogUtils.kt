package com.vibereading.app.log

import android.content.Context
import android.os.Build
import android.webkit.WebSettings
import com.vibereading.app.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.logging.FileHandler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger

/**
 * 文件日志：基于 `java.util.logging`，单文件 [AsyncFileHandler] 异步写入。
 *
 * 落盘位置 `<externalCacheDir>/logs/appLog-<timestamp>.txt`，每次进程启动一个新文件；
 * 初始化时后台清理 7 天前的旧日志和 `.lck` 锁文件。供 [AppLog] 镜像写入。
 * 参照 legado `LogUtils`，去掉 recordLog 开关，默认全量写入。
 */
@Suppress("unused")
object LogUtils {

    const val TIME_PATTERN = "yy-MM-dd HH:mm:ss.SSS"
    val logTimeFormat: SimpleDateFormat by lazy { SimpleDateFormat(TIME_PATTERN) }

    private const val LOG_FOLDER = "logs"
    private const val EXPIRE_DAYS = 7L

    val logger: Logger by lazy { Logger.getLogger("VibeReading") }

    private var fileHandler: FileHandler? = null

    /** 文件日志在单线程后台执行器上逐条格式化，按线程复用解析器避免每条日志都新建 SimpleDateFormat。 */
    private val logDateFormats = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat(TIME_PATTERN)
    }

    fun init(context: Context) {
        fileHandler = createFileHandler(context)?.also {
            logger.addHandler(it)
            // 只由异步文件 handler 落盘；关闭向根 logger（同步 ConsoleHandler/slog）的传播，
            // 避免每条日志在调用线程再输出一遍、占用主线程/IO 线程与锁。
            logger.useParentHandlers = false
        }
    }

    @JvmStatic
    fun d(tag: String, msg: String) {
        logger.log(Level.INFO, "$tag $msg")
    }

    /** 惰性求值，文件日志未启用时跳过字符串拼接开销。 */
    inline fun d(tag: String, lazyMsg: () -> String) {
        if (logger.isLoggable(Level.INFO)) {
            logger.log(Level.INFO, "$tag ${lazyMsg()}")
        }
    }

    @JvmStatic
    fun e(tag: String, msg: String) {
        logger.log(Level.WARNING, "$tag $msg")
    }

    private fun createFileHandler(context: Context): FileHandler? {
        return try {
            val root = context.externalCacheDir ?: return null
            val logFolder = File(root, LOG_FOLDER).apply { mkdirs() }
            logExecutor.execute { cleanupExpired(logFolder) }
            val date = getCurrentDateStr(TIME_PATTERN).replace(" ", "_").replace(":", "-")
            val logPath = File(logFolder, "appLog-$date.txt").absolutePath
            AsyncFileHandler(logPath).apply {
                formatter = object : java.util.logging.Formatter() {
                    override fun format(record: LogRecord): String =
                        getCurrentDateStr(TIME_PATTERN) + ": " + record.message + "\n"
                }
                level = Level.INFO
            }
        } catch (e: Exception) {
            AppLog.putNotSave("创建 fileHandler 出错\n${e}", e)
            null
        }
    }

    private fun cleanupExpired(logFolder: File) {
        val expiredTime = System.currentTimeMillis() - EXPIRE_DAYS * 24 * 60 * 60 * 1000L
        logFolder.listFiles()?.forEach {
            if (it.lastModified() < expiredTime || it.name.endsWith(".lck")) it.delete()
        }
    }

    /** 写入设备/应用信息，作为每次启动的首条日志，便于排查环境相关 bug。 */
    fun logDeviceInfo() {
        // 整段拼装放到日志后台线程：读取 WebView 默认 UA 会同步加载 WebView
        // provider（冷启动可达秒级），在 Application.onCreate 主线程做这件事会
        // 拉长进程绑定阶段，放大 TopResumedActivityChangeItem 抢在
        // LaunchActivityItem 之前执行的竞态窗口（曾实测冷启动闪退：
        // Activity client record must not be null）。
        logExecutor.execute {
            d("DeviceInfo") { deviceInfoText(LogContext.get(), includeUserAgent = true) }
        }
    }

    /**
     * 设备/应用信息文本，启动日志与崩溃日志共用同一份字段（此前两处各写一遍，字段会漂移）。
     *
     * [includeUserAgent] 仅启动路径传 true：读取默认 UA 会触发 WebView provider 加载，
     * 在崩溃处理线程上做这件事有死锁风险，故崩溃路径跳过该字段。
     */
    fun deviceInfoText(context: Context, includeUserAgent: Boolean): String = buildString {
        try {
            append("MANUFACTURER=").append(Build.MANUFACTURER).append("\n")
            append("BRAND=").append(Build.BRAND).append("\n")
            append("MODEL=").append(Build.MODEL).append("\n")
            append("SDK_INT=").append(Build.VERSION.SDK_INT).append("\n")
            append("RELEASE=").append(Build.VERSION.RELEASE).append("\n")
            if (includeUserAgent) {
                val userAgent = try {
                    WebSettings.getDefaultUserAgent(context)
                } catch (e: Throwable) {
                    // log-check: ignore UA 故障写入返回的设备信息，由启动日志落盘；不得在日志生成器内递归记日志
                    e.toString()
                }
                append("WebViewUserAgent=").append(userAgent).append("\n")
            }
            append("packageName=").append(context.packageName).append("\n")
            append("heapSize=").append(Runtime.getRuntime().maxMemory()).append("\n")
            append("versionName=").append(BuildConfig.VERSION_NAME).append("\n")
            append("versionCode=").append(BuildConfig.VERSION_CODE).append("\n")
        } catch (e: Throwable) {
            // log-check: ignore 设备信息故障随返回文本进入启动或崩溃日志，避免递归调用日志设施
            append("DeviceInfoError=").append(e).append("\n")
        }
    }

    @Synchronized
    fun getCurrentDateStr(pattern: String): String =
        if (pattern == TIME_PATTERN) {
            logDateFormats.get()!!.format(Date())
        } else {
            SimpleDateFormat(pattern).format(Date())
        }
}
