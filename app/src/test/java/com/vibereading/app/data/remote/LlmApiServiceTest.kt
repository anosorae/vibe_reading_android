package com.vibereading.app.data.remote

import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ReasoningEffort
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import com.google.gson.JsonParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LlmApiServiceTest {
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
        apiBase: String = server.url("/v1").toString(),
        reasoningEffort: ReasoningEffort = ReasoningEffort.OFF,
        providerId: String = "deepseek"
    ) = LlmSettings(
        apiKey = "test-key",
        providerId = providerId,
        apiBase = apiBase,
        model = "test-model",
        reasoningEffort = reasoningEffort
    )

    @Test
    fun `stream parses chunks and emits one progress per chunk`() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    "data: {\"choices\":[{\"delta\":{\"content\":\"Hello\"}}]}\n\n" +
                        "data: {\"choices\":[{\"delta\":{\"content\":\" world\"}}]}\n\n" +
                        "data: [DONE]\n\n"
                )
        )

        val events = service.translateStream(settings(), "Title", "Paragraph").toList()
        assertEquals(listOf(TranslationEvent.Started, TranslationEvent.Chunk("Hello"), TranslationEvent.Progress(5), TranslationEvent.Chunk(" world"), TranslationEvent.Progress(11), TranslationEvent.Done("Hello world")), events)

        val request = server.takeRequest()
        val body = request.body.readUtf8()
        assertEquals("POST", request.method)
        assertEquals("/v1/chat/completions", request.path)
        assertEquals("Bearer test-key", request.getHeader("Authorization"))
        assertEquals("text/event-stream", request.getHeader("Accept"))
        assertTrue(body.contains("\"model\":\"test-model\""))
        // 默认最大输出 token（maxOutputTokens 可配置，wire 字段保持 OpenAI 兼容的 max_tokens）
        assertTrue(body.contains("\"max_tokens\":32768"))
    }

    @Test
    fun `max output tokens follows configurable setting`() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"Hello\"}}]}\n\n" + "data: [DONE]\n\n")
        )

        val events = service.translateStream(settings().copy(maxOutputTokens = 8192), "Title", "Paragraph").toList()
        assertTrue(events.contains(TranslationEvent.Done("Hello")))

        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("\"max_tokens\":8192"))
    }

    @Test
    fun `reasoning delta is always surfaced regardless of thinking setting`() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    "data:{\"choices\":[{\"delta\":{\"reasoning_content\":\"thinking\"}}]}\n\n" +
                        "data: {\"choices\":[{\"delta\":{\"content\":\"answer\"}}]}\n\n" +
                        "data: [DONE]\n\n"
                )
        )

        val events = service.translateStream(settings(reasoningEffort = ReasoningEffort.OFF), "Title", "Paragraph").toList()
        // 即使推理强度关闭，如果模型仍返回了 reasoning 内容也展示
        assertTrue(events.contains(TranslationEvent.Thinking("thinking")))
        assertTrue(events.contains(TranslationEvent.Chunk("answer")))
        assertTrue(events.contains(TranslationEvent.Done("answer")))
    }

    @Test
    fun `reasoning delta is surfaced only when thinking is enabled`() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    "data:{\"choices\":[{\"delta\":{\"reasoning_content\":\"thinking\"}}]}\n\n" +
                        "data: {\"choices\":[{\"delta\":{\"content\":\"answer\"}}]}\n\n" +
                        "data: [DONE]\n\n"
                )
        )

        val events = service.translateStream(settings(reasoningEffort = ReasoningEffort.HIGH), "Title", "Paragraph").toList()
        assertTrue(events.contains(TranslationEvent.Thinking("thinking")))
        assertTrue(events.contains(TranslationEvent.Chunk("answer")))
        assertTrue(events.contains(TranslationEvent.Done("answer")))
    }

    @Test
    fun `finish reason length rejects incomplete response`() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    "data: {\"choices\":[{\"delta\":{\"content\":\"partial\"}}]}\n\n" +
                        "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"length\"}]}\n\n" +
                        "data: [DONE]\n\n"
                )
        )

        val events = service.translateStream(settings(), "Title", "Paragraph").toList()
        assertTrue(events.none { it is TranslationEvent.Done })
        assertEquals(
            TranslationEvent.Error("模型输出达到长度上限，译文未完整生成"),
            events.last()
        )
    }

    @Test
    fun `long content chunks are all included until done`() = runTest {
        val chunks = (1..40).map { "segment-$it " }
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    chunks.joinToString("") { chunk ->
                        "data: {\"choices\":[{\"delta\":{\"content\":\"$chunk\"}}]}\n\n"
                    } + "data: [DONE]\n\n"
                )
        )

        val events = service.translateStream(settings(), "Title", "Paragraph").toList()
        assertEquals(chunks.joinToString(""), events.filterIsInstance<TranslationEvent.Chunk>().joinToString("") { it.text })
        assertEquals(TranslationEvent.Done(chunks.joinToString("")), events.last())
    }

    @Test
    fun `empty done emits one error`() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody("data: [DONE]\n\n"))

        val errors = service.translateStream(settings(), "Title", "Paragraph").toList().filterIsInstance<TranslationEvent.Error>()
        assertEquals(listOf(TranslationEvent.Error("翻译结果为空")), errors)
    }

    @Test
    fun `eof before done emits an error`() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"partial\"}}]}\n\n")
        )

        val events = service.translateStream(settings(), "Title", "Paragraph").toList()
        assertTrue(events.last() == TranslationEvent.Error("流式响应提前结束"))
    }

    @Test
    fun `invalid api base becomes an error event`() = runTest {
        val events = service.translateStream(settings(apiBase = "not a url"), "Title", "Paragraph").toList()
        assertTrue(events.last() is TranslationEvent.Error)
    }

    @Test
    fun `test connection always limits response to ten tokens`() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/json")
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"hi"}}]}""")
        )

        val result = service.testConnection(settings().copy(maxOutputTokens = 8192))

        assertEquals("hi", result.getOrThrow())
        val requestJson = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertEquals(10, requestJson.get("max_tokens").asInt)
        assertEquals(false, requestJson.get("stream").asBoolean)
    }

    @Test
    fun `test connection returns failure for invalid api base`() = runTest {
        val result = service.testConnection(settings(apiBase = ""))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("API Base") == true)
    }

    @Test
    fun `glm style sends thinking toggle and reasoning effort`() = runTest {
        server.enqueue(sseHello())
        val cfg = settings(providerId = "zhipu-coding-plan", reasoningEffort = ReasoningEffort.LOW)
            .copy(model = "glm-5.3")
        val events = service.translateStream(cfg, "Title", "Paragraph").toList()
        assertTrue(events.contains(TranslationEvent.Done("Hello")))
        val body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertEquals("enabled", body.getAsJsonObject("thinking").get("type").asString)
        assertEquals("low", body.get("reasoning_effort").asString)
    }

    @Test
    fun `deepseek off effort sends disabled thinking without reasoning effort`() = runTest {
        server.enqueue(sseHello())
        val cfg = settings(providerId = "deepseek", reasoningEffort = ReasoningEffort.OFF)
            .copy(model = "deepseek-v4-flash")
        service.translateStream(cfg, "Title", "Paragraph").toList()
        val body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertEquals("disabled", body.getAsJsonObject("thinking").get("type").asString)
        assertFalse(body.has("reasoning_effort"))
    }

    @Test
    fun `openai preset uses max_completion_tokens and reasoning_effort`() = runTest {
        server.enqueue(sseHello())
        val cfg = settings(providerId = "openai", reasoningEffort = ReasoningEffort.LOW)
            .copy(model = "gpt-5.4-mini")
        service.translateStream(cfg, "Title", "Paragraph").toList()
        val body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertTrue(body.has("max_completion_tokens"))
        assertFalse(body.has("max_tokens"))
        assertEquals("low", body.get("reasoning_effort").asString)
        assertFalse(body.has("thinking"))
        assertFalse(body.has("chat_template_kwargs"))
    }

    @Test
    fun `openrouter sends reasoning object and omits unsupported temperature`() = runTest {
        server.enqueue(sseHello())
        val cfg = settings(providerId = "openrouter", reasoningEffort = ReasoningEffort.HIGH)
            .copy(model = "openai/gpt-6.2-sol")
        service.translateStream(cfg, "Title", "Paragraph").toList()
        val body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        val reasoning = body.getAsJsonObject("reasoning")
        assertEquals("high", reasoning.get("effort").asString)
        assertFalse(body.has("temperature"))
        assertFalse(body.has("top_p"))
        assertFalse(body.has("reasoning_effort"))
    }

    @Test
    fun `qwen preset sends enable_thinking and chat template kwargs`() = runTest {
        server.enqueue(sseHello())
        val cfg = settings(providerId = "alibaba-dashscope", reasoningEffort = ReasoningEffort.LOW)
            .copy(model = "qwen3.8-max")
        service.translateStream(cfg, "Title", "Paragraph").toList()
        val body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertTrue(body.get("enable_thinking").asBoolean)
        assertTrue(body.getAsJsonObject("chat_template_kwargs").get("enable_thinking").asBoolean)
        assertEquals("low", body.get("reasoning_effort").asString)
    }

    @Test
    fun `context window too small rejects before network call`() = runTest {
        val cfg = settings().copy(contextWindow = 1024, maxOutputTokens = 512)
        val events = service.translateStream(cfg, "Title", "字".repeat(1200)).toList()
        assertEquals(TranslationEvent.Started, events.first())
        assertTrue(events.none { it is TranslationEvent.Done })
        val error = events.last() as TranslationEvent.Error
        assertTrue(error.reason.contains("超出模型上下文窗口"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `output tokens are clamped to remaining context budget`() = runTest {
        server.enqueue(sseHello())
        val cfg = settings().copy(contextWindow = 2000, maxOutputTokens = 32_768)
        val events = service.translateStream(cfg, "Title", "Paragraph").toList()
        assertTrue(events.contains(TranslationEvent.Done("Hello")))
        val body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        val sentMaxTokens = body.get("max_tokens").asInt
        assertTrue("必须按上下文窗口裁剪输出上限: $sentMaxTokens", sentMaxTokens in 1..(2000 - 256))
        assertTrue(sentMaxTokens < 32_768)
    }

    @Test
    fun `test connection context budget does not clamp ten tokens`() = runTest {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json")
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"hi"}}]}""")
        )
        val result = service.testConnection(settings().copy(contextWindow = 1024))
        assertEquals("hi", result.getOrThrow())
        val body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertEquals(10, body.get("max_tokens").asInt)
    }

    @Test
    fun `reasoning details array is surfaced as thinking`() = runTest {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/event-stream").setBody(
                "data: {\"choices\":[{\"delta\":{\"reasoning_details\":[{\"type\":\"reasoning.text\",\"text\":\"step1 \"},{\"type\":\"reasoning.summary\",\"summary\":\"step2\"}]}}]}\n\n" +
                    "data: {\"choices\":[{\"delta\":{\"reasoning_text\":\"step3\"}}]}\n\n" +
                    "data: {\"choices\":[{\"delta\":{\"content\":\"answer\"}}]}\n\n" +
                    "data: [DONE]\n\n"
            )
        )
        val events = service.translateStream(settings(), "Title", "Paragraph").toList()
        assertEquals(
            listOf("step1 step2", "step3"),
            events.filterIsInstance<TranslationEvent.Thinking>().map { it.text }
        )
        assertTrue(events.contains(TranslationEvent.Done("answer")))
    }

    @Test
    fun `opencode go stream sends agent headers`() = runTest {
        server.enqueue(sseHello())
        val cfg = settings(providerId = "opencode-go", reasoningEffort = ReasoningEffort.HIGH)
            .copy(model = "glm-5.3")
        service.translateStream(cfg, "Title", "Paragraph").toList()
        val request = server.takeRequest()
        assertEquals("Bearer test-key", request.getHeader("Authorization"))
        assertEquals("VibeReading-Android/0.8", request.getHeader("User-Agent"))
        assertTrue(!request.getHeader("x-opencode-session").isNullOrBlank())
        val body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
        assertEquals("high", body.get("reasoning_effort").asString)
    }

    private fun sseHello() = MockResponse()
        .setHeader("Content-Type", "text/event-stream")
        .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"Hello\"}}]}\n\ndata: [DONE]\n\n")
}
