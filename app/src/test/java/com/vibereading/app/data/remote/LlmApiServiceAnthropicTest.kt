package com.vibereading.app.data.remote

import com.google.gson.JsonParser
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ReasoningEffort
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Anthropic 原生 Messages API 协议（请求头/请求体/SSE/非流式）单测。 */
class LlmApiServiceAnthropicTest {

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

    private fun baseUrl(): String = server.url("/").toString().trimEnd('/')

    private fun settings(
        model: String = "claude-sonnet-5-5",
        reasoningEffort: ReasoningEffort = ReasoningEffort.DEFAULT,
        maxOutputTokens: Int = 2048
    ) = LlmSettings(
        apiKey = "sk-ant-test",
        providerId = "anthropic",
        apiBase = baseUrl(),
        model = model,
        contextWindow = 200_000,
        maxOutputTokens = maxOutputTokens,
        reasoningEffort = reasoningEffort,
        temperature = 0.4f,
        topP = 0.8f
    )

    @Test
    fun `stream uses native messages protocol headers body and sse events`() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    "event: message_start\ndata: {\"type\":\"message_start\"}\n\n" +
                        "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"thinking_delta\",\"thinking\":\"想\"}}\n\n" +
                        "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"Hello\"}}\n\n" +
                        "event: message_delta\ndata: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}\n\n" +
                        "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n"
                )
        )

        val events = service.translateStream(
            settings(reasoningEffort = ReasoningEffort.MEDIUM),
            "Title",
            "Paragraph",
            "zh"
        ).toList()

        assertEquals(
            listOf(
                TranslationEvent.Started,
                TranslationEvent.Thinking("想"),
                TranslationEvent.Chunk("Hello"),
                TranslationEvent.Progress(5),
                TranslationEvent.Done("Hello")
            ),
            events
        )

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/v1/messages", request.path)
        assertEquals("sk-ant-test", request.getHeader("x-api-key"))
        assertEquals("2023-06-01", request.getHeader("anthropic-version"))
        assertNull("Anthropic 协议不应发送 Bearer", request.getHeader("Authorization"))
        assertEquals("text/event-stream", request.getHeader("Accept"))

        val body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
        assertEquals("claude-sonnet-5-5", body.get("model").asString)
        assertEquals(2048, body.get("max_tokens").asInt)
        assertTrue(body.get("stream").asBoolean)
        assertTrue(body.get("system").asString.contains("中文翻译为英文"))
        val userContent = body.getAsJsonArray("messages")[0].asJsonObject.get("content").asString
        assertTrue(userContent.contains("Chapter: Title"))
        assertTrue(userContent.contains("[1] Paragraph"))
        assertEquals("adaptive", body.getAsJsonObject("thinking").get("type").asString)
        assertEquals("medium", body.getAsJsonObject("output_config").get("effort").asString)
        // claude-sonnet-5-5 目录标记不支持采样参数，必须省略
        assertFalse("sonnet-5-5 不支持 temperature", body.has("temperature"))
        assertFalse("sonnet-5-5 不支持 top_p", body.has("top_p"))
    }

    @Test
    fun `toggle capable model sends disabled thinking for OFF`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"content":[{"type":"text","text":"hi"}],"stop_reason":"end_turn"}"""
            )
        )
        val result = service.testConnection(
            settings(model = "claude-opus-4-6", reasoningEffort = ReasoningEffort.OFF)
        )
        assertEquals("hi", result.getOrThrow())
        val body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertEquals("disabled", body.getAsJsonObject("thinking").get("type").asString)
        assertFalse(body.has("output_config"))
        assertFalse(body.get("stream").asBoolean)
        assertEquals(10, body.get("max_tokens").asInt)
    }

    @Test
    fun `max_tokens stop reason rejects truncated stream`() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"partial\"}}\n\n" +
                        "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"max_tokens\"}}\n\n" +
                        "data: {\"type\":\"message_stop\"}\n\n"
                )
        )
        val events = service.translateStream(settings(), "Title", "Paragraph", "zh").toList()
        assertTrue(events.none { it is TranslationEvent.Done })
        assertEquals(TranslationEvent.Error("模型输出达到长度上限，译文未完整生成"), events.last())
    }

    @Test
    fun `error event becomes error result`() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    "data: {\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"Overloaded\"}}\n\n"
                )
        )
        val events = service.translateStream(settings(), "Title", "Paragraph", "zh").toList()
        assertEquals(TranslationEvent.Error("API 错误: Overloaded"), events.last())
    }

    @Test
    fun `eof without message_stop reports truncated stream`() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody("data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"partial\"}}\n\n")
        )
        val events = service.translateStream(settings(), "Title", "Paragraph", "zh").toList()
        assertEquals(TranslationEvent.Error("流式响应提前结束"), events.last())
    }

    @Test
    fun `http error includes status and body snippet`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setBody("rate limited"))
        val events = service.translateStream(settings(), "Title", "Paragraph", "zh").toList()
        assertEquals(TranslationEvent.Error("API 错误 429: rate limited"), events.last())
    }

    @Test
    fun `explain word parses text content and sends explain reasoning effort`() = runTest {
        val json = "{\"lemma\":\"run\",\"phonetic\":\"/rʌn/\",\"pos\":\"verb\",\"definition\":\"跑\",\"inflections\":\"runs, running, ran\",\"synonyms\":\"sprint\",\"antonyms\":\"walk\",\"collocations\":\"run a business（经营生意）\",\"difficulty\":\"A1\"}"
        val response = JsonParser.parseString(
            "{\"content\":[{\"type\":\"text\",\"text\":${com.google.gson.Gson().toJson(json)}}],\"stop_reason\":\"end_turn\"}"
        ).toString()
        server.enqueue(MockResponse().setBody(response))

        val result = service.explainWord(
            settings(reasoningEffort = ReasoningEffort.OFF, maxOutputTokens = 4096).copy(
                explainReasoningEffort = ReasoningEffort.HIGH
            ),
            "run",
            "He runs every morning."
        )
        val explanation = result.getOrThrow()
        assertEquals("run", explanation.lemma)
        assertEquals("verb", explanation.pos)
        assertEquals("跑", explanation.definition)

        val request = server.takeRequest()
        val body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
        assertTrue(body.get("system").asString.contains("词典助手"))
        assertTrue(body.getAsJsonObject("thinking").get("type").asString == "adaptive")
        assertEquals("high", body.getAsJsonObject("output_config").get("effort").asString)
        assertEquals(4096, body.get("max_tokens").asInt)
    }

    @Test
    fun `empty text content returns empty result failure for explain`() = runTest {
        server.enqueue(MockResponse().setBody("""{"content":[],"stop_reason":"end_turn"}"""))
        val result = service.explainWord(settings(), "run", "He runs.")
        assertTrue(result.isFailure)
        assertNotNull(result.exceptionOrNull())
    }

    @Test
    fun `base ending with v1 builds messages path without duplication`() {
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            LlmApiService.anthropicMessagesUrl("https://api.anthropic.com/v1")
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            LlmApiService.anthropicMessagesUrl("https://api.anthropic.com")
        )
        assertEquals(
            "https://proxy.example.com/custom/messages",
            LlmApiService.anthropicMessagesUrl("https://proxy.example.com/custom/messages")
        )
    }

    @Test
    fun `chat completions url handles versioned paths and explicit endpoints`() {
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            LlmApiService.chatCompletionsUrl("https://api.deepseek.com")
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            LlmApiService.chatCompletionsUrl("https://api.deepseek.com/v1/")
        )
        assertEquals(
            "https://ark.cn-beijing.volces.com/api/v3/chat/completions",
            LlmApiService.chatCompletionsUrl("https://ark.cn-beijing.volces.com/api/v3")
        )
        assertEquals(
            "https://open.bigmodel.cn/api/coding/paas/v4/chat/completions",
            LlmApiService.chatCompletionsUrl("https://open.bigmodel.cn/api/coding/paas/v4")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            LlmApiService.chatCompletionsUrl("https://generativelanguage.googleapis.com/v1beta/openai")
        )
        assertEquals(
            "https://opencode.ai/inference/go/openai/v1/chat/completions",
            LlmApiService.chatCompletionsUrl("https://opencode.ai/inference/go/openai/v1")
        )
        assertEquals(
            "https://proxy.example.com/chat/completions",
            LlmApiService.chatCompletionsUrl("https://proxy.example.com/chat/completions")
        )
        assertEquals(
            "https://proxy.example.com/v1/chat/completions",
            LlmApiService.chatCompletionsUrl("https://proxy.example.com")
        )
    }
}
