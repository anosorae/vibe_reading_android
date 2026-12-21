package com.vibereading.app.data.remote

import com.vibereading.app.domain.model.LlmProviderCatalog
import com.vibereading.app.domain.model.ReasoningEffort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `/models` 响应解析器单测：兼容 OpenAI / OpenCode 富元数据 / OpenRouter / Anthropic / Google。 */
class LlmModelsParserTest {

    private fun preset(id: String) = LlmProviderCatalog.provider(id)

    @Test
    fun `parses opencode rich model metadata`() {
        val body = """
            {"object":"list","data":[
              {"id":"glm-5.3","object":"model","name":"GLM-5.3","type":"chat",
               "limit":{"context":1000000,"output":131072},
               "capabilities":{"reasoning":{"supported":true,"effort":["low","high","max"]},"temperature":true,"top_p":true}},
              {"id":"longcat-2.5","name":"LongCat-2.5","type":"chat",
               "limit":{"context":1000000,"output":262144},
               "capabilities":{"reasoning":{"supported":true,"toggle":true},"temperature":false,"top_p":true}},
              {"id":"veo-3.1","name":"Veo","type":"video"},
              {"id":"gemini-image","name":"Image","type":"chat","modalities":{"input":["text"],"output":["image/png"]}}
            ]}
        """.trimIndent()
        val models = LlmModelsParser.parse(preset("opencode-go"), body)
        assertEquals(listOf("glm-5.3", "longcat-2.5"), models.map { it.id })

        val glm = models[0]
        assertEquals("GLM-5.3", glm.name)
        assertEquals(1_000_000, glm.contextWindow)
        assertEquals(131_072, glm.maxOutputTokens)
        assertEquals(true, glm.reasoningSupported)
        assertEquals(false, glm.reasoningToggle)
        assertEquals(listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX), glm.efforts)
        assertEquals(true, glm.supportsTemperature)
        assertEquals(true, glm.supportsTopP)

        val longcat = models[1]
        assertEquals(true, longcat.reasoningSupported)
        assertEquals(true, longcat.reasoningToggle)
        assertTrue(longcat.efforts.isEmpty())
        assertEquals(false, longcat.supportsTemperature)
        assertEquals(true, longcat.supportsTopP)
    }

    @Test
    fun `parses anthropic models list and enriches from catalog`() {
        val body = """
            {"data":[
              {"type":"model","id":"claude-sonnet-5-5","display_name":"Claude Sonnet 5.5","created_at":"2026-10-01T00:00:00Z"},
              {"type":"model","id":"claude-custom-preview","display_name":"Claude Custom","created_at":"2026-12-01T00:00:00Z"}
            ],"has_more":false}
        """.trimIndent()
        val models = LlmModelsParser.parse(preset("anthropic"), body)
        assertEquals(2, models.size)
        val sonnet = models[0]
        assertEquals("claude-sonnet-5-5", sonnet.id)
        assertEquals("Claude Sonnet 5.5", sonnet.name)
        // 远程没返回上限/推理能力 → 用内置目录补齐
        assertEquals(1_000_000, sonnet.contextWindow)
        assertEquals(128_000, sonnet.maxOutputTokens)
        assertEquals(true, sonnet.reasoningSupported)
        assertTrue(sonnet.efforts.contains(ReasoningEffort.HIGH))

        val custom = models[1]
        assertEquals("claude-custom-preview", custom.id)
        assertEquals("Claude Custom", custom.name)
        assertNull(custom.contextWindow)
        assertNull(custom.reasoningSupported)
    }

    @Test
    fun `parses google native models with limits and filters non generateContent models`() {
        val body = """
            {"models":[
              {"name":"models/gemini-3.8-flash","displayName":"Gemini 3.8 Flash",
               "inputTokenLimit":1048576,"outputTokenLimit":65536,
               "supportedGenerationMethods":["generateContent","countTokens"]},
              {"name":"models/text-embedding-004","displayName":"Embedding",
               "inputTokenLimit":2048,"outputTokenLimit":1,
               "supportedGenerationMethods":["embedContent"]}
            ]}
        """.trimIndent()
        val models = LlmModelsParser.parse(preset("google"), body)
        assertEquals(1, models.size)
        val flash = models.single()
        assertEquals("gemini-3.8-flash", flash.id)
        assertEquals("Gemini 3.8 Flash", flash.name)
        assertEquals(1_048_576, flash.contextWindow)
        assertEquals(65_536, flash.maxOutputTokens)
        // Google 目录补齐推理档位
        assertEquals(true, flash.reasoningSupported)
        assertTrue(flash.efforts.isNotEmpty())
    }

    @Test
    fun `parses openrouter style models with supported_parameters and context_length`() {
        val body = """
            {"data":[
              {"id":"openai/gpt-6.2-sol","name":"GPT-6.2 Sol",
               "context_length":1050000,
               "architecture":{"output_modalities":["text"]},
               "top_provider":{"max_completion_tokens":128000},
               "supported_parameters":["temperature","reasoning","include_reasoning"]},
              {"id":"acme/image-gen","name":"Image Gen",
               "architecture":{"output_modalities":["image"]},
               "supported_parameters":[]},
              {"id":"acme/plain","name":"Plain",
               "context_length":32000,
               "supported_parameters":["temperature"]}
            ]}
        """.trimIndent()
        val models = LlmModelsParser.parse(preset("openrouter"), body)
        assertEquals(listOf("openai/gpt-6.2-sol", "acme/plain"), models.map { it.id })
        val gpt = models[0]
        assertEquals(1_050_000, gpt.contextWindow)
        assertEquals(128_000, gpt.maxOutputTokens)
        assertEquals(true, gpt.reasoningSupported)
        assertEquals(true, gpt.reasoningToggle)
        val plain = models[1]
        assertEquals(32_000, plain.contextWindow)
        assertNull(plain.reasoningSupported)
    }

    @Test
    fun `parses plain arrays and models key while deduplicating ids`() {
        val arrayBody = """[{"id":"model-a"},{"id":"model-b","name":"Model B"},{"id":"model-a"}]"""
        val models = LlmModelsParser.parse(preset("custom-openai"), arrayBody)
        assertEquals(listOf("model-a", "model-b"), models.map { it.id })
        assertEquals("model-a", models[0].name)
        assertEquals("Model B", models[1].name)

        val modelsKeyBody = """{"models":[{"id":"x1","context_window":64000,"max_output_tokens":8192}]}"""
        val second = LlmModelsParser.parse(preset("custom-openai"), modelsKeyBody).single()
        assertEquals("x1", second.id)
        assertEquals(64_000, second.contextWindow)
        assertEquals(8_192, second.maxOutputTokens)
    }

    @Test
    fun `skips blank ids and non text output when type is unknown`() {
        val body = """
            {"data":[
              {"id":"   "},
              {"name":"Only name","type":"chat"},
              {"id":"no-output-modalities","name":"No Out"},
              {"id":"vision-ok","name":"Vision","modalities":{"output":["text","image/png"]}},
              {"id":"type-model","name":"TypeModel","type":"model"}
            ]}
        """.trimIndent()
        val models = LlmModelsParser.parse(preset("custom-openai"), body)
        assertEquals(
            listOf("Only name", "no-output-modalities", "vision-ok", "type-model"),
            models.map { it.id }
        )
        assertFalse(models.any { it.id.isBlank() })
    }
}
