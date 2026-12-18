package com.vibereading.app.log

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.vibereading.app.withIsolatedExternalCacheDir
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * CrashHandler 单测：真实落盘路径——崩溃文件内容（设备信息 + 堆栈）、
 * CrashMark 置位/消费语义、向默认处理器的委托、过期崩溃文件清理。
 * absorb 分支（无害异常 Looper.loop 续命）依赖运行时 Looper 状态，不在 JVM 单测覆盖。
 *
 * 隔离说明：全局默认未捕获异常处理器是进程级状态，Robolectric 每个用例会新建 Application
 * 并留下 `CrashHandler` 链，且旧 Context 的 `externalCacheDir` 会动态解析到当前用例目录。
 * 因此本测试把 externalCacheDir 隔到用例独有子目录，构造后立刻还原全局默认处理器，
 * 只让显式调用 `uncaughtException` 的那一次进入崩溃目录与委托断言。
 */
@RunWith(RobolectricTestRunner::class)
class CrashHandlerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var cacheContext: Context
    private lateinit var handler: CrashHandler
    private var originalDefault: Thread.UncaughtExceptionHandler? = null
    private val delegated = mutableListOf<Throwable>()

    @Before
    fun setUp() {
        cacheContext = context.withIsolatedExternalCacheDir("crash-handler")
        CrashLogFiles.clear(cacheContext)
        CrashMark.setCrashed(context, false)
        originalDefault = Thread.getDefaultUncaughtExceptionHandler()
        handler = newHandler(cacheContext)
    }

    @After
    fun tearDown() {
        Thread.setDefaultUncaughtExceptionHandler(originalDefault)
        CrashLogFiles.clear(cacheContext)
        CrashMark.setCrashed(context, false)
    }

    /**
     * 临时装委托桩供 [CrashHandler] 构造时捕获，构造后立刻还原原全局处理器（构造会把自身设为全局默认）。
     * 构造窗口内可能被后台线程未捕获异常经桩记录，清掉后再进入测试断言。
     */
    private fun newHandler(target: Context): CrashHandler {
        Thread.setDefaultUncaughtExceptionHandler { _, e -> delegated.add(e) }
        val created = try {
            CrashHandler(target)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(originalDefault)
        }
        delegated.clear()
        return created
    }

    @Test
    fun `uncaught exception writes crash file with device info and stack, marks and delegates`() {
        handler.uncaughtException(Thread.currentThread(), RuntimeException("boom"))

        val files = CrashLogFiles.list(cacheContext)
        assertEquals(1, files.size)
        val text = CrashLogFiles.read(files.first())
        assertTrue(text.contains("MANUFACTURER="))
        assertTrue(text.contains("versionName="))
        assertTrue(text.contains("RuntimeException"))
        assertTrue(text.contains("boom"))

        assertTrue(CrashMark.consumeCrashed(context))
        assertEquals(1, delegated.size)
    }

    @Test
    fun `delegation carries the original exception exactly once`() {
        val ex = IllegalArgumentException("参数非法")
        handler.uncaughtException(Thread.currentThread(), ex)
        assertEquals(1, delegated.size)
        assertEquals(ex, delegated.single())
    }

    @Test
    fun `diagnostic failure still delegates the original exception once`() {
        val failingContext = object : ContextWrapper(cacheContext) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                throw IllegalStateException("模拟崩溃标志存储失败")
            }
        }
        val failingHandler = newHandler(failingContext)
        val original = RuntimeException("原始崩溃")
        failingHandler.uncaughtException(Thread.currentThread(), original)
        assertEquals(listOf(original), delegated)
    }

    @Test
    fun `crash output failure still marks and delegates the original exception`() {
        val failingContext = object : ContextWrapper(cacheContext) {
            override fun getExternalCacheDir(): File? {
                throw IllegalStateException("模拟崩溃目录不可用")
            }
        }
        val failingHandler = newHandler(failingContext)
        val original = RuntimeException("原始崩溃")
        failingHandler.uncaughtException(Thread.currentThread(), original)
        assertTrue(CrashMark.consumeCrashed(context))
        assertEquals(listOf(original), delegated)
    }

    @Test(timeout = 5000)
    fun `cyclic causes cannot trap the crash handler`() {
        val original = RuntimeException("原始崩溃")
        val nested = RuntimeException("循环原因")
        original.initCause(nested)
        nested.initCause(original)
        handler.uncaughtException(Thread.currentThread(), original)
        assertEquals(listOf(original), delegated)
        assertTrue(CrashLogFiles.read(CrashLogFiles.list(cacheContext).single()).contains("原始崩溃"))
    }

    @Test
    fun `crash mark is write-once-consume-once`() {
        assertFalse(CrashMark.consumeCrashed(context))

        CrashMark.setCrashed(context, true)
        assertTrue(CrashMark.consumeCrashed(context))
        // 消费即清除：第二次读取不再报告崩溃
        assertFalse(CrashMark.consumeCrashed(context))
    }

    @Test
    fun `expired crash files are pruned on next crash`() {
        val folder = File(cacheContext.externalCacheDir, "crash").apply { mkdirs() }
        val stale = File(folder, "crash-stale.log").apply {
            writeText("旧崩溃")
            setLastModified(System.currentTimeMillis() - 8L * 24 * 60 * 60 * 1000)
        }

        handler.uncaughtException(Thread.currentThread(), RuntimeException("新的崩溃"))

        assertFalse(stale.exists())
        val names = CrashLogFiles.list(cacheContext).map { it.name }
        assertEquals(1, names.size)
        assertTrue(names.single().startsWith("crash-"))
    }
}
