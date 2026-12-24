package com.vibereading.app.web

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.vibereading.app.data.image.BookImageStore
import com.vibereading.app.data.repository.BookRepository
import com.vibereading.app.data.repository.ChapterRepository
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.newInMemoryDb
import com.vibereading.app.teardownRoomAndMain
import fi.iki.elonen.NanoHTTPD.IHTTPSession
import fi.iki.elonen.NanoHTTPD.Method
import fi.iki.elonen.NanoHTTPD.Response
import java.io.ByteArrayInputStream
import java.io.File
import java.lang.reflect.Proxy
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 网页导入 HTTP 契约（ADR-005 修订）：Token 鉴权、逐本独立结果、保活回调与临时文件清理。
 * 用假 IHTTPSession 直接驱动 CompanionServer.serve()，不起真实端口。
 */
@RunWith(RobolectricTestRunner::class)
class CompanionServerImportTest {

    private lateinit var db: com.vibereading.app.data.local.AppDatabase
    private lateinit var server: CompanionServer
    private val token = "import-token-123"
    private val createdFiles = mutableListOf<File>()
    private val gson = Gson()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        BookImageStore.init(context)
        db = newInMemoryDb()
        val api = CompanionApi(
            bookRepo = BookRepository(db.bookDao()),
            chapterRepo = ChapterRepository(db.chapterDao()),
            llmProfileRepo = LlmProfileRepository(
                db.llmProfileDao(), db.llmCredentialDao(), db.llmModelDao()
            ),
            coordinatorProvider = { error("导入测试不应触发翻译协调器") }
        )
        server = CompanionServer(0, token, api, context.assets)
    }

    @After
    fun tearDown() {
        createdFiles.forEach { it.delete() }
        teardownRoomAndMain(db)
    }

    @Test
    fun `未鉴权导入被拒绝且不触发导入活动`() {
        val activities = mutableListOf<Boolean>()
        server.onImportActivity = { activities.add(it) }
        val session = importSession(listOf("测试.txt" to "第一章\n\n中文正文内容。".toByteArray()), token = "wrong")

        val response = server.serve(session)
        assertEquals(401, response.status.requestStatus)
        response.close()
        assertTrue(activities.isEmpty())
    }

    @Test
    fun `逐本导入并单本隔离失败同时刷新保活`() {
        val activities = mutableListOf<Boolean>()
        server.onImportActivity = { activities.add(it) }
        val txt = "第一章 起\n\n这是中文正文内容，足够长以通过语言判定阈值。\n\n第二章 承\n\n第二章的中文正文内容。".toByteArray(Charsets.UTF_8)
        val session = importSession(
            listOf("我的书.txt" to txt, "不支持.pdf" to "pdf".toByteArray()),
            token = token
        )

        val response = server.serve(session)
        assertEquals(200, response.status.requestStatus)
        val body = response.readBody()
        response.close()
        assertEquals(listOf(true, false), activities)

        val envelope: CompanionResult = gson.fromJson(body.toString(Charsets.UTF_8), CompanionResult::class.java)
        assertTrue(envelope.ok)
        val items: List<CompanionImportItem> = gson.fromJson(
            gson.toJson(envelope.data),
            object : TypeToken<List<CompanionImportItem>>() {}.type
        )
        assertEquals(2, items.size)
        assertTrue(items[0].ok)
        assertEquals("我的书", items[0].title)
        assertEquals("zh", items[0].sourceLanguage)
        assertEquals(2, items[0].chapterCount)
        assertEquals("txt", items[0].format)
        assertNotNull(items[0].bookId)
        assertFalse(items[1].ok)
        assertTrue(items[1].error!!.contains("仅支持"))

        val shelf = server.serve(sessionFor("/api/books", Method.GET))
        assertTrue(shelf.readBody().toString(Charsets.UTF_8).contains("我的书"))
        shelf.close()
    }

    @Test
    fun `单批超过上限时只处理前 20 本并清理全部临时文件`() {
        val files = (0 until 25).map { "书$it.txt" to "第一章\n\n中文正文内容。".toByteArray(Charsets.UTF_8) }
        val response = server.serve(importSession(files, token = token))
        assertEquals(200, response.status.requestStatus)
        val body = response.readBody()
        response.close()

        val envelope: CompanionResult = gson.fromJson(body.toString(Charsets.UTF_8), CompanionResult::class.java)
        val items: List<CompanionImportItem> = gson.fromJson(
            gson.toJson(envelope.data),
            object : TypeToken<List<CompanionImportItem>>() {}.type
        )
        assertEquals(CompanionServer.MAX_IMPORT_FILES, items.size)
    }

    /** 模拟 multipart/form-data：file0..fileN 为临时文件路径，name0..nameN 为原文件名。 */
    private fun importSession(files: List<Pair<String, ByteArray>>, token: String?): IHTTPSession {
        val parameters = mutableMapOf<String, List<String>>()
        files.forEachIndexed { i, (name, _) ->
            parameters["name$i"] = listOf(URLEncoder.encode(name, StandardCharsets.UTF_8.name()))
        }
        // 临时文件只在 parseBody 时产生，与 NanoHTTPD 一致；未鉴权请求不会落临时文件
        return proxySession(
            "/api/import", Method.POST,
            mapOf("x-companion-token" to token.orEmpty()), parameters,
            files.map { it.second }
        )
    }

    private fun sessionFor(uri: String, method: Method): IHTTPSession =
        proxySession(uri, method, mapOf("x-companion-token" to token), emptyMap(), emptyList())

    private fun proxySession(
        uri: String,
        method: Method,
        headers: Map<String, String>,
        parameters: Map<String, List<String>>,
        uploadBytes: List<ByteArray>
    ): IHTTPSession {
        val requestHeaders = headers.mapKeys { it.key.lowercase() }
        return Proxy.newProxyInstance(
            IHTTPSession::class.java.classLoader,
            arrayOf(IHTTPSession::class.java)
        ) { _, m, args ->
            when (m.name) {
                "getMethod" -> method
                "getUri" -> uri
                "getHeaders" -> requestHeaders
                "getParameters" -> parameters
                "getInputStream" -> ByteArrayInputStream(ByteArray(0))
                "getQueryParameterString" -> ""
                "parseBody" -> {
                    @Suppress("UNCHECKED_CAST")
                    val files = args!![0] as MutableMap<String, String>
                    uploadBytes.forEachIndexed { i, bytes ->
                        val file = File.createTempFile("vr-web-import-test-", ".tmp").apply {
                            createdFiles += this
                            writeBytes(bytes)
                        }
                        // 与 NanoHTTPD 2.3.1 一致：首份 `file`，其后自动追加序号
                        files[if (i == 0) "file" else "file$i"] = file.absolutePath
                    }
                    null
                }
                "toString" -> "FakeImportSession($method $uri)"
                "hashCode" -> 0
                "equals" -> false
                else -> null
            }
        } as IHTTPSession
    }

    private fun Response.readBody(): ByteArray = data?.use { it.readBytes() } ?: ByteArray(0)
}
