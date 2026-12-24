package com.vibereading.app.web

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.vibereading.app.MainActivity
import com.vibereading.app.VibeReadingApp
import com.vibereading.app.data.repository.BookRepository
import com.vibereading.app.data.repository.ChapterRepository
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.data.repository.SettingsRepository
import com.vibereading.app.domain.importer.BookImportUseCase
import com.vibereading.app.log.AppLog
import com.vibereading.app.log.TranslationForegroundService
import com.vibereading.app.log.createQuietNotificationChannel
import com.vibereading.app.log.startForegroundDataSync
import com.vibereading.app.log.startForegroundServiceLogged
import com.vibereading.app.ui.reader.TranslationCoordinatorProvider
import com.vibereading.app.ui.reader.TranslationPhase
import java.net.InetAddress
import java.net.NetworkInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Web 伴读前台服务（ADR-005）：托管内嵌 HTTP 服务器，让同一 WiFi 下的电脑浏览器
 * 阅读手机库中的书籍。参照 legado `WebService` 与本项目 `TranslationForegroundService`
 * 的 dataSync 前台服务模式：通知栏展示含 Token 的服务地址，让 App 退后台/息屏后服务存活。
 * 保活锁不再无超时常驻：由 [CompanionPowerPolicy] 按「伴读请求活跃 / 翻译任务活跃」驱动，
 * 空闲约 2 分钟无访问且无运行中翻译任务时释放 WakeLock/WifiLock，新请求到达立即恢复。
 *
 * Token 持久化在 DataStore（`web_companion_token`）：首次开启生成后跨服务/进程重启
 * 保持不变，直到用户手动「重新生成 Token」；运行中轮换由服务热更新，不重启服务器。
 */
class WebCompanionService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var server: CompanionServer? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile
    private var powerPolicy: CompanionPowerPolicy? = null
    private var translationObserverJob: Job? = null

    /** 服务自身协程作用域：观察持久化 Token 变化并热更新，onDestroy 统一取消。 */
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 系统时长上限已处理过：两个 onTimeout 重载只会执行一次收尾。 */
    private var timeoutHandled = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 通知栏「停止服务」：像 legado 一样可以直接从常驻通知关掉伴读
        if (intent?.action == ACTION_STOP) {
            AppLog.put("Web 伴读服务：从通知栏停止")
            stopSelf()
            return START_NOT_STICKY
        }
        // Token 由 start() 经 Intent 传入（设置页在 start() 返回后即可展示地址）；
        // START_STICKY 进程重启（intent=null）时内存值已丢，同步读一次持久化偏好：
        // 文件很小，且不能为了异步读取错过 startForeground 的时限。
        val token = intent?.getStringExtra(EXTRA_TOKEN)
            ?: currentToken
            ?: runBlocking { SettingsRepository(applicationContext).companion.ensureToken() }
        currentToken = token
        // START_STICKY 系统重启（intent=null）也会走到这里，保持 isRunning 与真实状态一致
        isRunning = true
        TranslationCoordinatorProvider.notifyCompanionServiceStateChanged()
        // 先建策略再启动服务器：startServer 内挂上的请求回调可能在服务器开始监听后立即触发
        val policy = ensurePowerPolicy()
        val started = startServer(token)
        startForegroundCompat(started)
        if (started) {
            policy.onServiceStarted()
            registerNetworkCallback()
            publishUrl()
            observeTokenChanges(token)
            observeTranslationActivity()
        } else {
            // 端口被占等情况：服务无法提供功能，自行结束避免留下空前台通知
            stopSelf()
        }
        return START_STICKY
    }

    /**
     * Android 15 起 `dataSync` 类前台服务有「每 24 小时累计约 6 小时」的运行上限，
     * 额度用尽时系统回调这里。必须在回调内停掉服务，否则系统会抛异常（进程崩溃）；
     * 同时留一条可划掉的说明通知——服务停了网页就打不开，用户需要知道原因和怎么恢复。
     *
     * 两个重载都覆盖：系统在不同版本调用的重载不同，用标志位保证只处理一次。
     */
    override fun onTimeout(startId: Int) {
        handleForegroundTimeout()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        handleForegroundTimeout()
    }

    private fun handleForegroundTimeout() {
        if (timeoutHandled) return
        timeoutHandled = true
        AppLog.put("Web 伴读服务：达到系统前台服务运行时长上限，已自动停止")
        notifyTimedOut()
        stopSelf()
    }

    /** 与前台通知用不同 id：前台通知会被 stopForeground 一起清掉，这条要留下来。 */
    private fun notifyTimedOut() {
        val full = "系统限制了这类后台服务的运行时长（Android 对数据同步类前台服务约 6 小时/天），" +
            "伴读服务已自动停止，网页暂时打不开。要继续使用，请在手机 App「设置 → Web 伴读服务」里重新开启。"
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("Web 伴读已停止")
            .setContentText(full)
            .setStyle(NotificationCompat.BigTextStyle().bigText(full))
            .setContentIntent(mainActivityPendingIntent())
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(TIMEOUT_NOTIFICATION_ID, notification)
        }.onFailure { AppLog.put("伴读停止说明通知发送失败", it) }
    }

    private fun startServer(token: String): Boolean {
        if (server != null) return true
        val app = applicationContext as VibeReadingApp
        val settings = SettingsRepository(app)
        val bookRepo = BookRepository(app.database.bookDao())
        val chapterRepo = ChapterRepository(app.database.chapterDao())
        val api = CompanionApi(
            bookRepo = bookRepo,
            chapterRepo = chapterRepo,
            llmProfileRepo = LlmProfileRepository(app.database.llmProfileDao(), app.database.llmCredentialDao(), app.database.llmModelDao()),
            coordinatorProvider = { TranslationCoordinatorProvider.get(app) },
            settingsRepo = settings,
            bookImport = BookImportUseCase(bookRepo, chapterRepo)
        )
        return try {
            val s = CompanionServer(DEFAULT_PORT, token, api, assets)
            // 每个通过 Token 校验的请求入口都会调用：刷新空闲计时并在空闲释放后重新获取锁。
            s.onRequestActivity = { powerPolicy?.onRequestActivity() }
            s.onImportActivity = { powerPolicy?.onImportActivity(it) }
            s.start(SERVER_START_TIMEOUT_MS)
            server = s
            currentToken = token
            AppLog.put("Web 伴读服务已启动，端口 $DEFAULT_PORT")
            true
        } catch (e: Exception) {
            AppLog.put("Web 伴读服务启动失败", e)
            false
        }
    }

    private fun startForegroundCompat(running: Boolean) {
        val ok = startForegroundDataSync(NOTIFICATION_ID, buildNotification(running), "伴读前台通知创建失败")
        if (!ok) stopSelf()
    }

    /**
     * 通知栏点按回 App 的唯一入口 Intent。
     *
     * 不能只带 `NEW_TASK`：App 已在任务栈中时（下拉通知栏时 App 仍算前台任务），
     * 系统会在同一任务里再压一个 `MainActivity` 实例。用户按返回键只关掉这层
     * 重复实例，露出下面那个同样的页面，表现为「有返回动画但还是当前页」。
     * `CLEAR_TOP | SINGLE_TOP` 让启动复用栈中已有实例（走 `onNewIntent`），
     * 返回键恢复为真正退出到桌面。
     */
    private fun mainActivityPendingIntent(): PendingIntent =
        PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            ),
            PendingIntent.FLAG_IMMUTABLE
        )

    private fun buildNotification(running: Boolean): Notification {
        val text = if (running) {
            currentUrl() ?: "http://<本机IP>:$DEFAULT_PORT"
        } else {
            "启动失败，请查看日志"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Web 伴读服务")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            // 点通知回 App（设置页里能复制地址、关服务）
            .setContentIntent(mainActivityPendingIntent())
            .addAction(
                NotificationCompat.Action(
                    android.R.drawable.ic_menu_close_clear_cancel, "停止服务",
                    PendingIntent.getService(
                        this, 0,
                        Intent(this, WebCompanionService::class.java).setAction(ACTION_STOP),
                        PendingIntent.FLAG_IMMUTABLE
                    )
                )
            )
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    /**
     * legado 式网络切换跟随：不轮询，注册默认网络回调，WiFi/数据网络切换后
     * 本机 IP 变化时刷新内存地址并更新通知栏。回调默认在主线程执行，
     * 网卡枚举开销极小且仅在网络事件时触发。
     */
    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = refreshAddress()
            override fun onLost(network: Network) = refreshAddress()
        }
        runCatching { cm.registerDefaultNetworkCallback(callback) }
            .onSuccess { networkCallback = callback }
            .onFailure { AppLog.put("伴读服务注册网络回调失败", it) }
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        networkCallback = null
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching { cm.unregisterNetworkCallback(callback) }
            .onFailure { AppLog.put("伴读服务注销网络回调失败", it) }
    }

    /** 地址变化时更新共享 StateFlow 与通知栏；不变则不动通知（setOnlyAlertOnce 已兜底）。 */
    private fun refreshAddress() {
        val newUrl = currentUrl()
        if (newUrl == urlFlow.value) return
        _urlFlow.value = newUrl
        if (newUrl != null) postNotification()
    }

    /** 刷新常驻通知（地址/IP 或 Token 变化后调用）；服务未在前台时由调用方保证不调用。 */
    private fun postNotification() {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, buildNotification(running = true))
        }.onFailure { AppLog.put("伴读通知刷新失败", it) }
    }

    /**
     * 跟随持久化 Token：设置页「重新生成 Token」先落 DataStore，运行中的服务在这里
     * 热切换到新值——旧地址与浏览器 Cookie 立即失效，无需重启服务器。
     *
     * 用 [initialToken] 而非 DataStore 首帧值做基线，覆盖「服务启动与手动轮换几乎同时」
     * 的窗口：若首帧已与新值不同，会照常应用。
     */
    private fun observeTokenChanges(initialToken: String) {
        serviceScope.launch {
            var applied = initialToken
            SettingsRepository(applicationContext).companion.token
                .filterNotNull()
                .distinctUntilChanged()
                .collect { token ->
                    if (token == applied) return@collect
                    applied = token
                    currentToken = token
                    server?.updateToken(token)
                    publishUrl()
                    postNotification()
                    AppLog.put("Web 伴读服务：Token 已重新生成")
                }
        }
    }

    /** 把当前地址发布到共享 StateFlow（服务启动后调用一次；此后由网络回调驱动）。 */
    private fun publishUrl() {
        _urlFlow.value = currentUrl()
    }

    /** 创建保活策略：时钟用单调 elapsedRealtime，定时器挂在主线程 Looper；服务存续期内复用同一实例。 */
    private fun ensurePowerPolicy(): CompanionPowerPolicy {
        powerPolicy?.let { return it }
        val policy = CompanionPowerPolicy(
            clockMs = { SystemClock.elapsedRealtime() },
            scheduler = MainHandlerTimeoutScheduler(Looper.getMainLooper()),
            hasRunningTranslations = {
                TranslationCoordinatorProvider.get(applicationContext).runningKeys().isNotEmpty()
            },
            acquireLocks = {
                acquireWakeLock()
                acquireWifiLock()
            },
            releaseLocks = {
                releaseWakeLock()
                releaseWifiLock()
            },
            renewLocks = {
                renewWakeLock()
                acquireWifiLock()
            },
            idleTimeoutMs = CompanionPowerPolicy.DEFAULT_IDLE_TIMEOUT_MS,
            leaseRenewIntervalMs = CompanionPowerPolicy.DEFAULT_LEASE_RENEW_INTERVAL_MS,
            log = { AppLog.put(it) }
        )
        powerPolicy = policy
        return policy
    }

    /**
     * 观察共享翻译协调器：有任意章节任务在运行（准备/等待首 token/思考/流式）时保持锁，
     * 全部结束后重新开始空闲计时。`states` 保留 FAILED 条目用于 App 展示失败原因，
     * 不能把非空状态表直接当作「仍在运行」，这里按活跃相位筛选。
     */
    private fun observeTranslationActivity() {
        if (translationObserverJob != null) return
        val coordinator = TranslationCoordinatorProvider.get(applicationContext)
        translationObserverJob = serviceScope.launch {
            coordinator.states
                .map { states -> states.values.any { it.phase in ACTIVE_TRANSLATION_PHASES } }
                .distinctUntilChanged()
                .collect { active -> powerPolicy?.onTranslationActivity(active) }
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vibereading:companion").apply {
            setReferenceCounted(false)
            // 带超时租赁而非无超时 acquire：超时作为系统兜底自动释放防泄漏；
            // 策略在持锁期间按续租间隔调用 renewWakeLock() 刷新，活跃会话不会到期失锁。
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
    }

    /** 刷新 WakeLock 租约：先释放再以同一超时重新获取（锁仅在策略仍判定持有时调用）。 */
    private fun renewWakeLock() {
        val existing = wakeLock
        if (existing == null) {
            acquireWakeLock()
            return
        }
        if (existing.isHeld) existing.release()
        existing.acquire(WAKE_LOCK_TIMEOUT_MS)
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    /**
     * WiFi 锁防止锁屏后系统按「WiFi 休眠策略」关闭 WiFi；伴读场景手机息屏后 PC 仍需访问。
     *
     * 选用 [WifiManager.WIFI_MODE_FULL] 而非高功耗/低延迟模式：
     * - `WIFI_MODE_FULL_HIGH_PERF` 面向低延迟音视频/游戏保活，满性能射频常驻功耗明显更高，
     *   网页伴读是秒级轮询与章节按需加载，不需要此档位；
     * - `WIFI_MODE_FULL_LOW_LATENCY` 仅 API 29+ 且主要面向亮屏低延迟交互，不能作为
     *   minSdk 26 以上的统一息屏保活依据；
     * - `WIFI_MODE_FULL` 自 API 1 可用，持锁期间保持 WiFi 关联不被休眠策略断开，足以让
     *   息屏后的电脑请求正常到达（首个请求延迟略高可接受），且锁只在活跃状态期间存在，
     *   空闲 2 分钟后由策略释放，不再全天候耗电。
     */
    private fun acquireWifiLock() {
        if (wifiLock?.isHeld == true) return
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL, "vibereading:companion").apply {
            setReferenceCounted(false)
            // WifiLock 没有带超时的 acquire 重载；锁的生命周期由 CompanionPowerPolicy
            // 的空闲释放与销毁清理统一约束，不会无超时常驻。
            acquire()
        }
    }

    private fun releaseWifiLock() {
        wifiLock?.takeIf { it.isHeld }?.release()
        wifiLock = null
    }

    override fun onDestroy() {
        serviceScope.cancel()
        translationObserverJob = null
        server?.let { it.onRequestActivity = null }
        runCatching { server?.stop() }.onFailure { AppLog.put("伴读服务器停止异常", it) }
        server = null
        unregisterNetworkCallback()
        currentToken = null
        isRunning = false
        TranslationCoordinatorProvider.notifyCompanionServiceStateChanged()
        _urlFlow.value = null
        // 先让策略统一取消定时器并释放锁；随后再兜底清一次字段，覆盖策略未创建/异常路径。
        powerPolicy?.onDestroyed()
        powerPolicy = null
        releaseWakeLock()
        releaseWifiLock()
        AppLog.put("Web 伴读服务已停止")
        super.onDestroy()
    }

    companion object {
        const val DEFAULT_PORT = 9700
        private const val CHANNEL_ID = "web_companion"
        private const val NOTIFICATION_ID = 1002

        /** 系统时长上限导致停止时的说明通知（与前台通知分开，前者会被清掉）。 */
        private const val TIMEOUT_NOTIFICATION_ID = 1003
        private const val SERVER_START_TIMEOUT_MS = 5000
        private const val EXTRA_TOKEN = "extra_token"

        /** WakeLock 带超时兜底（系统租约）；策略持锁期间按续租间隔刷新，防止活跃期间被系统释放。 */
        private const val WAKE_LOCK_TIMEOUT_MS = 10 * 60 * 1000L

        /** 协调器 states 中仍代表网络任务在跑（占用保活锁）的相位。 */
        private val ACTIVE_TRANSLATION_PHASES = setOf(
            TranslationPhase.PREPARING,
            TranslationPhase.WAITING_FIRST_TOKEN,
            TranslationPhase.THINKING,
            TranslationPhase.STREAMING
        )

        /** 通知栏「停止服务」动作。 */
        private const val ACTION_STOP = "com.vibereading.app.web.action.STOP"

        @Volatile
        var isRunning: Boolean = false
            private set

        /** 当前服务 Token（进程内存态；持久值在 `CompanionPrefsStore.token`，服务停止不清除）。 */
        @Volatile
        var currentToken: String? = null
            private set

        /**
         * 含 Token 的服务地址共享流；null = 服务未运行或尚未拿到局域网地址。
         * 由服务自身在网络切换时刷新（legado 式事件驱动），订阅方无需轮询。
         */
        private val _urlFlow = MutableStateFlow<String?>(null)
        val urlFlow: StateFlow<String?> = _urlFlow.asStateFlow()

        /** 含 Token 的服务地址；多网卡（如热点+WiFi）取首个站点本地地址。 */
        fun currentUrl(): String? {
            val token = currentToken ?: return null
            val ip = localIpAddresses().firstOrNull() ?: return null
            return "http://$ip:$DEFAULT_PORT/?token=$token"
        }

        /** 开启伴读服务（幂等；已运行时不重复启动，Token 保持不变）。 */
        suspend fun start(context: Context) {
            if (isRunning) return
            val appContext = context.applicationContext
            // 先定 Token 再拉起服务：调用方（设置页）在 start() 返回后即可展示完整地址。
            // 首次开启生成并持久化；之后跨服务/进程重启复用同一个值。
            val token = SettingsRepository(appContext).companion.ensureToken()
            isRunning = true
            TranslationCoordinatorProvider.notifyCompanionServiceStateChanged()
            currentToken = token
            _urlFlow.value = currentUrl()
            val intent = Intent(appContext, WebCompanionService::class.java).putExtra(EXTRA_TOKEN, token)
            if (!startForegroundServiceLogged(appContext, intent, "伴读服务 startForegroundService 失败")) {
                isRunning = false
                TranslationCoordinatorProvider.notifyCompanionServiceStateChanged()
                currentToken = null
                _urlFlow.value = null
            }
        }

        /** 停止伴读服务（幂等）。 */
        fun stop(context: Context) {
            isRunning = false
            TranslationCoordinatorProvider.notifyCompanionServiceStateChanged()
            _urlFlow.value = null
            runCatching { context.stopService(Intent(context, WebCompanionService::class.java)) }
                .onFailure { AppLog.put("伴读服务 stopService 失败", it) }
        }

        /** 注册通知渠道，在 Application.onCreate 调用一次。 */
        fun createNotificationChannel(context: Context) =
            createQuietNotificationChannel(context, CHANNEL_ID, "Web 伴读服务")

        /**
         * 请求系统「忽略电池优化」（ADR-005 局域网网页阅读）：手机锁屏并静置后 Android 进入
         * Doze，Doze 会忽略前后台服务持有的 wake lock 并冻结进程网络，导致内嵌服务器无法
         * 响应来自电脑的章节请求（表现为「锁屏后切换章节卡住」）。参照 legado `BaseService`
         * 在开启伴读服务时请求电池优化豁免。已在豁免名单内则静默跳过；请仅在设置页用户
         * 主动开启伴读时调用（前台场景），避免 App 后台自启时弹系统对话框。
         */
        fun requestBatteryOptimizationExemption(context: Context) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (pm.isIgnoringBatteryOptimizations(context.packageName)) return
            try {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            } catch (e: Exception) {
                AppLog.put("请求忽略电池优化失败", e)
            }
        }

        /**
         * 枚举网卡上的站点本地 IPv4 地址（对齐 legado NetworkUtils 的做法）。
         * WiFi（wlan / swlan 前缀）网卡的地址排最前：WiFi+蜂窝同时在线时系统枚举顺序
         * 不保证 wlan0 在 rmnet 之前，而蜂窝运营商内网地址（10.x 段）同样是
         * site-local，直接取首个会展示无法局域网访问的蜂窝 IP。
         */
        fun localIpAddresses(): List<String> = runCatching {
            val result = mutableListOf<Pair<String, String>>()
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching emptyList<String>()
            while (interfaces.hasMoreElements()) {
                val ni = interfaces.nextElement()
                val addrs = ni.inetAddresses ?: continue
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is InetAddress && addr.hostAddress?.contains(':') == false &&
                        addr.isSiteLocalAddress
                    ) {
                        result.add(ni.name to addr.hostAddress!!)
                    }
                }
            }
            result.sortedBy { wifiInterfacePriority(it.first) }.map { it.second }
        }.onFailure { e -> AppLog.put("枚举局域网地址失败", e) }.getOrDefault(emptyList())

        /** 接口优先级：WiFi（wlan*，含部分机型热点 swlan*）为 0，其余（蜂窝 rmnet、VPN 等）为 1。 */
        internal fun wifiInterfacePriority(name: String): Int =
            if (name.startsWith("wlan") || name.startsWith("swlan")) 0 else 1
    }
}

/** 主线程单一定时器：供 [CompanionPowerPolicy] 使用，重新安排/取消时移除上一次回调。 */
private class MainHandlerTimeoutScheduler(looper: Looper) : CompanionPowerPolicy.TimeoutScheduler {
    private val handler = Handler(looper)
    private val lock = Any()
    private var pending: Runnable? = null

    override fun schedule(delayMs: Long, task: () -> Unit) {
        synchronized(lock) {
            pending?.let { handler.removeCallbacks(it) }
            val runnable = object : Runnable {
                override fun run() {
                    synchronized(lock) {
                        if (pending === this) pending = null
                    }
                    task()
                }
            }
            pending = runnable
            handler.postDelayed(runnable, delayMs.coerceAtLeast(0L))
        }
    }

    override fun cancel() {
        synchronized(lock) {
            pending?.let { handler.removeCallbacks(it) }
            pending = null
        }
    }
}
