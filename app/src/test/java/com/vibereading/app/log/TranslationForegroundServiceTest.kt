package com.vibereading.app.log

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TranslationForegroundServiceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        AppLog.clear()
    }

    @After
    fun tearDown() {
        AppLog.clear()
    }

    @Test
    fun `both foreground and fallback start failures are recorded`() {
        val foregroundFailure = IllegalStateException("模拟前台启动受限")
        val fallbackFailure = SecurityException("模拟备用启动受限")
        val failingContext = object : ContextWrapper(context) {
            override fun startForegroundService(service: Intent): ComponentName? = throw foregroundFailure
            override fun startService(service: Intent): ComponentName? = throw fallbackFailure
        }
        TranslationForegroundService.start(failingContext)
        assertEquals(2, AppLog.logs.size)
        assertTrue(AppLog.logs[0].message.contains("备用启动失败"))
        assertSame(fallbackFailure, AppLog.logs[0].throwable)
        assertSame(foregroundFailure, AppLog.logs[1].throwable)
    }

    @Test
    fun `stop exception is recorded but an absent service is not an error`() {
        val failure = SecurityException("模拟停止受限")
        val failingContext = object : ContextWrapper(context) {
            override fun stopService(service: Intent): Boolean = throw failure
        }
        TranslationForegroundService.stop(failingContext)
        assertEquals(1, AppLog.logs.size)
        assertTrue(AppLog.logs.single().message.contains("停止翻译保活服务失败"))
        assertSame(failure, AppLog.logs.single().throwable)
        AppLog.clear()
        val absentContext = object : ContextWrapper(context) {
            override fun stopService(service: Intent): Boolean = false
        }
        TranslationForegroundService.stop(absentContext)
        assertTrue(AppLog.logs.isEmpty())
    }
}
