package com.vibereading.app.domain.llm

import com.vibereading.app.domain.model.LlmModelInfo
import com.vibereading.app.domain.model.LlmProviderCatalog
import com.vibereading.app.domain.model.ReasoningEffort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 推理强度 → 请求字段映射的纯函数单测（覆盖全部方言）。 */
class LlmReasoningParamsTest {

    private fun preset(id: String) = LlmProviderCatalog.provider(id)

    private fun model(providerId: String, modelId: String) =
        LlmProviderCatalog.findModel(providerId, modelId)

    @Test
    fun `default effort sends no reasoning fields`() {
        val fields = LlmReasoningParams.fieldsFor(
            preset("deepseek"),
            "deepseek-v4-flash",
            model("deepseek", "deepseek-v4-flash"),
            ReasoningEffort.DEFAULT
        )
        assertTrue(fields.isEmpty())
    }

    @Test
    fun `model marked unsupported never sends reasoning fields`() {
        val unsupported = LlmModelInfo(id = "plain", reasoningSupported = false)
        val fields = LlmReasoningParams.fieldsFor(preset("openai"), "plain", unsupported, ReasoningEffort.HIGH)
        assertTrue(fields.isEmpty())
        assertTrue(LlmReasoningParams.anthropicFields(unsupported, ReasoningEffort.HIGH).isEmpty())
    }

    @Test
    fun `openai preset maps effort to reasoning_effort and keeps none`() {
        val info = model("openai", "gpt-5.4-mini")
        assertEquals(
            mapOf("reasoning_effort" to "low"),
            LlmReasoningParams.fieldsFor(preset("openai"), "gpt-5.4-mini", info, ReasoningEffort.LOW)
        )
        assertEquals(
            mapOf("reasoning_effort" to "none"),
            LlmReasoningParams.fieldsFor(preset("openai"), "gpt-5.4-mini", info, ReasoningEffort.OFF)
        )
        assertEquals(
            mapOf("reasoning_effort" to "xhigh"),
            LlmReasoningParams.fieldsFor(preset("openai"), "gpt-5.4-mini", info, ReasoningEffort.XHIGH)
        )
    }

    @Test
    fun `deepseek and glm use thinking toggle plus reasoning_effort`() {
        val deepseekInfo = model("deepseek", "deepseek-v4-flash")
        assertEquals(
            mapOf("thinking" to mapOf("type" to "enabled"), "reasoning_effort" to "high"),
            LlmReasoningParams.fieldsFor(preset("deepseek"), "deepseek-v4-flash", deepseekInfo, ReasoningEffort.HIGH)
        )
        assertEquals(
            mapOf("thinking" to mapOf("type" to "disabled")),
            LlmReasoningParams.fieldsFor(preset("deepseek"), "deepseek-v4-flash", deepseekInfo, ReasoningEffort.OFF)
        )

        val glmInfo = model("zhipu-coding-plan", "glm-5.3")
        assertEquals(
            mapOf("thinking" to mapOf("type" to "enabled"), "reasoning_effort" to "low"),
            LlmReasoningParams.fieldsFor(preset("zhipu-coding-plan"), "glm-5.3", glmInfo, ReasoningEffort.LOW)
        )
        // GLM-5.3 强制思考：关闭时不发 thinking.type=disabled（避免服务端报错）
        assertTrue(
            LlmReasoningParams.fieldsFor(preset("zhipu-coding-plan"), "glm-5.3", glmInfo, ReasoningEffort.OFF)
                .isEmpty()
        )
        assertTrue(
            LlmReasoningParams.fieldsFor(
                preset("zhipu-coding-plan"), "glm-5.3-flash", model("zhipu-coding-plan", "glm-5.3-flash"), ReasoningEffort.OFF
            ).isEmpty()
        )
    }

    @Test
    fun `toggle only model maps ON to enabled thinking without effort`() {
        val toggleOnly = LlmModelInfo(
            id = "toggle-model",
            reasoningSupported = true,
            reasoningToggle = true
        )
        assertEquals(
            mapOf("thinking" to mapOf("type" to "enabled")),
            LlmReasoningParams.fieldsFor(preset("deepseek"), "toggle-model", toggleOnly, ReasoningEffort.ON)
        )
        assertEquals(
            mapOf("thinking" to mapOf("type" to "disabled")),
            LlmReasoningParams.fieldsFor(preset("deepseek"), "toggle-model", toggleOnly, ReasoningEffort.OFF)
        )
    }

    @Test
    fun `qwen uses enable_thinking and chat_template_kwargs`() {
        val info = model("alibaba-dashscope", "qwen3.8-max")
        assertEquals(
            mapOf(
                "enable_thinking" to true,
                "chat_template_kwargs" to mapOf("enable_thinking" to true),
                "reasoning_effort" to "low"
            ),
            LlmReasoningParams.fieldsFor(
                preset("alibaba-dashscope"),
                "qwen3.8-max",
                info,
                ReasoningEffort.LOW
            )
        )
        assertEquals(
            mapOf(
                "enable_thinking" to false,
                "chat_template_kwargs" to mapOf("enable_thinking" to false)
            ),
            LlmReasoningParams.fieldsFor(
                preset("alibaba-dashscope"),
                "qwen3.8-max",
                info,
                ReasoningEffort.OFF
            )
        )
    }

    @Test
    fun `openrouter maps effort to reasoning object with enabled switch`() {
        val info = model("openrouter", "openai/gpt-6.2-sol")
        assertEquals(
            mapOf("reasoning" to mapOf("effort" to "high")),
            LlmReasoningParams.fieldsFor(preset("openrouter"), "openai/gpt-6.2-sol", info, ReasoningEffort.HIGH)
        )
        val toggleOnly = LlmModelInfo(id = "m", reasoningSupported = true, reasoningToggle = true)
        assertEquals(
            mapOf("reasoning" to mapOf("enabled" to false)),
            LlmReasoningParams.fieldsFor(preset("openrouter"), "m", toggleOnly, ReasoningEffort.OFF)
        )
        assertEquals(
            mapOf("reasoning" to mapOf("enabled" to true)),
            LlmReasoningParams.fieldsFor(preset("openrouter"), "m", toggleOnly, ReasoningEffort.ON)
        )
    }

    @Test
    fun `auto style detects qwen, deepseek-family and generic models on mixed gateways`() {
        val silicon = preset("siliconflow")
        val qwen = LlmModelInfo(
            id = "Qwen/Qwen3.8-27B",
            reasoningSupported = true,
            reasoningToggle = true,
            efforts = listOf(ReasoningEffort.LOW)
        )
        val qwenFields = LlmReasoningParams.fieldsFor(silicon, qwen.id, qwen, ReasoningEffort.LOW)
        assertEquals(
            mapOf(
                "enable_thinking" to true,
                "chat_template_kwargs" to mapOf("enable_thinking" to true),
                "reasoning_effort" to "low"
            ),
            qwenFields
        )

        val kimi = LlmModelInfo(
            id = "moonshotai/Kimi-K2.6",
            reasoningSupported = true,
            reasoningToggle = true
        )
        val kimiFields = LlmReasoningParams.fieldsFor(silicon, kimi.id, kimi, ReasoningEffort.ON)
        assertEquals(mapOf("thinking" to mapOf("type" to "enabled")), kimiFields)

        val generic = LlmModelInfo(
            id = "acme/general",
            reasoningSupported = true,
            efforts = listOf(ReasoningEffort.HIGH)
        )
        assertEquals(
            mapOf("reasoning_effort" to "high"),
            LlmReasoningParams.fieldsFor(silicon, generic.id, generic, ReasoningEffort.HIGH)
        )
        assertEquals(LlmReasoningParams.autoStyle("qwen3-max"), com.vibereading.app.domain.model.LlmReasoningStyle.QWEN)
        assertEquals(LlmReasoningParams.autoStyle("GLM-5.3"), com.vibereading.app.domain.model.LlmReasoningStyle.THINKING_EFFORT)
    }

    @Test
    fun `manual custom effort strings map by provider style for unknown models`() {
        // 已知枚举词按原语义映射；未知词按方言原样下发
        assertEquals(
            mapOf("reasoning_effort" to "high"),
            LlmReasoningParams.fieldsFor(
                preset("opencode-go"), "unknown-model", null, ReasoningEffort.DEFAULT, "on"
            )
        )
        assertEquals(
            mapOf("reasoning_effort" to "xhigh"),
            LlmReasoningParams.fieldsFor(
                preset("opencode-go"), "unknown-model", null, ReasoningEffort.DEFAULT, "xhigh"
            )
        )
        assertEquals(
            mapOf(
                "enable_thinking" to true,
                "chat_template_kwargs" to mapOf("enable_thinking" to true),
                "reasoning_effort" to "ultra"
            ),
            LlmReasoningParams.fieldsFor(
                preset("custom-openai"), "qwen3.6", null, ReasoningEffort.DEFAULT, "ultra"
            )
        )
        assertEquals(
            mapOf(
                "enable_thinking" to false,
                "chat_template_kwargs" to mapOf("enable_thinking" to false)
            ),
            LlmReasoningParams.fieldsFor(
                preset("custom-openai"), "qwen3.6", null, ReasoningEffort.DEFAULT, "none"
            )
        )
        // 中文/别名输入按语义映射；default/默认 不发送任何推理字段
        assertEquals(
            mapOf(
                "enable_thinking" to false,
                "chat_template_kwargs" to mapOf("enable_thinking" to false)
            ),
            LlmReasoningParams.fieldsFor(
                preset("custom-openai"), "qwen3.6", null, ReasoningEffort.DEFAULT, "关闭"
            )
        )
        assertTrue(
            LlmReasoningParams.fieldsFor(
                preset("custom-openai"), "qwen3.6", null, ReasoningEffort.DEFAULT, "默认"
            ).isEmpty()
        )
        assertTrue(
            LlmReasoningParams.fieldsFor(
                preset("openai"), "gpt-5.4-mini", null, ReasoningEffort.DEFAULT, "default"
            ).isEmpty()
        )
        // 强制思考模型手动填关闭同样省略字段
        assertTrue(
            LlmReasoningParams.fieldsFor(
                preset("zhipu-coding-plan"),
                "glm-5.3",
                model("zhipu-coding-plan", "glm-5.3"),
                ReasoningEffort.DEFAULT,
                "none"
            ).isEmpty()
        )
        assertEquals(
            mapOf("thinking" to mapOf("type" to "adaptive"), "output_config" to mapOf("effort" to "ultra")),
            LlmReasoningParams.anthropicFields(null, ReasoningEffort.DEFAULT, "ultra")
        )
    }

    @Test
    fun `anthropic fields use adaptive thinking and output_config effort`() {
        val info = model("anthropic", "claude-sonnet-5-5")
        assertTrue(LlmReasoningParams.anthropicFields(info, ReasoningEffort.DEFAULT).isEmpty())
        val toggleOnly = LlmModelInfo(id = "claude-toggle", reasoningSupported = true, reasoningToggle = true)
        assertEquals(
            mapOf("thinking" to mapOf("type" to "adaptive")),
            LlmReasoningParams.anthropicFields(toggleOnly, ReasoningEffort.ON)
        )
        assertEquals(
            mapOf(
                "thinking" to mapOf("type" to "adaptive"),
                "output_config" to mapOf("effort" to "medium")
            ),
            LlmReasoningParams.anthropicFields(info, ReasoningEffort.MEDIUM)
        )
        // 支持开关的模型才能关闭；未知模型（通用档位）关闭时发送 disabled
        assertEquals(
            mapOf("thinking" to mapOf("type" to "disabled")),
            LlmReasoningParams.anthropicFields(toggleOnly, ReasoningEffort.OFF)
        )
        // Anthropic 原生协议不经 OpenAI 兼容字段映射
        assertTrue(
            LlmReasoningParams.fieldsFor(preset("anthropic"), "claude-sonnet-5-5", info, ReasoningEffort.HIGH)
                .isEmpty()
        )
    }
}
