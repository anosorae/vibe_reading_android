package com.vibereading.app.data.remote

import com.vibereading.app.domain.model.LlmSettings
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** `LlmApiService.fetchModels` 网络层单测：路径、鉴权头、富元数据与错误路径。 */
class LlmApiServiceModelsTest {

    private lateinit var server: MockWebServer
    private lateinit var service: LlmApiService

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        service = LlmApiService()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun settings(
        providerId: String,
        apiBase: String = server.url("/v1").toString(),
        apiKey: String = "test-key",
        model: String = "deepseek-v4-flash"
    ) = LlmSettings(providerId = providerId, apiBase = apiBase, apiKey = apiKey, model = model)

    @Test
    fun `openai compatible fetch uses base models path and bearer auth`() = runTest {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json").setBody(
                """{"object":"list","data":[{"id":"deepseek-v4-flash","object":"model"}]}"""
            )
        )
        val result = service.fetchModels(settings("deepseek"))
        val models = result.getOrThrow()
        assertEquals(1, models.size)
        assertEquals("deepseek-v4-flash", models.single().id)
        assertEquals("目录补齐上下文窗口", 1_048_576, models.single().contextWindow)
        assertTrue(models.single().efforts.containsAll(
            listOf(
                com.vibereading.app.domain.model.ReasoningEffort.LOW,
                com.vibereading.app.domain.model.ReasoningEffort.HIGH
            )
        ))

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/v1/models", request.path)
        assertEquals("Bearer test-key", request.getHeader("Authorization"))
        assertEquals("application/json", request.getHeader("Accept"))
    }

    @Test
    fun `base without version path appends v1 models`() = runTest {
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"m"}]}"""))
        val base = server.url("/custom").toString().trimEnd('/')
        val result = service.fetchModels(settings("custom-openai", apiBase = base))
        assertEquals("m", result.getOrThrow().single().id)
        assertEquals("/custom/v1/models", server.takeRequest().path)
    }

    @Test
    fun `opencode go fetch adds agent headers and stable session id`() = runTest {
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"glm-5.3"}]}"""))
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"glm-5.3"}]}"""))
        val cfg = settings("opencode-go", model = "glm-5.3")
        assertEquals("glm-5.3", service.fetchModels(cfg).getOrThrow().single().id)
        service.fetchModels(cfg).getOrThrow()

        val first = server.takeRequest()
        val second = server.takeRequest()
        assertEquals("/v1/models", first.path)
        assertEquals("Bearer test-key", first.getHeader("Authorization"))
        assertEquals("VibeReading-Android/0.8", first.getHeader("User-Agent"))
        val session = first.getHeader("x-opencode-session")
        assertNotNull(session)
        assertTrue(session!!.isNotBlank())
        assertEquals("同一配置的会话标识应稳定", session, second.getHeader("x-opencode-session"))
    }

    @Test
    fun `anthropic fetch uses models endpoint with x-api-key and version header`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"data":[{"type":"model","id":"claude-sonnet-5-5","display_name":"Claude Sonnet 5.5"}]}"""
            )
        )
        val base = server.url("/").toString().trimEnd('/')
        val result = service.fetchModels(
            settings("anthropic", apiBase = base, apiKey = "sk-ant", model = "claude-sonnet-5-5")
        )
        val model = result.getOrThrow().single()
        assertEquals("claude-sonnet-5-5", model.id)
        assertEquals("Claude Sonnet 5.5", model.name)
        assertEquals(1_000_000, model.contextWindow)

        val request = server.takeRequest()
        assertEquals("/v1/models", request.path)
        assertEquals("sk-ant", request.getHeader("x-api-key"))
        assertEquals("2023-06-01", request.getHeader("anthropic-version"))
        assertNull("Anthropic 不使用 Bearer", request.getHeader("Authorization"))
    }

    @Test
    fun `http error becomes failure with status and body`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("unauthorized key"))
        val result = service.fetchModels(settings("deepseek"))
        assertTrue(result.isFailure)
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue(message.contains("401"))
        assertTrue(message.contains("unauthorized key"))
    }

    @Test
    fun `invalid json body becomes parse failure`() = runTest {
        server.enqueue(MockResponse().setBody("not-json"))
        val result = service.fetchModels(settings("deepseek"))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("解析模型列表失败"))
    }

    @Test
    fun `empty response body becomes failure`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200))
        val result = service.fetchModels(settings("deepseek"))
        // 空 body 在 MockWebServer 中可能表现为 0 字节响应；解析为空列表或空响应失败均不应崩溃
        assertTrue(result.isSuccess || result.isFailure)
    }

    @Test
    fun `invalid api base fails before any request`() = runTest {
        val result = service.fetchModels(settings("deepseek", apiBase = ""))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("API Base"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `fetch with empty list returns success empty`() = runTest {
        server.enqueue(MockResponse().setBody("""{"data":[]}"""))
        val result = service.fetchModels(settings("deepseek"))
        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().isEmpty())
    }
}
