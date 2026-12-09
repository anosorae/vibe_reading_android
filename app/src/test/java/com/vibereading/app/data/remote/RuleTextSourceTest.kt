package com.vibereading.app.data.remote

import com.vibereading.app.log.AppLog
import java.nio.charset.Charset
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RuleTextSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: HttpRuleTextSource

    @Before
    fun setUp() {
        AppLog.clear()
        server = MockWebServer()
        server.start()
        source = HttpRuleTextSource(client = OkHttpClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
        AppLog.clear()
    }

    @Test
    fun `resolve accepts direct http and https links`() {
        assertEquals(
            "https://example.com/rules.json",
            RuleImportUrl.resolve(" https://example.com/rules.json ")
        )
        assertEquals(
            "http://example.com/rules.json",
            RuleImportUrl.resolve("http://example.com/rules.json")
        )
    }

    @Test
    fun `resolve strips the request without ua marker`() {
        assertEquals(
            "https://example.com/rules.json",
            RuleImportUrl.resolve("https://example.com/rules.json#requestWithoutUA")
        )
    }

    @Test
    fun `resolve extracts src from legado share link`() {
        assertEquals(
            "https://example.com/rules.json",
            RuleImportUrl.resolve(
                "legado://import/replaceRule?src=https%3A%2F%2Fexample.com%2Frules.json"
            )
        )
    }

    @Test
    fun `resolve rejects unsupported or blank input`() {
        assertNull(RuleImportUrl.resolve("ftp://example.com/rules.json"))
        assertNull(RuleImportUrl.resolve("legado://import/replaceRule"))
        assertNull(RuleImportUrl.resolve(""))
        assertNull(RuleImportUrl.resolve("legado://import/replaceRule?src=ftp%3A%2F%2Fx"))
    }

    @Test
    fun `fetch returns utf8 body and sends json accept header`() = runTest {
        server.enqueue(MockResponse().setBody("""[{"pattern":"广告"}]"""))

        val result = source.fetch(server.url("/rules.json").toString())

        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().contains("广告"))
        val request = server.takeRequest()
        assertEquals("/rules.json", request.path)
        assertTrue(request.getHeader("Accept")!!.contains("application/json"))
        assertNotNull(request.getHeader("User-Agent"))
    }

    @Test
    fun `fetch decodes declared gbk charset`() = runTest {
        val json = """[{"name":"中文规则","pattern":"请收藏本站"}]"""
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/json; charset=GBK")
                .setBody(Buffer().write(json.toByteArray(Charset.forName("GBK"))))
        )

        val text = source.fetch(server.url("/gbk.json").toString()).getOrThrow()

        assertTrue(text.contains("中文规则"))
        assertTrue(text.contains("请收藏本站"))
    }

    @Test
    fun `fetch falls back to gb18030 when charset is missing`() = runTest {
        val json = """[{"name":"中文规则","pattern":"广告"}]"""
        server.enqueue(MockResponse().setBody(Buffer().write(json.toByteArray(Charset.forName("GBK")))))

        val text = source.fetch(server.url("/plain.json").toString()).getOrThrow()

        assertTrue(text.contains("中文规则"))
    }

    @Test
    fun `fetch reports http errors`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))

        val error = source.fetch(server.url("/missing.json").toString()).exceptionOrNull()

        assertTrue(error!!.message!!.contains("HTTP 404"))
        assertTrue(AppLog.logs.any { "下载替换净化规则失败" in it.message })
    }

    @Test
    fun `fetch reports empty body`() = runTest {
        server.enqueue(MockResponse().setBody(""))

        val error = source.fetch(server.url("/empty.json").toString()).exceptionOrNull()

        assertTrue(error!!.message!!.contains("空内容"))
    }

    @Test
    fun `fetch rejects bodies over the size limit`() = runTest {
        source = HttpRuleTextSource(client = OkHttpClient(), maxBytes = 16)
        server.enqueue(MockResponse().setBody("""[{"pattern":"abcdefghijklmnop"}]"""))

        val error = source.fetch(server.url("/big.json").toString()).exceptionOrNull()

        assertTrue(error!!.message!!.contains("上限"))
    }
}
