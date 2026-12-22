package com.vibereading.app.web

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.vibereading.app.data.image.BookImageStore
import com.vibereading.app.data.local.AppDatabase
import com.vibereading.app.data.repository.BookRepository
import com.vibereading.app.data.repository.ChapterRepository
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.newInMemoryDb
import fi.iki.elonen.NanoHTTPD.IHTTPSession
import fi.iki.elonen.NanoHTTPD.Method
import fi.iki.elonen.NanoHTTPD.Response
import java.io.ByteArrayInputStream
import java.io.File
import java.lang.reflect.Proxy
import java.util.zip.GZIPInputStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 伴读 HTTP 传输层：gzip 协商、静态资产/二进制缓存与 304、以及鉴权后的
 * [CompanionServer.onRequestActivity] 回调。用假 [IHTTPSession] 直接调用
 * `serve()`，不起真实网络端口，保证单测稳定。
 */
@RunWith(RobolectricTestRunner::class)
class CompanionServerHttpTest {

    private lateinit var db: AppDatabase
    private lateinit var server: CompanionServer
    private lateinit var imageFile: File
    private val token = "test-token-123"

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = newInMemoryDb()
        BookImageStore.init(context)
        val api = CompanionApi(
            bookRepo = BookRepository(db.bookDao()),
            chapterRepo = ChapterRepository(db.chapterDao()),
            llmProfileRepo = LlmProfileRepository(
                db.llmProfileDao(), db.llmCredentialDao(), db.llmModelDao()
            ),
            coordinatorProvider = { error("伴读 HTTP 测试不应触发翻译协调器") }
        )
        server = CompanionServer(0, token, api, context.assets)
        imageFile = BookImageStore.imageFile("9001/http-cache-test.jpg")
        imageFile.parentFile?.mkdirs()
        imageFile.writeBytes(byteArrayOf(1, 2, 3, 4, 5))
    }

    @After
    fun tearDown() {
        imageFile.delete()
        db.close()
    }

    @Test
    fun `未鉴权请求不触发 onRequestActivity`() {
        var calls = 0
        server.onRequestActivity = { calls++ }

        val html = server.serve(
            session("/", headers = mapOf("Accept" to "text/html"), parameters = emptyMap())
        )
        assertEquals(401, html.status.requestStatus)
        val htmlText = html.readBody().toString(Charsets.UTF_8)
        assertTrue("401 说明页应说明 Token 问题", htmlText.contains("Token"))
        assertEquals("no-store", html.getHeader("cache-control"))
        html.close()

        val json = server.serve(
            session("/api/books", headers = mapOf("Accept" to "application/json"), parameters = emptyMap())
        )
        assertEquals(401, json.status.requestStatus)
        assertTrue(json.readBody().toString(Charsets.UTF_8).contains("\"ok\":false"))
        json.close()

        assertEquals("未鉴权请求不得刷新电源锁活动计时", 0, calls)
    }

    @Test
    fun `已鉴权请求触发 onRequestActivity 且 JSON 按 gzip 协商`() {
        var calls = 0
        server.onRequestActivity = { calls++ }

        val plain = server.serve(
            session("/api/books", headers = mapOf("x-companion-token" to token), parameters = emptyMap())
        )
        assertEquals(200, plain.status.requestStatus)
        assertNull(plain.getHeader("content-encoding"))
        assertEquals("Accept-Encoding", plain.getHeader("vary"))
        val plainText = plain.readBody().toString(Charsets.UTF_8)
        assertTrue(plainText.contains("\"ok\":true"))
        plain.close()
        assertEquals(1, calls)

        val gz = server.serve(
            session(
                "/api/books",
                headers = mapOf(
                    "x-companion-token" to token,
                    "Accept-Encoding" to "gzip, deflate"
                ),
                parameters = emptyMap()
            )
        )
        assertEquals(200, gz.status.requestStatus)
        assertEquals("gzip", gz.getHeader("content-encoding"))
        assertEquals("Accept-Encoding", gz.getHeader("vary"))
        assertEquals(plainText, gunzip(gz.readBody()))
        gz.close()
        assertEquals(2, calls)
    }

    @Test
    fun `首页资产缓存 ETag 与 Last-Modified 并支持 304`() {
        val first = server.serve(
            session("/", headers = mapOf("x-companion-token" to token), parameters = emptyMap())
        )
        assertEquals(200, first.status.requestStatus)
        val etag = first.getHeader("etag")
        val lastModified = first.getHeader("last-modified")
        assertNotNull(etag)
        assertNotNull(lastModified)
        assertEquals("no-cache", first.getHeader("cache-control"))
        assertEquals("Accept-Encoding", first.getHeader("vary"))
        assertTrue(first.getHeader("set-cookie")!!.contains("companion_token="))
        val bytes = first.readBody()
        assertTrue(bytes.isNotEmpty())
        first.close()

        val byEtag = server.serve(
            session(
                "/",
                headers = mapOf(
                    "x-companion-token" to token,
                    "If-None-Match" to etag!!
                ),
                parameters = emptyMap()
            )
        )
        assertEquals(304, byEtag.status.requestStatus)
        assertEquals(0, byEtag.readBody().size)
        assertEquals(etag, byEtag.getHeader("etag"))
        assertNotNull(byEtag.getHeader("set-cookie"))
        byEtag.close()

        val byDate = server.serve(
            session(
                "/",
                headers = mapOf(
                    "x-companion-token" to token,
                    "If-Modified-Since" to lastModified!!
                ),
                parameters = emptyMap()
            )
        )
        assertEquals(304, byDate.status.requestStatus)
        assertEquals(0, byDate.readBody().size)
        byDate.close()
    }

    @Test
    fun `首页 gzip 响应压缩且 ETag 按编码区分`() {
        val plain = server.serve(
            session("/", headers = mapOf("x-companion-token" to token), parameters = emptyMap())
        )
        val plainEtag = plain.getHeader("etag")!!
        val plainBytes = plain.readBody()
        plain.close()

        val gz = server.serve(
            session(
                "/",
                headers = mapOf(
                    "x-companion-token" to token,
                    "Accept-Encoding" to "gzip"
                ),
                parameters = emptyMap()
            )
        )
        assertEquals(200, gz.status.requestStatus)
        assertEquals("gzip", gz.getHeader("content-encoding"))
        assertEquals("Accept-Encoding", gz.getHeader("vary"))
        val gzEtag = gz.getHeader("etag")!!
        assertNotEquals(plainEtag, gzEtag)
        val gzBytes = gz.readBody()
        assertTrue("首页 gzip 应显著小于明文", gzBytes.size < plainBytes.size)
        assertEquals(plainBytes.toString(Charsets.UTF_8), gunzip(gzBytes))
        gz.close()

        val conditional = server.serve(
            session(
                "/",
                headers = mapOf(
                    "x-companion-token" to token,
                    "Accept-Encoding" to "gzip",
                    "If-None-Match" to gzEtag
                ),
                parameters = emptyMap()
            )
        )
        assertEquals(304, conditional.status.requestStatus)
        conditional.close()
    }

    @Test
    fun `插图不压缩且带缓存头与 304`() {
        val first = server.serve(
            session(
                "/img/9001/http-cache-test.jpg",
                headers = mapOf(
                    "x-companion-token" to token,
                    "Accept-Encoding" to "gzip"
                ),
                parameters = emptyMap()
            )
        )
        assertEquals(200, first.status.requestStatus)
        assertNull("二进制插图不压缩", first.getHeader("content-encoding"))
        val etag = first.getHeader("etag")
        val lastModified = first.getHeader("last-modified")
        val cacheControl = first.getHeader("cache-control")
        assertNotNull(etag)
        assertNotNull(lastModified)
        assertNotNull(cacheControl)
        assertTrue(cacheControl!!.contains("max-age"))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), first.readBody())
        first.close()

        val byEtag = server.serve(
            session(
                "/img/9001/http-cache-test.jpg",
                headers = mapOf(
                    "x-companion-token" to token,
                    "If-None-Match" to etag!!
                ),
                parameters = emptyMap()
            )
        )
        assertEquals(304, byEtag.status.requestStatus)
        assertEquals(0, byEtag.readBody().size)
        assertEquals(etag, byEtag.getHeader("etag"))
        assertNotNull(byEtag.getHeader("last-modified"))
        assertNotNull(byEtag.getHeader("cache-control"))
        byEtag.close()

        val byDate = server.serve(
            session(
                "/img/9001/http-cache-test.jpg",
                headers = mapOf(
                    "x-companion-token" to token,
                    "If-Modified-Since" to lastModified!!
                ),
                parameters = emptyMap()
            )
        )
        assertEquals(304, byDate.status.requestStatus)
        byDate.close()
    }

    private fun session(
        uri: String,
        headers: Map<String, String> = emptyMap(),
        parameters: Map<String, List<String>> = emptyMap(),
        method: Method = Method.GET
    ): IHTTPSession {
        // NanoHTTPD 的请求头是大小写不敏感、键统一小写的 Map
        val requestHeaders = headers.mapKeys { it.key.lowercase() }
        return Proxy.newProxyInstance(
            IHTTPSession::class.java.classLoader,
            arrayOf(IHTTPSession::class.java)
        ) { _, m, _ ->
            when (m.name) {
                "getMethod" -> method
                "getUri" -> uri
                "getHeaders" -> requestHeaders
                "getParameters" -> parameters
                "getParms" -> emptyMap<String, String>()
                "getInputStream" -> ByteArrayInputStream(ByteArray(0))
                "getQueryParameterString" -> ""
                "parseBody" -> null
                "toString" -> "FakeSession($method $uri)"
                "hashCode" -> 0
                "equals" -> false
                else -> null
            }
        } as IHTTPSession
    }

    private fun Response.readBody(): ByteArray =
        data?.use { it.readBytes() } ?: ByteArray(0)

    private fun gunzip(bytes: ByteArray): String =
        GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes().toString(Charsets.UTF_8) }
}
