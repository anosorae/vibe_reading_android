package com.vibereading.app.log

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * AppLog 单测：内存环形缓冲语义——newest-first、null 忽略、上限 100 条、clear。
 * 文件镜像路径（LogUtils）由 LogUtilsTest 覆盖。
 */
@RunWith(RobolectricTestRunner::class)
class AppLogTest {

    @Before
    fun setUp() {
        AppLog.clear()
    }

    @After
    fun tearDown() {
        AppLog.clear()
    }

    @Test
    fun `put stores newest first with timestamp and throwable`() {
        val throwable = IllegalStateException("炸了")
        AppLog.put("第一条")
        AppLog.put("第二条", throwable)

        val logs = AppLog.logs
        assertEquals(2, logs.size)
        assertEquals("第二条", logs[0].message)
        assertEquals(throwable, logs[0].throwable)
        assertEquals("第一条", logs[1].message)
        assertNull(logs[1].throwable)
        assertTrue(logs[0].time >= logs[1].time)
    }

    @Test
    fun `toast failure records a diagnostic without losing or retrying the original message`() {
        val field = LogContext::class.java.getDeclaredField("app").apply { isAccessible = true }
        val originalContext = field.get(null)
        field.set(null, null)
        try {
            AppLog.putNotSave("原始消息", toast = true)
            assertEquals(listOf("原始消息", "显示日志提示失败"), AppLog.logs.map { it.message })
            assertTrue(AppLog.logs[1].throwable is IllegalStateException)
        } finally {
            field.set(null, originalContext)
        }
    }

    @Test
    fun `null message is ignored`() {
        AppLog.put(null)
        assertTrue(AppLog.logs.isEmpty())
    }

    @Test
    fun `ring buffer caps at 100 keeping newest`() {
        repeat(105) { AppLog.putNotSave("msg$it") }

        val logs = AppLog.logs
        assertEquals(100, logs.size)
        assertEquals("msg104", logs.first().message)
        assertEquals("msg5", logs.last().message)
    }

    @Test
    fun `each entry has a unique id even for identical messages in the same millisecond`() {
        repeat(105) { AppLog.putNotSave("同一条消息") }

        val logs = AppLog.logs
        assertEquals(100, logs.size)
        // 日志以「时间戳 + 消息 hashCode」为 key 时会在此撞键，触发 LazyColumn 崩溃
        assertEquals(logs.size, logs.map { it.id }.toSet().size)
    }

    @Test
    fun `clear empties the buffer`() {
        AppLog.put("留下来的")
        AppLog.clear()
        assertTrue(AppLog.logs.isEmpty())
    }
}
