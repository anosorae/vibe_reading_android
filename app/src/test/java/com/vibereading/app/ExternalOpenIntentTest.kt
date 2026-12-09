package com.vibereading.app

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 外部「打开方式 / 分享」intent 的 URI 提取与指纹判定。
 * 覆盖微信 FileProvider 形态的 content URI、EXTRA_STREAM/ClipData 两种分享写法，
 * 以及纯文本分享（无文件）不进入导入流程。
 */
@RunWith(RobolectricTestRunner::class)
class ExternalOpenIntentTest {

    private val bookUri = Uri.parse("content://com.tencent.mm.external.fileprovider/external/三体.txt")

    @Test
    fun `view intent exposes its data uri`() {
        // 真实发送方（微信/文件管理器）用 setDataAndType 同时带 data 与 MIME；
        // Intent.setType 单独调用会清掉 data，不能用
        val intent = Intent(Intent.ACTION_VIEW).apply { setDataAndType(bookUri, "text/plain") }
        assertEquals(bookUri, ExternalOpenIntent.uriOf(intent))
    }

    @Test
    fun `send intent exposes stream extra`() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/epub+zip"
            putExtra(Intent.EXTRA_STREAM, bookUri)
        }
        assertEquals(bookUri, ExternalOpenIntent.uriOf(intent))
    }

    @Test
    fun `send intent falls back to clip data`() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            clipData = ClipData.newRawUri("书籍", bookUri)
        }
        assertEquals(bookUri, ExternalOpenIntent.uriOf(intent))
    }

    @Test
    fun `plain text share without file is ignored`() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "一段没有文件的分享文字")
        }
        assertNull(ExternalOpenIntent.uriOf(intent))
        assertNull(ExternalOpenIntent.fingerprint(intent))
    }

    @Test
    fun `fingerprint distinguishes action and uri`() {
        val view = Intent(Intent.ACTION_VIEW).apply { setDataAndType(bookUri, "text/plain") }
        val sameView = Intent(Intent.ACTION_VIEW).apply { setDataAndType(bookUri, "text/plain") }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, bookUri)
        }
        val anotherBook = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(
                Uri.parse("content://com.tencent.mm.external.fileprovider/external/另一本.txt"),
                "text/plain"
            )
        }

        assertEquals(ExternalOpenIntent.fingerprint(view), ExternalOpenIntent.fingerprint(sameView))
        assertNotEquals(ExternalOpenIntent.fingerprint(view), ExternalOpenIntent.fingerprint(send))
        assertNotEquals(ExternalOpenIntent.fingerprint(view), ExternalOpenIntent.fingerprint(anotherBook))
    }
}
